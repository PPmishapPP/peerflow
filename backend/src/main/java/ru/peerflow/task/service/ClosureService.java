package ru.peerflow.task.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.config.PeerflowThresholds;
import ru.peerflow.discussion.domain.Message;
import ru.peerflow.discussion.repo.MessageRepository;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.legitimacy.service.NotLeaderException;
import ru.peerflow.proposal.domain.VotingRules;
import ru.peerflow.realtime.EventPublisher;
import ru.peerflow.realtime.EventType;
import ru.peerflow.reputation.service.ReputationService;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.task.domain.ClosureTally;
import ru.peerflow.task.domain.ClosureVote;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.web.dto.ClosureStateResponse;
import ru.peerflow.task.web.dto.MyClosureVote;

/**
 * Закрытие задачи сообществом ({@code BR-LIFE-8}, {@code BR-LIFE-9},
 * {@code BR-OVER-9}, {@code BR-VOTE-5}).
 *
 * <p>Лидер только запускает процедуру; решает сообщество. Поэтому «открыть
 * закрытие» и «закрыть задачу» — разные действия с разными правами: первое
 * требует мандата, второе выполняет итог голосования.
 *
 * <p>Как и голосование по предложению, итог считается при чтении: срок и
 * большинство — детерминированная функция от голосов и времени, и отдельного
 * планировщика в MVP нет.
 */
@Service
public class ClosureService {

    /**
     * Сколько голосов минимум нужно, чтобы закрыть досрочно.
     *
     * <p>Та же причина, что и у голосования «делаем / не делаем»: в маленьком
     * сообществе «30% участников» — это один человек, и первый же голос закрывал
     * бы задачу.
     */
    private static final long MIN_VOTES_FOR_EARLY_CLOSE = 2;

    private final TaskRepository taskRepository;
    private final ClosureVoteRepository closureVoteRepository;
    private final LeaderMandateRepository mandateRepository;
    private final LegitimacyService legitimacyService;
    private final ReputationService reputationService;
    private final ReputationEntryRepository reputationRepository;
    private final MessageRepository messageRepository;
    private final UserRepository userRepository;
    private final EventPublisher events;
    private final PeerflowThresholds thresholds;
    private final Clock clock;

    public ClosureService(TaskRepository taskRepository,
                          ClosureVoteRepository closureVoteRepository,
                          LeaderMandateRepository mandateRepository,
                          LegitimacyService legitimacyService,
                          ReputationService reputationService,
                          ReputationEntryRepository reputationRepository,
                          MessageRepository messageRepository,
                          UserRepository userRepository,
                          EventPublisher events,
                          PeerflowThresholds thresholds,
                          Clock clock) {
        this.taskRepository = taskRepository;
        this.closureVoteRepository = closureVoteRepository;
        this.mandateRepository = mandateRepository;
        this.legitimacyService = legitimacyService;
        this.reputationService = reputationService;
        this.reputationRepository = reputationRepository;
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.events = events;
        this.thresholds = thresholds;
        this.clock = clock;
    }

    /**
     * Лидер запускает процедуру закрытия ({@code BR-LIFE-8}).
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @return состояние закрытия после запуска
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws NotLeaderException          если запускает не лидер
     * @throws IllegalStateException       если задача закрыта или процедура идёт
     */
    @Transactional
    public ClosureStateResponse open(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        // BR-TASK-5: закрытая задача только читается. Проверяем состояние
        // раньше мандата, иначе закрытая задача отвечала бы «нужен мандат»:
        // мандат у неё уже завершён закрытием, и причина отказа выглядела бы
        // неверно.
        task.requireWorkOpen("закрыть можно только задачу в работе");
        requireLeader(task, member);

        task.openClosure(clock.instant());
        return stateOf(task, member);
    }

