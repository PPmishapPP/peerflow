package ru.peerflow.task;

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
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.subtask.service.SubtaskService;
import ru.peerflow.subtask.web.dto.CreateSubtaskRequest;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.ClosureService;
import ru.peerflow.task.service.TaskService;
import ru.peerflow.task.service.TaskSort;
import ru.peerflow.task.web.dto.TaskResponse;

/**
 * Раздел «Задачи»: сортировки и прогресс ветки ({@code BR-RANK-4},
 * {@code BR-RANK-5}, {@code BR-SUB-8}).
 *
 * <p>Проверяется то, что клиент не может решить сам: порядок задач считает
 * сервер, и он же отвечает, сколько подзадач открыто и закрыто. Задачи без
 * лидера при сортировке по цене идут последними — у них цены нет, и ставить их
 * выше дешёвых значило бы выдавать отсутствие лидера за преимущество
 * ({@code design.md}, решение 8).
 */
@SpringBootTest
class TaskListTest extends PostgresTestBase {

    private static final int MEMBERS = 3;

    @Autowired
    private TaskService taskService;

    @Autowired
    private SubtaskService subtaskService;

    @Autowired
    private SubtaskRepository subtaskRepository;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private ClosureService closureService;

    @Autowired
    private LegitimacyService legitimacyService;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ProposalRepository proposalRepository;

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

