package ru.peerflow.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.domain.MandateEndReason;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.legitimacy.service.NotLeaderException;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.ClosureService;
import ru.peerflow.task.service.TaskNotFoundException;
import ru.peerflow.task.web.dto.ClosureStateResponse;

/**
 * Закрытие задачи и переход легитимности в репутацию ({@code BR-LIFE-8},
 * {@code BR-LIFE-9}, {@code BR-VOTE-5}, {@code BR-OVER-9}, {@code BR-REP-1},
 * {@code BR-TASK-5}).
 *
 * <p>Сообщество из трёх человек: 30% — это один голос, но досрочка требует
 * минимум двух ({@code BR-VOTE-11}), поэтому «два голоса за» — ровно та
 * граница, на которой решение принимается.
 */
@SpringBootTest
class ClosureServiceTest extends PostgresTestBase {

    private static final int MEMBERS = 3;

    /** Цена лидера: чуть ниже потолка — бюджет задачи берётся из неё. */
    private static final long BUDGET = 10000L;

    @Autowired
    private ClosureService closureService;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private LegitimacyService legitimacyService;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ClosureVoteRepository closureVoteRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private LegitimacyEventRepository eventRepository;

    @Autowired
    private CandidateRepository candidateRepository;

    @Autowired
    private LeaderMandateRepository mandateRepository;

    @Autowired
    private ReputationEntryRepository reputationRepository;

    @Autowired
    private ReportRepository reportRepository;

