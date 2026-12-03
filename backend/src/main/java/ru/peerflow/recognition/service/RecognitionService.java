package ru.peerflow.recognition.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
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
import ru.peerflow.recognition.domain.RecognitionAccount;
import ru.peerflow.recognition.domain.RecognitionGift;
import ru.peerflow.recognition.domain.RecognitionSubject;
import ru.peerflow.recognition.domain.RecognitionSupply;
import ru.peerflow.recognition.repo.RecognitionAccountRepository;
import ru.peerflow.recognition.repo.RecognitionGiftRepository;
import ru.peerflow.recognition.web.dto.GiveRecognitionRequest;
import ru.peerflow.reputation.domain.ReputationEntry;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.standing.service.StandingSubscriptionService;
import ru.peerflow.subtask.domain.Subtask;
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.subtask.service.SubtaskAccess;
import ru.peerflow.subtask.service.SubtaskNotFoundException;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Признание: запас и жест ({@code BR-RECOG-1} – {@code BR-RECOG-4}).
 *
 * <p>Запас считается при чтении, а не хранится готовым:
 * {@link RecognitionSupply} — чистая функция от сохранённых чисел и текущего
 * момента, и отдельного таймера пополнения в MVP нет ({@code design.md},
 * решение 1). Поэтому «сколько у меня есть» и «хватит ли на жест» отвечает одно
 * и то же правило, и оно не может разъехаться между экраном и действием.
 *
 * <p>Получателя сервер выводит по работе, а не берёт из запроса: исполнитель
 * подзадачи известен из назначения ({@code BR-SUB-2}), у задачи — из мандата
 * ({@code design.md}, решение 4). Присланный клиентом получатель дал бы вторую
 * форму правды о том, кто делал работу.
 */
@Service
@RequiredArgsConstructor
public class RecognitionService {

    private final UserRepository userRepository;
    private final TaskRepository taskRepository;
    private final SubtaskRepository subtaskRepository;
    private final LeaderMandateRepository mandateRepository;
    private final SubtaskAccess subtaskAccess;
    private final RecognitionAccountRepository accountRepository;
    private final RecognitionGiftRepository giftRepository;
    private final ReputationEntryRepository reputationRepository;
    private final StandingSubscriptionService subscriptionService;
    private final PeerflowThresholds thresholds;
    private final Clock clock;

    /**
     * Передаёт признание за работу ({@code BR-RECOG-3}).
     *
     * @param memberId аккаунт из токена
     * @param request  за какую работу и сколько единиц
     * @return запись жеста
     * @throws MembershipRequiredException      если дающий не действующий член
     * @throws TaskNotFoundException            если работы нет в этом сообществе
     * @throws IllegalArgumentException         если признают себя
     * @throws RecognitionTargetException       если у работы нет исполнителя
     * @throws InsufficientRecognitionException если запаса не хватает
     */
    @Transactional
    public RecognitionGift give(UUID memberId, GiveRecognitionRequest request) {
        User giver = loadActiveMember(memberId);
        Instant now = clock.instant();

        RecognitionSubject subject = new RecognitionSubject(
                request.subjectKind(), request.subjectId());
        User recipient = recipientOf(giver, subject);
        if (Objects.equals(recipient.getId(), giver.getId())) {
            throw new IllegalArgumentException("признать самого себя нельзя");
        }

        RecognitionSupply supply = supplyOf(giver, now);
        if (!supply.covers(request.points())) {
            throw new InsufficientRecognitionException(supply.balance(), request.points());
        }

        RecognitionGift gift = giftRepository.save(RecognitionGift.create(
                giver, recipient, subject, request.points(), now));
        reputationRepository.save(ReputationEntry.forRecognition(recipient, gift, now));
        saveBalance(giver, supply.afterSpending(request.points()), now);
        return gift;
    }

    /**
     * Запас признания человека на текущий момент ({@code BR-RECOG-2}).
     *
     * @param memberId аккаунт
     * @return остаток, норма и потолок
     * @throws MembershipRequiredException если человек не действующий член
     */
    @Transactional(readOnly = true)
    public RecognitionSupply supplyOf(UUID memberId) {
        return supplyOf(loadActiveMember(memberId), clock.instant());
    }