    /**
     * Голос «выполнено / не выполнено» или смена ответа ({@code BR-VOTE-5},
     * {@code BR-OVER-9}).
     *
     * @param memberId  аккаунт из токена
     * @param taskId    задача
     * @param completed {@code true} — «выполнено»
     * @return состояние закрытия после голоса
     */
    @Transactional
    public ClosureStateResponse vote(UUID memberId, UUID taskId, boolean completed) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);

        task.castClosureVote(member, completed);
        reconcile(task);
        return stateOf(task, member);
    }

    /**
     * Состояние закрытия задачи ({@code BR-OVER-9}, {@code BR-LIFE-9}).
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @return состояние закрытия
     */
    @Transactional
    public ClosureStateResponse state(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        reconcile(task);
        return stateOf(task, member);
    }

    /**
     * Применяет итог голосования, если он уже определён.
     *
     * <p>Вызывается при чтении задачи и после каждого голоса — ровно как
     * закрытие голосования по предложению.
     *
     * @param task задача
     */
    @Transactional
    public void reconcile(Task task) {
        if (!task.isClosureOpen()) {
            return;
        }
        Instant now = clock.instant();
        if (!now.isBefore(deadlineOf(task))) {
            decide(task, majorityCompleted(task.closureTally()), now);
            return;
        }
        ClosureTally tally = task.closureTally();
        long members = countMembers(task);
        long needed = Math.max(requiredParticipants(members), MIN_VOTES_FOR_EARLY_CLOSE);
        if (tally.total() < needed) {
            return;
        }
        if (hasOverwhelmingLead(tally.completed(), tally.notCompleted())) {
            decide(task, true, now);
        } else if (hasOverwhelmingLead(tally.notCompleted(), tally.completed())) {
            decide(task, false, now);
        }
    }

    private void decide(Task task, boolean completed, Instant now) {
        if (completed) {
            closeTask(task, now);
        } else {
            task.cancelClosure(now);
        }
    }

    /**
     * Закрывает задачу и превращает остаток поддержки лидера в репутацию
     * ({@code BR-LIFE-9}, {@code BR-REP-1}).
     *
     * <p>Лидер фиксируется до закрытия: мандат завершается тем же действием, и
     * после него {@code findActive} уже пуст. Если лидера нет (задача ждала
     * поддержанного кандидата, {@code BR-TASK-4}), начислять репутацию некому
     * и сумма не нужна.
     */
    private void closeTask(Task task, Instant now) {
        Optional<LeaderMandate> active = mandateRepository.findActive(task);
        long support = active
                .map(mandate -> legitimacyService.standing(task.getProposal())
                        .supportersOf(mandate.getLeader().getId()))
                .orElse(0L);
        task.close(now);
        active.ifPresent(mandate -> legitimacyService.endMandateOnClose(task));
        if (active.isPresent() && support > 0) {
            reputationService.awardForClosedTask(
                    task, active.get().getLeader(), support, now);
        }
        task.clearTaskBudget();
        // BR-LIFE-9: закрытие задачи — «горячая» поверхность: и список, и
        // карточка меняют стадию.
        events.publishTaskAfterCommit(task.getCommunity(), EventType.TASK_CLOSED, task.getId());
    }

    private boolean majorityCompleted(ClosureTally tally) {
        return tally.completed() > tally.notCompleted();
    }

    private boolean hasOverwhelmingLead(long leading, long other) {
        return leading > 0 && leading >= other * thresholds.proposalEarlyCloseLead();
    }

    private long requiredParticipants(long members) {
        return new VotingRules(
                thresholds.proposalVotingWindow(),
                thresholds.proposalEarlyCloseRatio(),
                thresholds.proposalEarlyCloseLead()).requiredParticipants(members);
    }

    private Instant deadlineOf(Task task) {
        // Срок закрытия — тот же, что у голосования по предложению: это одна
        // настройка сообщества, и разводить второй срок значило бы объяснять
        // людям две разные длительности одного и того же голосования.
        return task.getClosureOpenedAt().plus(thresholds.proposalVotingWindow());
    }

    private ClosureStateResponse stateOf(Task task, User viewer) {
        ClosureTally tally = task.closureTally();
        ClosureVote mine = task.closureVoteOf(viewer);
        long awarded = reputationRepository.sumForTask(task);
        return new ClosureStateResponse(
                task.getId(),
                task.getProposal().getId(),
                task.getStage(),
                task.isClosureOpen(),
                mandateRepository.findActive(task)
                        .map(mandate -> mandate.getLeader().getId())
                        .orElse(null),
                tally.completed(),
                tally.notCompleted(),
                mine == null ? null
                        : new MyClosureVote(mine.isCompleted(), mine.getUpdatedAt()),
                task.getClosureOpenedAt() == null ? null : deadlineOf(task),
                statusOf(task, tally),
                awarded);
    }

    private String statusOf(Task task, ClosureTally tally) {
        if (task.getStage() == TaskStage.CLOSED) {
            return "задача закрыта";
        }
        if (!task.isClosureOpen()) {
            return "голосование по выполнению не идёт";
        }
        if (tally.total() == 0) {
            return "ждём голоса сообщества";
        }
        long members = countMembers(task);
        long needed = Math.max(requiredParticipants(members), MIN_VOTES_FOR_EARLY_CLOSE);
        if (tally.total() < needed) {
            return "ждём голоса сообщества";
        }
        return "ждём решения: голосов «выполнено» " + tally.completed()
                + ", «не выполнено» " + tally.notCompleted();
    }

    private long countMembers(Task task) {
        return userRepository.countByCommunityAndStatus(
                task.getCommunity(), ru.peerflow.community.domain.UserStatus.ACTIVE);
    }

    /**
     * Проверяет, что закрытие запускает действующий лидер ({@code BR-LIFE-8}).
     *
     * @return действующий мандат
     */
    private LeaderMandate requireLeader(Task task, User member) {
        LeaderMandate mandate = mandateRepository.findActive(task)
                .orElseThrow(() -> new NotLeaderException(task.getId()));
        if (!Objects.equals(mandate.getLeader().getId(), member.getId())) {
            throw new NotLeaderException(task.getId());
        }
        return mandate;
    }

    private Task loadTask(User member, UUID taskId) {
        Objects.requireNonNull(taskId, "задача обязательна");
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
