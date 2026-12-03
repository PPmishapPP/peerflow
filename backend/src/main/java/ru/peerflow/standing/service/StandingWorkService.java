package ru.peerflow.standing.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.community.domain.User;
import ru.peerflow.community.domain.UserStatus;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.config.PeerflowThresholds;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.domain.MandateEndReason;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.proposal.domain.VotingRules;
import ru.peerflow.recognition.domain.RecognitionSupply;
import ru.peerflow.realtime.EventPublisher;
import ru.peerflow.realtime.EventType;
import ru.peerflow.report.domain.BudgetMonth;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.standing.domain.ComplaintOutcome;
import ru.peerflow.standing.domain.StandingComplaint;
import ru.peerflow.standing.domain.StandingComplaintVote;
import ru.peerflow.standing.domain.StandingPeriod;
import ru.peerflow.standing.domain.StandingShare;
import ru.peerflow.standing.domain.StandingSplit;
import ru.peerflow.standing.repo.StandingComplaintRepository;
import ru.peerflow.standing.repo.StandingComplaintVoteRepository;
import ru.peerflow.standing.repo.StandingPeriodRepository;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskEndReason;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.service.TaskNotFoundException;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.web.dto.StandingStateResponse;

/**
 * Жизненный цикл постоянной работы при чтении ({@code BR-WORK-4} –
 * {@code BR-WORK-7}, {@code BR-VOTE-17}).
 *
 * <p>Планировщика в системе нет, и это правило не заводит его: срок, уход
 * держателя и итог голосования по претензии — детерминированные функции от
 * сохранённых данных и текущего момента. Поэтому они пересчитываются там же,
 * где читается карточка или список, — как закрытие голосования по предложению
 * и мандат ({@code design.md}, решение 5).
 *
 * <p>Порядок важен и один для всех входов:
 * <ol>
 *   <li>оплата прошедших подтверждённых периодов — до закрытия, иначе
 *       последние сутки перед сроком остались бы неоплаченными;</li>
 *   <li>итог открытой претензии — он может прекратить работу сам;</li>
 *   <li>уход держателя, переставшего подтверждать, — работа при этом
 *       продолжается и ждёт нового держателя ({@code BR-WORK-5});</li>
 *   <li>истечение срока — работа заканчивается с причиной «срок истёк»
 *       ({@code BR-WORK-7}).</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class StandingWorkService {

    /**
     * Сколько суток без подтверждения держатель ещё считается продолжающим.
     *
     * <p>Одни сутки: подтверждение относится к текущему периоду, и вчерашнее
     * покрывает держателя до конца сегодняшнего дня. Пропуск следующего дня —
     * уже «не продолжаю» ({@code BR-WORK-5}).
     */
    private static final Duration CONFIRMATION_GRACE = Duration.ofDays(1);

    private final StandingPeriodRepository periodRepository;
    private final StandingComplaintRepository complaintRepository;
    private final StandingComplaintVoteRepository voteRepository;
    private final LeaderMandateRepository mandateRepository;
    private final StandingSubscriptionService subscriptionService;
    private final StandingPayService payService;
    private final LegitimacyService legitimacyService;
    private final BudgetExpenseRepository expenseRepository;
    private final UserRepository userRepository;
    private final TaskRepository taskRepository;
    private final EventPublisher events;
    private final PeerflowThresholds thresholds;
    private final Clock clock;

    /**
     * Применяет правила постоянной работы к задаче при чтении
     * ({@code BR-WORK-4} – {@code BR-WORK-7}).
     *
     * @param task задача; если она разовая, ничего не происходит
     */
    @Transactional
    public void reconcile(Task task) {
        if (!task.isStanding() || task.getStage() != TaskStage.IN_WORK) {
            return;
        }
        Instant now = clock.instant();
        payService.settle(task, now);
        reconcileComplaint(task, now);
        if (task.getStage() != TaskStage.IN_WORK) {
            return;
        }
        endMissedConfirmation(task, now);
        if (task.getStage() != TaskStage.IN_WORK) {
            return;
        }
        expireTerm(task, now);
    }

    /**
     * Подтверждает продолжение в текущем периоде ({@code BR-WORK-5}).
     *
     * <p>Подтвердить может только действующий держатель: это его заявление «я
     * продолжаю», а не голос сообщества. Повторное нажатие в те же сутки — тот
     * же факт: период уникален по началу суток, второй строки не появляется.
     *
     * @param memberId аккаунт из токена
     * @param taskId   работа
     * @return состояние подписок и подтверждения после действия
     * @throws IllegalStateException если работа не идёт или человек не держатель
     */
    @Transactional
    public StandingStateResponse confirm(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        Instant now = clock.instant();
        task.requireWorkOpen("подтвердить продолжение можно только у работы в работе");
        LeaderMandate mandate = mandateRepository.findActive(task)
                .orElseThrow(() -> new IllegalStateException(
                        "подтвердить продолжение может только действующий держатель"));
        if (!Objects.equals(mandate.getLeader().getId(), member.getId())) {
            throw new IllegalStateException(
                    "подтвердить продолжение может только действующий держатель");
        }
        Instant periodStart = RecognitionSupply.dayStart(now);
        periodRepository.findByTaskAndPeriodStart(task, periodStart)
                .orElseGet(() -> periodRepository.save(
                        StandingPeriod.confirm(task, mandate.getLeader(), now)));
        // Оплата за прошедшие подтверждённые сутки — здесь же: держатель как
        // раз заявил, что продолжает, и предыдущий период стал оплачиваемым.
        payService.settle(task, now);
        return stateOf(task, member);
    }

    /**
     * Подаёт претензию к работе ({@code BR-WORK-6}, {@code BR-VOTE-17}).
     *
     * <p>Открытая претензия одна: второй жалующийся присоединяется к тому же
     * голосованию. Поэтому повторная подача возвращает текущее состояние, а не
     * открывает второй вопрос.
     *
     * @param memberId аккаунт из токена
     * @param taskId   работа
     * @return состояние работы с открытой претензией
     */
    @Transactional
    public StandingStateResponse fileComplaint(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        Instant now = clock.instant();
        if (complaintRepository.findOpen(task).isEmpty()) {
            complaintRepository.save(StandingComplaint.file(task, member, now));
        }
        return stateOf(task, member);
    }

    /**
     * Голосует по претензии «прекратить / продолжать» ({@code BR-VOTE-17}).
     *
     * @param memberId  аккаунт из токена
     * @param taskId    работа
     * @param terminate {@code true} — «прекратить»
     * @return состояние после голоса
     * @throws IllegalStateException если открытой претензии нет или голосование
     *                               уже закрыто
     */
    @Transactional
    public StandingStateResponse voteOnComplaint(UUID memberId, UUID taskId,
                                                 boolean terminate) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        Instant now = clock.instant();
        StandingComplaint complaint = complaintRepository.findOpen(task)
                .orElseThrow(() -> new IllegalStateException(
                        "по работе нет открытой претензии"));
        StandingComplaintVote vote = voteRepository.findFor(complaint, member.getId())
                .orElseGet(() -> voteRepository.save(
                        StandingComplaintVote.cast(complaint, member, terminate, now)));
        vote.changeTo(terminate, now);
        reconcileComplaint(task, now);
        return stateOf(task, member);
    }

    /**
     * Состояние постоянной работы для карточки ({@code BR-WORK-2} –
     * {@code BR-WORK-6}).
     *
     * @param task   работа
     * @param viewer тот, кто смотрит
     * @return ставка, подписки, своя доля, подтверждение и претензия
     */
    @Transactional(readOnly = true)
    public StandingStateResponse stateOf(Task task, User viewer) {
        Instant now = clock.instant();
        StandingSplit split = subscriptionService.splitOf(task);
        StandingShare mine = split.shareOf(viewer.getId());
        boolean working = task.getStage() == TaskStage.IN_WORK;
        Optional<LeaderMandate> mandate = mandateRepository.findActive(task);
        boolean holder = mandate
                .map(active -> Objects.equals(active.getLeader().getId(), viewer.getId()))
                .orElse(false);

        Instant periodStart = RecognitionSupply.dayStart(now);
        StandingPeriod confirmed =
                periodRepository.findByTaskAndPeriodStart(task, periodStart).orElse(null);
        Long monthly = task.monthlyBudget();

        Optional<StandingComplaint> open = complaintRepository.findOpen(task);
        Boolean myComplaintVote = open
                .flatMap(complaint -> voteRepository.findFor(complaint, viewer.getId()))
                .map(StandingComplaintVote::isTerminate)
                .orElse(null);

        return new StandingStateResponse(
                task.rate() == null ? 0 : task.rate(),
                task.getProposal().getTermEnd(),
                split.shares().size(),
                split.covered(),
                split.shortfall(),
                mine == null ? null : mine.planned(),
                mine != null,
                working && !holder && mine == null,
                holder,
                periodStart,
                confirmed == null ? null : confirmed.getConfirmedAt(),
                working && holder && confirmed == null,
                open.isPresent(),
                open.map(this::complaintStatus).orElse(null),
                open.map(complaint -> complaintDeadline(complaint, now)).orElse(null),
                myComplaintVote,
                working && open.isEmpty(),
                // BR-BUDGET-13, BR-BUDGET-14: денежный бюджет и остаток месяца —
                // отдельно от ставки. Нет бюджета — оба поля пусты, а не нули:
                // «0 ₽» означало бы бесплатную работу, а не отсутствие денег.
                monthly,
                monthly == null ? null : Math.max(0, monthly - spentThisMonth(task, now)));
    }

    /**
     * Траты работы за текущий календарный месяц ({@code BR-BUDGET-14}).
     *
     * <p>Считаются по всем мандатам: бюджет месяца выделен работе, а не
     * держателю, и после смены держателя посреди месяца остаток не удваивается.
     */
    private long spentThisMonth(Task task, Instant now) {
        return expenseRepository.totalSpentInMonth(
                task, BudgetMonth.startOf(now), BudgetMonth.nextStartOf(now));
    }

    /**
     * Итог голосования по открытой претензии ({@code BR-VOTE-17}).
     *
     * <p>Доказанная претензия прекращает работу без доплаты приостановленных
     * периодов; недоказанная — закрывает разбор, и приостановленные периоды
     * снова оплачиваемы ({@code BR-WORK-6}). Оплату после решения выполнит
     * следующая сверка: здесь важен только исход.
     */
    private void reconcileComplaint(Task task, Instant now) {
        Optional<StandingComplaint> found = complaintRepository.findOpen(task);
        if (found.isEmpty()) {
            return;
        }
        StandingComplaint complaint = found.get();
        List<StandingComplaintVote> votes =
                voteRepository.findAllForComplaint(complaint);
        long terminate = votes.stream().filter(StandingComplaintVote::isTerminate).count();
        long keep = votes.size() - terminate;

        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                terminate, keep, rules(), countMembers(task),
                complaint.getOpenedAt(), now);
        if (!outcome.isFinal()) {
            return;
        }
        complaint.resolve(outcome.terminates(), now);
        if (outcome.terminates()) {
            close(task, TaskEndReason.TERMINATED, now);
        }
    }

    /**
     * Прекращает мандат держателя, который не подтвердил продолжение
     * ({@code BR-WORK-5}).
     *
     * <p>Работа не заканчивается: она ждёт нового держателя, а срок от этого не
     * сдвигается ({@code BR-WORK-7}). Репутация не уменьшается — уход не
     * нарушение.
     */
    private void endMissedConfirmation(Task task, Instant now) {
        Optional<LeaderMandate> active = mandateRepository.findActive(task);
        if (active.isEmpty()) {
            return;
        }
        LeaderMandate mandate = active.get();
        List<StandingPeriod> periods = periodRepository.findAllForTask(task);
        Instant baseline = periods.isEmpty()
                ? mandate.getStartedAt()
                : periods.get(periods.size() - 1).getPeriodStart();
        Instant graceStart =
                RecognitionSupply.dayStart(now).minus(CONFIRMATION_GRACE);
        if (!baseline.isBefore(graceStart)) {
            return;
        }
        mandate.end(MandateEndReason.CONFIRMATION_MISSED, now);
        // Частичный уникальный индекс «один действующий мандат» не увидит две
        // активные строки в одной транзакции.
        mandateRepository.saveAndFlush(mandate);
    }

    /**
     * Заканчивает работу, у которой истёк срок ({@code BR-WORK-7}).
     *
     * <p>Сравнение при чтении, а не по таймеру: срок — дата, записанная при
     * внесении, и она не продлевается от того, что в сообщество не заходили.
     */
    private void expireTerm(Task task, Instant now) {
        if (!task.getProposal().termExpiredAt(now)) {
            return;
        }
        close(task, TaskEndReason.TERM_EXPIRED, now);
    }

    /**
     * Закрывает работу с причиной и завершает мандат держателя
     * ({@code BR-TASK-7}, {@code BR-WORK-7}).
     */
    private void close(Task task, TaskEndReason reason, Instant now) {
        task.close(now, reason);
        legitimacyService.endMandateOnClose(task);
        events.publishTaskAfterCommit(task.getCommunity(), EventType.TASK_CLOSED, task.getId());
    }

    private String complaintStatus(StandingComplaint complaint) {
        Instant now = clock.instant();
        List<StandingComplaintVote> votes = voteRepository.findAllForComplaint(complaint);
        long terminate = votes.stream().filter(StandingComplaintVote::isTerminate).count();
        long keep = votes.size() - terminate;
        return ComplaintOutcome.evaluate(terminate, keep, rules(), countMembers(complaint.getTask()),
                complaint.getOpenedAt(), now).reason();
    }

    private Instant complaintDeadline(StandingComplaint complaint, Instant now) {
        return rules().deadlineFor(complaint.getOpenedAt());
    }

    /**
     * Правила голосования по претензии — те же, что у решения о работе:
     * один срок и одни пороги на все вопросы сообщества
     * ({@code BR-VOTE-17}).
     */
    private VotingRules rules() {
        return new VotingRules(
                thresholds.proposalVotingWindow(),
                thresholds.proposalEarlyCloseRatio(),
                thresholds.proposalEarlyCloseLead());
    }

    private long countMembers(Task task) {
        return userRepository.countByCommunityAndStatus(task.getCommunity(), UserStatus.ACTIVE);
    }

    /**
     * Работа в том же сообществе, что и человек ({@code BR-PRIV-1}).
     *
     * <p>Чужая работа неотличима от несуществующей — как и в карточке задачи.
     */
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