    /**
     * Сколько признания осталось у человека ({@code BR-RECOG-1}).
     *
     * @param memberId аккаунт
     * @return остаток
     * @throws MembershipRequiredException если человек не действующий член
     */
    @Transactional(readOnly = true)
    public long remainingOf(UUID memberId) {
        return supplyOf(memberId).balance();
    }

    /**
     * Фиксирует остаток на начало текущих суток ({@code BR-RECOG-2}).
     *
     * <p>Сохраняется остаток на начало суток, а не «момент жеста»: пополнение —
     * следствие того, что сутки прошли, и привязка к жесту сдвигала бы его на
     * время благодарности ({@code design.md}, решение 1).
     *
     * @param member  чей запас
     * @param balance остаток на начало текущих суток
     * @param now     момент жеста
     */
    private void saveBalance(User member, long balance, Instant now) {
        Instant dayStart = RecognitionSupply.dayStart(now);
        RecognitionAccount account = accountRepository.findByMemberId(member.getId())
                .orElseGet(() -> accountRepository.save(
                        RecognitionAccount.open(member, balance, dayStart)));
        account.record(balance, dayStart);
    }

    private RecognitionSupply supplyOf(User member, Instant now) {
        long norm = thresholds.recognitionDailyNorm();
        long cap = thresholds.recognitionCap();
        // BR-WORK-8: подписки берутся из дневного пополнения, а не из запаса.
        // Поэтому свободная норма — это норма минус дневная стоимость подписок,
        // и пополнение за прошедшие сутки идёт уже за вычетом.
        //
        // Подписка при этом исполняется независимо от запаса (StandingPayService
        // не смотрит на остаток), а запас не уходит в минус: если подписки
        // занимают всю норму, свободная норма — ноль, и запас просто не растёт.
        long cost = subscriptionService.dailyCostOf(member.getId());
        long free = Math.max(0, norm - cost);
        return accountRepository.findByMemberId(member.getId())
                .map(account -> RecognitionSupply.of(
                        account.getToppedUpAt(), account.getBalance(), free, cap, now))
                .orElseGet(() -> RecognitionSupply.of(null, 0, free, cap, now));
    }

    /**
     * Кто исполнил работу ({@code BR-RECOG-3}).
     *
     * <p>Для подзадачи — назначенный исполнитель, а если его нет — действующий
     * лидер задачи ({@code BR-SUB-3}). Для задачи — действующий мандат, а если
     * работа уже закрыта — последний завершённый: награда идёт тому, кто её
     * действительно вёл ({@code design.md}, решение 4).
     */
    private User recipientOf(User viewer, RecognitionSubject subject) {
        return switch (subject.kind()) {
            case TASK -> taskRecipient(viewer, subject.id());
            case SUBTASK -> subtaskRecipient(viewer, subject.id());
        };
    }

    private User taskRecipient(User viewer, UUID taskId) {
        Task task = taskRepository.findByIdWithProposal(taskId)
                .filter(found -> Objects.equals(found.getCommunity(), viewer.getCommunity()))
                .orElseThrow(() -> new TaskNotFoundException(taskId));

        LeaderMandate active = mandateRepository.findActive(task).orElse(null);
        if (active != null) {
            return active.getLeader();
        }
        // BR-RECOG-3: работа без исполнителя — награждать некого. Последний
        // завершённый мандат остаётся исполнителем закрытой задачи: он её и вёл.
        List<LeaderMandate> history = mandateRepository.findAllForTask(task);
        if (history.isEmpty()) {
            throw new RecognitionTargetException();
        }
        return history.get(history.size() - 1).getLeader();
    }

    private User subtaskRecipient(User viewer, UUID subtaskId) {
        Subtask subtask = subtaskRepository.findByIdWithTask(subtaskId)
                .filter(found -> Objects.equals(
                        found.getTask().getCommunity(), viewer.getCommunity()))
                .orElseThrow(() -> new SubtaskNotFoundException(subtaskId));

        LeaderMandate leader = subtaskAccess.leaderOf(subtask.getTask()).orElse(null);
        return subtaskAccess.currentExecutor(subtask, leader)
                .filter(executor -> executor.isActiveMember()
                        && Objects.equals(executor.getCommunity(), viewer.getCommunity()))
                .orElseThrow(RecognitionTargetException::new);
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
