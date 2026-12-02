package ru.peerflow.subtask.repo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.subtask.domain.Subtask;
import ru.peerflow.subtask.domain.SubtaskStage;
import ru.peerflow.subtask.domain.SubtaskTree;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;

/**
 * Запросы подзадач на настоящем PostgreSQL ({@code BR-SUB-8}, {@code BR-SUB-11}).
 *
 * <p>Проверяется то, что зависит от базы, а не от кода: порядок строк в выборке
 * дерева, {@code group by} прогресса и пустой результат для задачи без
 * подзадач. Сборку «родитель раньше ребёнка» проверяет {@code SubtaskTreeTest}
 * на чистом домене; здесь важно, что из базы приходит ровно то, что нужно.
 */
@SpringBootTest
class SubtaskRepositoryTest extends PostgresTestBase {

    private static final int MEMBERS = 3;

    private static final long BUDGET = 10000L;

    @Autowired
    private SubtaskRepository subtaskRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private LegitimacyService legitimacyService;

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
    private ClosureVoteRepository closureVoteRepository;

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
    @DisplayName("Дерево задачи приходит в порядке обхода: родитель раньше ребёнка (BR-SUB-8)")
    void returnsTreeInTraversalOrder() {
        User leader = electLeader();
        Subtask root = save(leader, null, "Корень");
        Subtask second = save(leader, null, "Второй корень");
        Subtask child = save(leader, root, "Ребёнок");

        List<SubtaskTree.Node> ordered =
                SubtaskTree.order(subtaskRepository.findAllForTask(task()));

        assertThat(ordered).extracting(node -> node.subtask().getTitle())
                .containsExactly("Корень", "Ребёнок", "Второй корень");
        assertThat(ordered).extracting(SubtaskTree.Node::depth)
                .containsExactly(0, 1, 0);
        assertThat(second.getId()).isNotNull();
        assertThat(child.getParent().getId()).isEqualTo(root.getId());
    }

    @Test
    @DisplayName("Задача без подзадач даёт пустой список, а не ошибку (BR-SUB-8)")
    void taskWithoutSubtasksReturnsEmptyList() {
        electLeader();

        assertThat(subtaskRepository.findAllForTask(task())).isEmpty();
        assertThat(subtaskRepository.countByStage(List.of(task().getId()))).isEmpty();
    }

    @Test
    @DisplayName("Прогресс считается одним group by на список задач (BR-SUB-8)")
    void countsByStageForManyTasks() {
        User leader = electLeader();
        Subtask open = save(leader, null, "Открытая");
        Subtask review = save(leader, null, "На проверке");
        Subtask closed = save(leader, null, "Закрытая");
        review.claim(java.time.Instant.now());
        closed.claim(java.time.Instant.now());
        closed.confirmClose(java.time.Instant.now());
        subtaskRepository.saveAll(List.of(open, review, closed));

        List<SubtaskRepository.SubtaskStageCount> counts =
                subtaskRepository.countByStage(List.of(task().getId()));

        assertThat(counts).extracting(SubtaskRepository.SubtaskStageCount::getStage)
                .containsExactlyInAnyOrder(
                        SubtaskStage.IN_WORK, SubtaskStage.ON_REVIEW, SubtaskStage.CLOSED);
        assertThat(counts).allSatisfy(count -> assertThat(count.getTotal()).isEqualTo(1L));
        assertThat(counts).extracting(SubtaskRepository.SubtaskStageCount::getTaskId)
                .containsOnly(task().getId());
    }

    @Test
    @DisplayName("Профиль находит и явные, и «лидерские» подзадачи (BR-SUB-11, BR-SUB-3)")
    void findsExecutedSubtasks() {
        User leader = electLeader();
        Subtask leaderOwn = save(leader, null, "Без исполнителя");
        Subtask explicit = save(leader, null, "С исполнителем");
        explicit.assignExecutor(members.get(0));
        subtaskRepository.saveAll(List.of(leaderOwn, explicit));

        assertThat(subtaskRepository.findExecutedBy(leader.getId()))
                .as("подзадача без исполнителя исполняется лидером (BR-SUB-3)")
                .extracting(subtask -> subtask.getId())
                .containsExactly(leaderOwn.getId());
        assertThat(subtaskRepository.findExecutedBy(members.get(0).getId()))
                .extracting(subtask -> subtask.getId())
                .containsExactly(explicit.getId());
        assertThat(subtaskRepository.findExecutedBy(members.get(1).getId())).isEmpty();
    }

    private Subtask save(User leader, Subtask parent, String title) {
        return subtaskRepository.save(Subtask.create(
                task(), parent, title, "Описание", null, java.time.Instant.now()));
    }

    private User electLeader() {
        User leader = members.get(2);
        legitimacyService.nominate(leader.getId(), proposalId, BUDGET);
        legitimacyService.delegate(members.get(0).getId(), proposalId, leader.getId());
        legitimacyService.delegate(members.get(1).getId(), proposalId, leader.getId());
        proposalService.vote(members.get(0).getId(), proposalId, true);
        proposalService.vote(members.get(1).getId(), proposalId, true);
        return leader;
    }

    private Task task() {
        return taskRepository.findByProposalId(proposalId).orElseThrow();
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
        subtaskRepository.deleteAllInBatch();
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