    @Autowired
    private ReportCommentRepository reportCommentRepository;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private BudgetExpenseRepository expenseRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Community community;
    private final List<User> members = new ArrayList<>();
    private UUID proposalId;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        members.clear();
        community = communityRepository.save(Community.create("Маяк"));
        for (int i = 0; i < MEMBERS; i++) {
            members.add(member("member" + i, "Член " + i));
        }
        proposalId = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Печать листовок", "Описание", 12000L)).id();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Лидер запускает закрытие: голосование открыто (BR-LIFE-8)")
    void leaderOpensClosure() {
        User leader = electLeader();

        ClosureStateResponse state = closureService.open(leader.getId(), taskId());

        assertThat(state.open()).isTrue();
        assertThat(state.deadline()).isNotNull();
        assertThat(state.leaderId()).isEqualTo(leader.getId());
        assertThat(state.status()).contains("ждём голоса");
    }

    @Test
    @DisplayName("Не лидер не может запустить закрытие (BR-LIFE-8)")
    void nonLeaderCannotOpenClosure() {
        electLeader();

        assertThatThrownBy(() -> closureService.open(members.get(0).getId(), taskId()))
                .isInstanceOf(NotLeaderException.class);
        assertThat(task().isClosureOpen()).isFalse();
    }

    @Test
    @DisplayName("Задача ждёт поддержанного лидера: закрыть некому (BR-TASK-4, BR-LIFE-8)")
    void closureWithoutLeaderIsForbidden() {
        // Предложение принято, но доверия никому не передали: задача в работе
        // и без лидера (BR-TASK-4). Запускать закрытие некому.
        proposalService.vote(members.get(0).getId(), proposalId, true);
        proposalService.vote(members.get(1).getId(), proposalId, true);
        assertThat(task().getStage()).isEqualTo(TaskStage.IN_WORK);
        assertThat(mandateRepository.findActive(task())).isEmpty();

        assertThatThrownBy(() -> closureService.open(members.get(0).getId(), taskId()))
                .isInstanceOf(NotLeaderException.class);
    }

    @Test
    @DisplayName("Повторный запуск закрытия запрещён (BR-LIFE-8)")
    void closureCannotBeOpenedTwice() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());

        assertThatThrownBy(() -> closureService.open(leader.getId(), taskId()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("уже запущена");
    }

    @Test
    @DisplayName("Голос «выполнено» учитывается и возвращается человеку (BR-VOTE-5)")
    void closureVoteIsCounted() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());

        ClosureStateResponse state = closureService.vote(
                members.get(0).getId(), taskId(), true);

        assertThat(state.votesFor()).isEqualTo(1);
        assertThat(state.votesAgainst()).isZero();
        assertThat(state.myVote()).isNotNull();
        assertThat(state.myVote().completed()).isTrue();
    }

    @Test
    @DisplayName("Свой ответ можно поменять, пока голосование не закрыто (BR-VOTE-13)")
    void closureVoteCanBeChanged() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());

        closureService.vote(members.get(0).getId(), taskId(), false);
        ClosureStateResponse state = closureService.vote(
                members.get(0).getId(), taskId(), true);

        assertThat(state.votesFor()).isEqualTo(1);
        assertThat(state.votesAgainst())
                .as("передумать — это заменить ответ, а не добавить второй")
                .isZero();
        assertThat(closureVoteRepository.findAllForTask(task())).hasSize(1);
    }

    @Test
    @DisplayName("Голос без запущенной процедуры запрещён (BR-LIFE-8)")
    void cannotVoteWithoutOpenClosure() {
        electLeader();

        assertThatThrownBy(() -> closureService.vote(members.get(0).getId(), taskId(), true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("не идёт");
    }

    @Test
    @DisplayName("Два голоса «выполнено» закрывают задачу (BR-LIFE-9, BR-OVER-9)")
    void twoVotesCloseTask() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());

        closureService.vote(members.get(0).getId(), taskId(), true);
        ClosureStateResponse state = closureService.vote(
                members.get(1).getId(), taskId(), true);

        assertThat(state.stage()).isEqualTo(TaskStage.CLOSED);
        assertThat(state.open()).isFalse();
        assertThat(state.status()).contains("задача закрыта");
    }

    @Test
    @DisplayName("При закрытии репутация не начисляется: её даёт только признание (BR-REP-1)")
    void closureDoesNotAwardReputation() {
        User leader = electLeader();
        // Двое из трёх передали доверие лидеру — ровно столько, сколько он
        // получил при выборах (BR-LEADER-3). В прежней модели это стало бы
        // репутацией; теперь поддержка остаётся историей доверия.
        long support = legitimacyService.standing(proposal()).supportersOf(leader.getId());
        assertThat(support).isEqualTo(2);

        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        ClosureStateResponse state = closureService.vote(
                members.get(1).getId(), taskId(), true);

        assertThat(state.stage()).isEqualTo(TaskStage.CLOSED);
        assertThat(reputationRepository.sumForMember(leader.getId()))
                .as("остаток поддержки не становится репутацией")
                .isZero();
        assertThat(reputationRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("После закрытия мандат завершён с причиной TASK_CLOSED (BR-LIFE-9)")
    void closeEndsMandate() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);

        LeaderMandate mandate = mandateRepository.findAllForTask(task()).get(0);
        assertThat(mandate.isActive()).isFalse();
        assertThat(mandate.getEndReason()).isEqualTo(MandateEndReason.TASK_CLOSED);
        assertThat(mandate.getLeader().getId()).isEqualTo(leader.getId());
    }

    @Test
    @DisplayName("Повторное закрытие невозможно: записи не удваиваются (BR-REP-1)")
    void cannotCloseTwice() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);

        assertThatThrownBy(() -> closureService.open(leader.getId(), taskId()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(closureService.state(leader.getId(), taskId()).stage())
                .isEqualTo(TaskStage.CLOSED);
        assertThat(reputationRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("«Не выполнено» оставляет задачу в работе и очищает голоса (BR-OVER-9)")
    void rejectedClosureKeepsTaskInWork() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());

        closureService.vote(members.get(0).getId(), taskId(), false);
        ClosureStateResponse state = closureService.vote(
                members.get(1).getId(), taskId(), false);

        assertThat(state.stage()).isEqualTo(TaskStage.IN_WORK);
        assertThat(state.open()).isFalse();
        assertThat(state.votesFor())
                .as("следующая попытка начинается с чистого листа")
                .isZero();
        assertThat(state.votesAgainst()).isZero();
        assertThat(reputationRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("После «не выполнено» лидер может запустить процедуру заново (BR-LIFE-8)")
    void closureCanBeRetried() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), false);
        closureService.vote(members.get(1).getId(), taskId(), false);

        ClosureStateResponse state = closureService.open(leader.getId(), taskId());

        assertThat(state.open()).isTrue();
        assertThat(state.votesFor()).isZero();
    }

    @Test
    @DisplayName("По истечении срока задача закрывается большинством (BR-VOTE-10, BR-LIFE-9)")
    void expiredClosureIsClosedByMajority() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());
        // Один голос «за»: для решения этого мало (досрочке нужны два голоса,
        // BR-VOTE-11), но по истечении срока большинство проголосовавших
        // решает (BR-VOTE-10).
        closureService.vote(members.get(0).getId(), taskId(), true);

        // Сдвигаем начало голосования в прошлое, чтобы истёк срок.
        jdbcTemplate.update("update task set closure_opened_at = ? where id = ?",
                java.sql.Timestamp.from(Instant.now().minus(Duration.ofDays(3))),
                taskId());

        ClosureStateResponse state = closureService.state(members.get(2).getId(), taskId());

        assertThat(state.stage()).isEqualTo(TaskStage.CLOSED);
    }

    @Test
    @DisplayName("Голосование закрыто для тех, кто ещё не член сообщества (BR-PRIV-1)")
    void nonMemberCannotVote() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());
        User waiting = User.register("waiting", "hash", "Ожидающий");
        userRepository.save(waiting);

        assertThatThrownBy(() -> closureService.vote(waiting.getId(), taskId(), true))
                .isInstanceOf(ru.peerflow.community.service.MembershipRequiredException.class);
    }

    @Test
    @DisplayName("Чужое сообщество не видит задачу: 404 (BR-PRIV-1)")
    void otherCommunityDoesNotSeeTask() {
        electLeader();
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);

        assertThatThrownBy(() -> closureService.state(stranger.getId(), taskId()))
                .isInstanceOf(TaskNotFoundException.class);
    }

    @Test
    @DisplayName("Закрытая задача только читается (BR-TASK-5)")
    void closedTaskCannotBeReopened() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);

        assertThatThrownBy(() -> closureService.open(leader.getId(), taskId()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> closureService.vote(members.get(2).getId(), taskId(), false))
                .isInstanceOf(IllegalStateException.class);
    }

    /**
     * Проводит задачу в работу и выбирает лидером третьего члена: два голоса
     * «за» из трёх дают досрочное решение, поддержка двух — мандат.
     */
    private User electLeader() {
        User leader = members.get(2);
        legitimacyService.nominate(leader.getId(), proposalId, BUDGET);
        legitimacyService.delegate(members.get(0).getId(), proposalId, leader.getId());
        legitimacyService.delegate(members.get(1).getId(), proposalId, leader.getId());
        proposalService.vote(members.get(0).getId(), proposalId, true);
        proposalService.vote(members.get(1).getId(), proposalId, true);
        // Лидер выбирается уже по задаче (BR-LEADER-3): решение создаёт её и в
        // той же транзакции применяет правила мандата.
        return leader;
    }

    private Proposal proposal() {
        return proposalRepository.findById(proposalId).orElseThrow();
    }

    private Task task() {
        return taskRepository.findByProposalId(proposalId).orElseThrow();
    }

    private UUID taskId() {
        return task().getId();
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return userRepository.save(user);
    }

    private void cleanDatabase() {
        expenseRepository.deleteAll();
        attachmentRepository.deleteAll();
        reportCommentRepository.deleteAll();
        reportRepository.deleteAll();
        closureVoteRepository.deleteAll();
        reputationRepository.deleteAll();
        mandateRepository.deleteAll();
        candidateRepository.deleteAll();
        eventRepository.deleteAll();
        taskRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
