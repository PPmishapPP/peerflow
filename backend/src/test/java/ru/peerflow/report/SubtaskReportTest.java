package ru.peerflow.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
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
import ru.peerflow.legitimacy.service.NotLeaderException;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.report.domain.ReportAuthorRole;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.report.service.ReportService;
import ru.peerflow.report.web.dto.CommentRequest;
import ru.peerflow.report.web.dto.ReportEntry;
import ru.peerflow.report.web.dto.SubtaskReportResponse;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.subtask.domain.SubtaskStage;
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.subtask.service.SubtaskNotFoundException;
import ru.peerflow.subtask.service.SubtaskService;
import ru.peerflow.subtask.web.dto.CreateSubtaskRequest;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.ClosureService;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Отчёты под подзадачей ({@code BR-SUB-4}, {@code BR-SUB-6}, {@code BR-SUB-9}).
 *
 * <p>Проверяется то, чего не было у отчёта задачи: ведущий — не только лидер,
 * но и исполнитель; роль автора фиксируется в момент публикации; бюджета и
 * трат под подзадачей нет; закрытая задача замораживает и ветку.
 *
 * <p>Отчёты задачи проверяет {@code ReportServiceTest}: здесь они не
 * дублируются, иначе одно правило проверялось бы в двух местах по-разному.
 */
@SpringBootTest
class SubtaskReportTest extends PostgresTestBase {

    private static final int MEMBERS = 3;

    /** Цена лидера: чуть ниже потолка — бюджет задачи берётся из неё. */
    private static final long BUDGET = 10000L;

    @Autowired
    private ReportService reportService;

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
    @DisplayName("Исполнитель пишет отчёт под подзадачей и получает роль исполнителя (BR-SUB-4)")
    void executorPostsWithExecutorRole() throws IOException {
        User leader = electLeader();
        UUID subtaskId = subtask(leader, members.get(0).getId());

        SubtaskReportResponse report = reportService.postToSubtask(
                members.get(0).getId(), taskId(), subtaskId, "Петли куплены", null);

        assertThat(report.subtaskId()).isEqualTo(subtaskId);
        assertThat(report.taskId()).isEqualTo(taskId());
        assertThat(report.reports()).hasSize(1);
        ReportEntry entry = report.reports().get(0);
        assertThat(entry.body()).isEqualTo("Петли куплены");
        assertThat(entry.authorId()).isEqualTo(members.get(0).getId());
        assertThat(entry.authorRole())
                .as("автор — исполнитель, а не лидер задачи")
                .isEqualTo(ReportAuthorRole.EXECUTOR);
        assertThat(report.canReport())
                .as("исполнителю можно писать ещё")
                .isTrue();
    }

    @Test
    @DisplayName("Лидер задачи пишет под подзадачей и получает роль лидера (BR-SUB-4)")
    void leaderPostsWithLeaderRole() throws IOException {
        User leader = electLeader();
        UUID subtaskId = subtask(leader, members.get(0).getId());

        ReportEntry entry = reportService.postToSubtask(
                leader.getId(), taskId(), subtaskId, "Проверил", null)
                .reports().get(0);

        assertThat(entry.authorRole()).isEqualTo(ReportAuthorRole.LEADER);
    }

