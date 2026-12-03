package ru.peerflow.standing.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.config.PeerflowThresholds;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.standing.domain.StandingShare;
import ru.peerflow.standing.domain.StandingSplit;
import ru.peerflow.standing.domain.StandingSubscription;
import ru.peerflow.standing.repo.StandingSubscriptionRepository;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Подписка на постоянную работу ({@code BR-WORK-3}, {@code BR-WORK-8}).
 *
 * <p>Подписка — платёж, а не голос. Она не даёт власти над работой и её
 * держателем: подписчик просто обязуется платить свою долю ставки каждый
 * период, пока работа идёт ({@code BR-WORK-3}).
 *
 * <p>Сумма подписок человека ограничена его дневной нормой признания. Значит
 * подписки конкурируют между собой: поддержать уборку — отказаться от части
 * другого. Это и есть «назначение цены» без отдельного голосования
 * ({@code design.md}, решение 3).
 *
 * <p>Норма, занятая подписками, вычитается из дневного пополнения
 * ({@code BR-WORK-8}, {@code BR-RECOG-2}): в запас попадает только остаток.
 * Поэтому {@link #dailyCostOf(UUID)} — не справка, а часть расчёта запаса, и
 * живёт он рядом с подпиской, а не в сервисе признания.
 */
@Service
@RequiredArgsConstructor
public class StandingSubscriptionService {

    /** Норма, занятая подписками, не может быть отрицательной. */
    private static final long NO_COST = 0;

    private final StandingSubscriptionRepository subscriptionRepository;
    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final LeaderMandateRepository mandateRepository;
    private final PeerflowThresholds thresholds;
    private final Clock clock;

    /**
     * Подписывает члена на постоянную работу ({@code BR-WORK-3}).
     *
     * <p>Повторная подписка — тот же факт, а не второй платёж: возвращается
     * уже существующая. Иначе двойное нажатие удваивало бы долю.
     *
     * @param memberId аккаунт из токена
     * @param taskId   работа
     * @return подписка
     * @throws MembershipRequiredException если человек не действующий член
     * @throws TaskNotFoundException       если работы нет в этом сообществе
     * @throws IllegalArgumentException    если работа не постоянная или доля не
     *                                     помещается в норму
     * @throws IllegalStateException       если подписывается сам держатель или
     *                                     работа уже закончилась
     */
    @Transactional
    public StandingSubscription subscribe(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);

        var existing = subscriptionRepository.findByTaskAndMember(task, member);
        if (existing.isPresent()) {
            return existing.get();
        }

        User holder = mandateRepository.findActive(task)
                .map(LeaderMandate::getLeader)
                .orElse(null);
        StandingSubscription subscription =
                StandingSubscription.subscribe(task, member, holder, clock.instant());

        // BR-WORK-3: сумма подписок не выше нормы. Считаем вместе с новой
        // долей, иначе проверка пропускала бы «ещё одну» сверх предела.
        //
        // Долю считаем с учётом самого подписывающегося: до его подписки
        // подписчиков может не быть, и тогда доля «сейчас» — ноль. Именно этот
        // случай и пропускал бы подписку на работу дороже нормы.
        long cost = dailyCostOf(memberId) + plannedShareIncluding(task, memberId);
        if (cost > thresholds.recognitionDailyNorm()) {
            throw new StandingCostExceededException(
                    thresholds.recognitionDailyNorm(), cost);
        }
        return subscriptionRepository.save(subscription);
    }

    /**
     * Снимает подписку ({@code BR-WORK-3}).
     *
     * <p>Если подписки нет — ничего не происходит: повторное нажатие не
     * ошибка, а тот же факт.
     *
     * @param memberId аккаунт из токена
     * @param taskId   работа
     * @throws MembershipRequiredException если человек не действующий член
     * @throws TaskNotFoundException       если работы нет в этом сообществе
     */
    @Transactional
    public void unsubscribe(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        subscriptionRepository.findByTaskAndMember(task, member)
                .ifPresent(subscriptionRepository::delete);
    }

    /**
     * Сколько нормы признания занимают подписки человека в сутки
     * ({@code BR-WORK-3}, {@code BR-WORK-8}).
     *
     * <p>Считаются только работы в работе: подписка на закончившуюся работу
     * ничего не стоит и не должна занимать норму. Доля каждого подписчика
     * пересчитывается по текущему числу подписчиков — если кто-то ушёл, доля
     * оставшихся растёт.
     *
     * @param memberId аккаунт
     * @return занятая норма; {@code 0}, если подписок нет
     */
    @Transactional(readOnly = true)
    public long dailyCostOf(UUID memberId) {
        long cost = NO_COST;
        for (StandingSubscription subscription : subscriptionRepository.findAllForMember(memberId)) {
            Task task = subscription.getTask();
            if (task.getStage() != TaskStage.IN_WORK || !task.isStanding()) {
                continue;
            }
            cost += plannedShareOf(task);
        }
        return cost;
    }

    /**
     * Доля, которую член заплатит, если подпишется прямо сейчас
     * ({@code BR-WORK-3}).
     *
     * <p>Отличается от {@link #plannedShareOf}: та считает по уже подписанным,
     * а здесь человек ещё не в их числе. Без этого подписка на работу дороже
     * нормы проходила бы проверку — «подписчиков нет, доля ноль».
     *
     * @param task     работа
     * @param memberId будущий подписчик
     * @return доля после подписки
     */
    @Transactional(readOnly = true)
    public long plannedShareIncluding(Task task, UUID memberId) {
        Long rate = task.rate();
        if (rate == null || rate <= 0) {
            return NO_COST;
        }
        List<UUID> subscribers = new ArrayList<>(subscriberIdsOf(task));
        if (!subscribers.contains(memberId)) {
            subscribers.add(memberId);
        }
        StandingSplit split = StandingSplit.of(rate, subscribers);
        StandingShare mine = split.shareOf(memberId);
        return mine == null ? NO_COST : mine.planned();
    }

    /**
     * Доля этого члена в ставке работы при текущем числе подписчиков
     * ({@code BR-WORK-3}).
     *
     * @param task работа
     * @return доля; {@code 0}, если подписчиков нет
     */
    @Transactional(readOnly = true)
    public long plannedShareOf(Task task) {
        Long rate = task.rate();
        if (rate == null || rate <= 0) {
            return NO_COST;
        }
        List<UUID> subscribers = subscriberIdsOf(task);
        if (subscribers.isEmpty()) {
            return NO_COST;
        }
        long base = rate / subscribers.size();
        long remainder = rate % subscribers.size();
        // Доля зависит от порядка подписки: остаток достаётся первым. Для
        // проверки нормы берём максимум — иначе человек мог бы подписаться
        // «на единицу дешевле», чем реально платит.
        return remainder > 0 ? base + 1 : base;
    }

    /**
     * Текущее деление ставки между подписчиками ({@code BR-WORK-3}).
     *
     * @param task работа
     * @return доли в устойчивом порядке подписки
     */
    @Transactional(readOnly = true)
    public StandingSplit splitOf(Task task) {
        Long rate = task.rate();
        if (rate == null || rate <= 0) {
            return new StandingSplit(0, List.of());
        }
        return StandingSplit.of(rate, subscriberIdsOf(task));
    }

    /**
     * Подписчики работы в устойчивом порядке.
     *
     * @param task работа
     * @return идентификаторы подписчиков
     */
    @Transactional(readOnly = true)
    public List<UUID> subscriberIdsOf(Task task) {
        List<UUID> ids = new ArrayList<>();
        for (StandingSubscription subscription : subscriptionRepository.findAllForTask(task)) {
            ids.add(subscription.getMember().getId());
        }
        return ids;
    }

    /**
     * Подписчики работы с их сущностями ({@code BR-WORK-4}).
     *
     * <p>Нужны оплате: перевод признания требует обе стороны, а сама доля
     * знает только идентификатор подписчика. Один запрос на работу вместо
     * подгрузки человека на каждую долю.
     *
     * @param task работа
     * @return подписчики в порядке подписки, по идентификатору
     */
    @Transactional(readOnly = true)
    public Map<UUID, User> subscribersOf(Task task) {
        Map<UUID, User> subscribers = new LinkedHashMap<>();
        for (StandingSubscription subscription : subscriptionRepository.findAllForTask(task)) {
            subscribers.put(subscription.getMember().getId(), subscription.getMember());
        }
        return subscribers;
    }

    /**
     * Подписан ли человек на работу.
     *
     * @param task   работа
     * @param memberId аккаунт
     * @return {@code true}, если подписан
     */
    @Transactional(readOnly = true)
    public boolean isSubscribed(Task task, UUID memberId) {
        return subscriberIdsOf(task).stream()
                .anyMatch(id -> Objects.equals(id, memberId));
    }

    /**
     * Доля человека в работе, если он подписан.
     *
     * @param task     работа
     * @param memberId аккаунт
     * @return доля или {@code null}
     */
    @Transactional(readOnly = true)
    public StandingShare shareOf(Task task, UUID memberId) {
        return splitOf(task).shareOf(memberId);
    }

    private Task loadTask(User member, UUID taskId) {
        Objects.requireNonNull(taskId, "работа обязательна");
        return taskRepository.findByIdWithProposal(taskId)
                .filter(task -> Objects.equals(task.getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new TaskNotFoundException(taskId));
    }

    private User loadActiveMember(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountNotFoundException(userId));
        if (!user.isActiveMember()) {
            throw new MembershipRequiredException(
                    "действие доступно только действующему члену сообщества");
        }
        return user;
    }
}