    @BeforeEach
    void setUp() {
        cleanDatabase();
        members.clear();
        community = communityRepository.save(Community.create("Маяк"));
        for (int i = 0; i < MEMBERS; i++) {
            members.add(member("member" + i, "Член " + i));
        }
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("По цене: дорогая задача выше, задачи без лидера — в конце (BR-RANK-4)")
    void sortsByPriceAndPutsLeaderlessLast() {
        User leader = members.get(2);
        accept("Дешёвая", 6000L, leader, 3000L);
        accept("Дорогая", 6000L, leader, 5000L);
        // Лидера нет: голосуем без выдвижения кандидата.
        UUID leaderless = createProposal("Без лидера", 6000L);
        proposalService.vote(members.get(0).getId(), leaderless, true);
        proposalService.vote(members.get(1).getId(), leaderless, true);

        List<TaskResponse> list = taskService.list(members.get(0).getId(), TaskSort.PRICE);

        assertThat(list).extracting(TaskResponse::title)
                .containsExactly("Дорогая", "Дешёвая", "Без лидера");
        assertThat(list.get(2).taskBudget())
                .as("у задачи без лидера цены нет")
                .isNull();
    }

    @Test
    @DisplayName("По цене: при равной цене выше более новая задача (BR-RANK-4)")
    void tiedPriceFallsBackToNewest() {
        User leader = members.get(2);
        accept("Старая", 6000L, leader, 4000L);
        sleepBriefly();
        accept("Новая", 6000L, leader, 4000L);

        assertThat(taskService.list(members.get(0).getId(), TaskSort.PRICE))
                .extracting(TaskResponse::title)
                .containsExactly("Новая", "Старая");
    }

    @Test
    @DisplayName("По цене: бесплатная работа без бюджета идёт после платных (BR-RANK-4)")
    void freeTaskWithoutBudgetGoesLast() {
        User leader = members.get(2);
        accept("Платная", 6000L, leader, 4000L);
        accept("Бесплатная", 6000L, leader, 0L);

        List<TaskResponse> list = taskService.list(members.get(0).getId(), TaskSort.PRICE);

        assertThat(list).extracting(TaskResponse::title)
                .containsExactly("Платная", "Бесплатная");
        assertThat(list.get(1).taskBudget())
                .as("у бесплатной работы бюджета нет")
                .isNull();
    }

    @Test
    @DisplayName("По новизне: свежая задача выше (BR-RANK-4)")
    void sortsByNewest() {
        User leader = members.get(2);
        accept("Первая", 6000L, leader, 3000L);
        accept("Вторая", 6000L, leader, 5000L);

        List<TaskResponse> list = taskService.list(members.get(0).getId(), TaskSort.NEW);

        assertThat(list).extracting(TaskResponse::title)
                .as("свежая задача выше, даже если она дешевле")
                .containsExactly("Вторая", "Первая");
    }

    @Test
    @DisplayName("Прогресс ветки виден в строке списка (BR-SUB-8)")
    void listCarriesSubtaskProgress() {
        User leader = members.get(2);
        UUID proposalId = createProposal("Дверь", 6000L);
        electLeader(proposalId, leader, 4000L);
        UUID taskId = taskId(proposalId);
        UUID open = subtaskService.create(leader.getId(), taskId,
                new CreateSubtaskRequest(null, "Открытая", "Описание", null)).id();
        UUID closing = subtaskService.create(leader.getId(), taskId,
                new CreateSubtaskRequest(null, "Закрытая", "Описание", null)).id();
        subtaskService.claim(leader.getId(), taskId, closing);
        subtaskService.close(leader.getId(), taskId, closing);

        TaskResponse row = taskService.list(members.get(0).getId(), TaskSort.PRICE).get(0);

        assertThat(row.openSubtasks()).isEqualTo(1);
        assertThat(row.closedSubtasks()).isEqualTo(1);
        assertThat(row.openSubtasks() + row.closedSubtasks())
                .as("прогресс — два числа, а не список подзадач")
                .isEqualTo(2);
        assertThat(open).isNotNull();
    }

    @Test
    @DisplayName("Задача без подзадач даёт нулевой прогресс, а не отсутствие строки (BR-SUB-8)")
    void taskWithoutSubtasksHasZeroProgress() {
        accept("Дверь", 6000L, members.get(2), 4000L);

        TaskResponse row = taskService.list(members.get(0).getId(), TaskSort.PRICE).get(0);

        assertThat(row.openSubtasks()).isZero();
        assertThat(row.closedSubtasks()).isZero();
        assertThat(row.canDecompose())
                .as("дробить может только лидер задачи")
                .isFalse();
    }

    @Test
    @DisplayName("Закрытая задача уходит из раздела, предложения не смешиваются (BR-RANK-5)")
    void closedTaskLeavesList() {
        User leader = members.get(2);
        UUID proposalId = createProposal("Дверь", 6000L);
        electLeader(proposalId, leader, 4000L);
        UUID taskId = taskId(proposalId);

        assertThat(taskService.list(members.get(0).getId(), TaskSort.PRICE)).hasSize(1);

        closureService.open(leader.getId(), taskId);
        closureService.vote(members.get(0).getId(), taskId, true);
        closureService.vote(members.get(1).getId(), taskId, true);

        assertThat(taskService.list(members.get(0).getId(), TaskSort.PRICE))
                .as("раздел отвечает на «что в работе»")
                .isEmpty();
    }

    private void accept(String title, long ceiling, User leader, long price) {
        electLeader(createProposal(title, ceiling), leader, price);
    }

    private UUID createProposal(String title, long ceiling) {
        return proposalService.create(members.get(0).getId(),
                new CreateProposalRequest(title, "Описание", ceiling)).id();
    }

    /** Пауза, чтобы у двух задач было разное время создания (тай-брейк). */
    private void sleepBriefly() {
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("тест прерван", e);
        }
    }

    /**
     * Выдвигает лидера и проводит предложение в работу двумя голосами «за» из
     * трёх: досрочка наступает на двух.
     */
    private void electLeader(UUID proposalId, User leader, long price) {
        legitimacyService.nominate(leader.getId(), proposalId, price);
        legitimacyService.delegate(members.get(0).getId(), proposalId, leader.getId());
        legitimacyService.delegate(members.get(1).getId(), proposalId, leader.getId());
        proposalService.vote(members.get(0).getId(), proposalId, true);
        proposalService.vote(members.get(1).getId(), proposalId, true);
    }

    private UUID taskId(UUID proposalId) {
        return taskRepository.findByProposalId(proposalId).orElseThrow().getId();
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