    @Test
    @DisplayName("Посторонний член отчёт не пишет: 403-исключение (BR-SUB-4)")
    void strangerCannotPost() {
        User leader = electLeader();
        UUID subtaskId = subtask(leader, members.get(0).getId());

        assertThatThrownBy(() -> reportService.postToSubtask(
                members.get(1).getId(), taskId(), subtaskId, "Отчёт", null))
                .as("ведущий — исполнитель или лидер, а не любой член")
                .isInstanceOf(NotLeaderException.class);
        assertThat(reportRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Роль автора не переписывается после смены лидера (BR-SUB-4)")
    void roleIsSnapshot() throws IOException {
        User leader = electLeader();
        UUID subtaskId = subtask(leader, members.get(0).getId());
        reportService.postToSubtask(leader.getId(), taskId(), subtaskId, "Отчёт лидера", null);

        // Обгон: член 1 собирает больше поддержки и становится лидером.
        User next = members.get(1);
        legitimacyService.delegate(members.get(0).getId(), proposalId, next.getId());
        legitimacyService.delegate(leader.getId(), proposalId, next.getId());
        legitimacyService.nominateForTask(next.getId(), taskId(), 9000L);

        SubtaskReportResponse after = reportService.subtaskReport(
                members.get(2).getId(), taskId(), subtaskId);

        assertThat(after.reports().get(0).authorRole())
                .as("отчёт написан лидером и остаётся отчётом лидера")
                .isEqualTo(ReportAuthorRole.LEADER);
    }

    @Test
    @DisplayName("Ответ на комментарий даёт только ведущий отчёта (BR-SUB-4)")
    void onlyLeadReplies() throws IOException {
        User leader = electLeader();
        UUID subtaskId = subtask(leader, members.get(0).getId());
        UUID reportId = reportService.postToSubtask(
                members.get(0).getId(), taskId(), subtaskId, "Петли куплены", null)
                .reports().get(0).id();
        UUID rootId = reportService.comment(members.get(1).getId(), reportId,
                new CommentRequest("Фото есть?", null)).get(0).id();

        assertThat(reportService.comment(members.get(0).getId(), reportId,
                new CommentRequest("Фото в отчёте", rootId.toString())))
                .as("исполнитель — ведущий и отвечает")
                .hasSize(1);

        assertThatThrownBy(() -> reportService.comment(members.get(1).getId(), reportId,
                new CommentRequest("Ещё вопрос", rootId.toString())))
                .as("посторонний комментирует, но не отвечает")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ведущий");
    }

    @Test
    @DisplayName("В закрытой задаче отчёты подзадачи только читаются (BR-SUB-9)")
    void closedTaskFreezesSubtaskReports() throws IOException {
        User leader = electLeader();
        UUID subtaskId = subtask(leader, members.get(0).getId());
        reportService.postToSubtask(members.get(0).getId(), taskId(), subtaskId, "Готово", null);
        closeTask();

        assertThat(reportService.subtaskReport(members.get(0).getId(), taskId(), subtaskId)
                .reports())
                .as("история остаётся читаемой")
                .hasSize(1);
        assertThat(reportService.subtaskReport(members.get(0).getId(), taskId(), subtaskId)
                .canReport())
                .as("новых отчётов в закрытой задаче нет")
                .isFalse();

        assertThatThrownBy(() -> reportService.postToSubtask(
                members.get(0).getId(), taskId(), subtaskId, "Поздно", null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Отчёты подзадачи не смешиваются с отчётами задачи (BR-SUB-4)")
    void subtaskReportsAreSeparate() throws IOException {
        User leader = electLeader();
        UUID subtaskId = subtask(leader, null);
        reportService.post(leader.getId(), taskId(), "Отчёт задачи", null);
        reportService.postToSubtask(leader.getId(), taskId(), subtaskId, "Отчёт подзадачи", null);

        assertThat(reportService.report(leader.getId(), taskId()).reports())
                .extracting(ReportEntry::body)
                .containsExactly("Отчёт задачи");
        assertThat(reportService.subtaskReport(leader.getId(), taskId(), subtaskId).reports())
                .extracting(ReportEntry::body)
                .containsExactly("Отчёт подзадачи");
    }

    @Test
    @DisplayName("Сценарий целиком: декомпозиция → отчёт → заявка → закрытие → задача закрыта (BR-SUB-5, BR-SUB-9, BR-RISK-2)")
    void fullWorkflowEndsInReadOnlyBranch() throws IOException {
        User leader = electLeader();
        User executor = members.get(0);

        UUID subtaskId = subtask(leader, executor.getId());
        reportService.postToSubtask(executor.getId(), taskId(), subtaskId, "Петли куплены", null);
        subtaskService.claim(executor.getId(), taskId(), subtaskId);

        assertThat(subtaskService.close(leader.getId(), taskId(), subtaskId).stage())
                .isEqualTo(SubtaskStage.CLOSED);
        assertThat(reputationRepository.findAll())
                .as("закрытие подзадачи не начисляет репутацию (BR-SUB-7)")
                .isEmpty();

        closeTask();

        SubtaskReportResponse frozen =
                reportService.subtaskReport(executor.getId(), taskId(), subtaskId);
        assertThat(frozen.reports())
                .as("история работы остаётся читаемой")
                .extracting(ReportEntry::body)
                .containsExactly("Петли куплены");
        assertThat(frozen.frozen())
                .as("ветка только для чтения после закрытия задачи (BR-SUB-9)")
                .isTrue();
        assertThat(reputationRepository.findAll())
                .as("закрытие задачи репутации не даёт: её приносит признание (BR-REP-1)")
                .isEmpty();
    }

    @Test
    @DisplayName("У подзадачи нет бюджета и трат (BR-SUB-6)")
    void subtaskReportHasNoBudget() throws IOException {
        User leader = electLeader();
        UUID subtaskId = subtask(leader, null);
        reportService.postToSubtask(leader.getId(), taskId(), subtaskId, "Отчёт", null);

        SubtaskReportResponse response =
                reportService.subtaskReport(leader.getId(), taskId(), subtaskId);

        assertThat(response.taskId())
                .as("клиент ведёт к бюджету через задачу, а не через подзадачу")
                .isEqualTo(taskId());
        assertThat(response.reports()).hasSize(1);
        assertThat(expenseRepository.findAll())
                .as("отчёт под подзадачей не создаёт трату")
                .isEmpty();
    }

    @Test
    @DisplayName("Чужая подзадача и чужая задача — 404 (BR-SUB-10, BR-PRIV-1)")
    void foreignSubtaskIsNotFound() {
        User leader = electLeader();
        UUID otherTask = secondTask(leader);
        UUID foreign = subtaskService.create(leader.getId(), otherTask,
                new CreateSubtaskRequest(null, "Чужая", "Описание", null)).id();
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);

        assertThatThrownBy(() -> reportService.subtaskReport(leader.getId(), taskId(), foreign))
                .isInstanceOf(SubtaskNotFoundException.class);
        assertThatThrownBy(() -> reportService.subtaskReport(
                stranger.getId(), taskId(), foreign))
                .isInstanceOf(TaskNotFoundException.class);
    }

    private UUID subtask(User leader, UUID executorId) {
        return subtaskService.create(leader.getId(), taskId(),
                new CreateSubtaskRequest(null, "Купить петли", "Двадцать штук",
                        executorId == null ? null : executorId.toString()))
                .id();
    }

    private UUID secondTask(User leader) {
        UUID secondProposal = proposalService.create(leader.getId(),
                new CreateProposalRequest("Вторая тема", "Описание", 5000L)).id();
        legitimacyService.nominate(leader.getId(), secondProposal, 4000L);
        legitimacyService.delegate(members.get(0).getId(), secondProposal, leader.getId());
        legitimacyService.delegate(members.get(1).getId(), secondProposal, leader.getId());
        proposalService.vote(members.get(0).getId(), secondProposal, true);
        proposalService.vote(members.get(1).getId(), secondProposal, true);
        return taskRepository.findByProposalId(secondProposal).orElseThrow().getId();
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
        return leader;
    }

    private void closeTask() {
        User leader = mandateRepository.findActive(task()).orElseThrow().getLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);
    }

    private ru.peerflow.task.domain.Task task() {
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
