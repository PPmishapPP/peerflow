package ru.peerflow.subtask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import ru.peerflow.auth.service.TokenService;
import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.legitimacy.repo.CandidacyRepository;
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
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.ClosureService;

/**
 * Подзадачи через HTTP ({@code BR-SUB-1} – {@code BR-SUB-5},
 * {@code BR-SUB-8} – {@code BR-SUB-10}).
 *
 * <p>Проверяется контракт, который видит клиент: адрес «задача → подзадача»,
 * коды ответов на отказ, плоский список с глубиной вместо вложенных детей и
 * серверные признаки кнопок ({@code BR-WEB-5}). Правила переходов и прав
 * проверены в {@code SubtaskTest} и {@code SubtaskServiceTest} — дублировать их
 * через HTTP незачем.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SubtaskControllerTest extends PostgresTestBase {

    /** Цена лидера: чуть ниже потолка — бюджет задачи берётся из неё. */
    private static final long BUDGET = 10000L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private SubtaskRepository subtaskRepository;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private LegitimacyService legitimacyService;

    @Autowired
    private ClosureService closureService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ClosureVoteRepository closureVoteRepository;

    @Autowired
    private LegitimacyEventRepository eventRepository;

    @Autowired
    private CandidacyRepository candidacyRepository;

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

    private Community community;
    private final List<User> members = new ArrayList<>();
    private UUID proposalId;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        members.clear();
        community = communityRepository.save(Community.create("Маяк"));
        for (int i = 0; i < 3; i++) {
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
    @DisplayName("Дерево подзадач приходит плоским списком с глубиной (BR-SUB-8)")
    void treeIsFlatWithDepth() throws Exception {
        User leader = electLeader();
        UUID root = create(leader, null, "Корень", null);
        UUID child = create(leader, root, "Ребёнок", null);

        JsonNode tree = tree(leader);

        assertThat(tree.path("taskId").asText()).isEqualTo(taskId().toString());
        assertThat(tree.path("canDecompose").asBoolean())
                .as("лидер в задаче в работе может дробить дальше")
                .isTrue();
        JsonNode subtasks = tree.path("subtasks");
        assertThat(subtasks).hasSize(2);
        assertThat(subtasks.get(0).path("id").asText()).isEqualTo(root.toString());
        assertThat(subtasks.get(0).path("depth").asInt()).isZero();
        assertThat(subtasks.get(0).path("parentId").isNull()).isTrue();
        assertThat(subtasks.get(1).path("id").asText()).isEqualTo(child.toString());
        assertThat(subtasks.get(1).path("depth").asInt()).isEqualTo(1);
        assertThat(subtasks.get(1).path("parentId").asText()).isEqualTo(root.toString());
        assertThat(subtasks.get(1).has("children"))
                .as("вложенных детей нет: клиент рисует присланное и не собирает дерево")
                .isFalse();
    }

    @Test
    @DisplayName("Создание возвращает 201 и подпись стадии (BR-SUB-1, BR-WEB-5)")
    void createsWith201() throws Exception {
        User leader = electLeader();

        MockHttpServletResponse response = mockMvc.perform(post("/api/tasks/{taskId}/subtasks", taskId())
                        .header("Authorization", bearer(leader))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Купить петли", "description": "Двадцать штук"}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();

        JsonNode created = json(response);
        assertThat(created.path("stage").asText()).isEqualTo("IN_WORK");
        assertThat(created.path("stageLabel").asText())
                .as("подпись стадии считает сервер")
                .isEqualTo("В работе");
        assertThat(created.path("executorId").asText()).isEqualTo(leader.getId().toString());
        assertThat(created.path("executorAssigned").asBoolean()).isFalse();
        assertThat(created.path("canClaim").asBoolean())
                .as("лидер и исполнитель в одном лице может заявить готовность")
                .isTrue();
    }

    @Test
    @DisplayName("Создаёт только лидер: остальным 403 (BR-SUB-1)")
    void createIsForbiddenForNonLeader() throws Exception {
        electLeader();

        mockMvc.perform(post("/api/tasks/{taskId}/subtasks", taskId())
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Петли", "description": "Двадцать штук"}
                                """))
                .andExpect(status().isForbidden());
        assertThat(subtaskRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Пустой заголовок — 400, а не подзадача без названия (BR-SUB-1)")
    void blankTitleIsBadRequest() throws Exception {
        User leader = electLeader();

        mockMvc.perform(post("/api/tasks/{taskId}/subtasks", taskId())
                        .header("Authorization", bearer(leader))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "   ", "description": "Двадцать штук"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Исполнитель назначается и снимается через PUT (BR-SUB-2)")
    void assignsAndClearsExecutor() throws Exception {
        User leader = electLeader();
        UUID subtaskId = create(leader, null, "Петли", null);

        JsonNode assigned = json(mockMvc.perform(
                        put("/api/tasks/{taskId}/subtasks/{id}/executor", taskId(), subtaskId)
                                .header("Authorization", bearer(leader))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"executorId\": \"" + members.get(0).getId() + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());
        assertThat(assigned.path("executorId").asText())
                .isEqualTo(members.get(0).getId().toString());
        assertThat(assigned.path("executorAssigned").asBoolean()).isTrue();

        JsonNode cleared = json(mockMvc.perform(
                        put("/api/tasks/{taskId}/subtasks/{id}/executor", taskId(), subtaskId)
                                .header("Authorization", bearer(leader))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"executorId\": null}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());
        assertThat(cleared.path("executorId").asText())
                .as("пустое назначение значит «исполняет лидер» (BR-SUB-3)")
                .isEqualTo(leader.getId().toString());
        assertThat(cleared.path("executorAssigned").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("Заявление и закрытие идут своими адресами (BR-SUB-5)")
    void claimAndClose() throws Exception {
        User leader = electLeader();
        UUID subtaskId = create(leader, null, "Петли", members.get(0).getId());

        JsonNode claimed = json(mockMvc.perform(
                        post("/api/tasks/{taskId}/subtasks/{id}/claim", taskId(), subtaskId)
                                .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());
        assertThat(claimed.path("stage").asText()).isEqualTo("ON_REVIEW");
        assertThat(claimed.path("stageLabel").asText()).isEqualTo("На проверке");
        assertThat(claimed.path("claimedAt").isNull()).isFalse();

        JsonNode closed = json(mockMvc.perform(
                        post("/api/tasks/{taskId}/subtasks/{id}/close", taskId(), subtaskId)
                                .header("Authorization", bearer(leader)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());
        assertThat(closed.path("stage").asText()).isEqualTo("CLOSED");
        assertThat(closed.path("canConfirm").asBoolean())
                .as("у закрытой подзадачи кнопок нет")
                .isFalse();
    }

    @Test
    @DisplayName("Закрытие незаявленной подзадачи — 409 (BR-SUB-5)")
    void closingUnclaimedIsConflict() throws Exception {
        User leader = electLeader();
        UUID subtaskId = create(leader, null, "Петли", null);

        mockMvc.perform(post("/api/tasks/{taskId}/subtasks/{id}/close", taskId(), subtaskId)
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Заявление посторонним — 403 (BR-SUB-5)")
    void claimByStrangerIsForbidden() throws Exception {
        User leader = electLeader();
        UUID subtaskId = create(leader, null, "Петли", members.get(0).getId());

        mockMvc.perform(post("/api/tasks/{taskId}/subtasks/{id}/claim", taskId(), subtaskId)
                        .header("Authorization", bearer(members.get(1))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Возврат в работу после закрытия не проходит без проверки (BR-SUB-5)")
    void reopenRequiresReview() throws Exception {
        User leader = electLeader();
        UUID subtaskId = create(leader, null, "Петли", null);

        mockMvc.perform(post("/api/tasks/{taskId}/subtasks/{id}/reopen", taskId(), subtaskId)
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Закрытая задача читается, но не меняется (BR-SUB-9, BR-TASK-5)")
    void closedTaskIsReadOnly() throws Exception {
        User leader = electLeader();
        UUID subtaskId = create(leader, null, "Петли", null);
        closeTask();

        assertThat(tree(leader).path("subtasks")).hasSize(1);
        assertThat(card(leader, subtaskId).path("stage").asText())
                .as("стадию подзадачи закрытие задачи не переписывает")
                .isEqualTo("IN_WORK");
        assertThat(tree(leader).path("canDecompose").asBoolean()).isFalse();
        // Клиент берёт режим чтения из этого признака (`BR-SUB-9`): стадия
        // подзадачи о заморозке ветки не говорит.
        assertThat(card(leader, subtaskId).path("frozen").asBoolean())
                .as("ветка заморожена закрытой задачей")
                .isTrue();

        mockMvc.perform(post("/api/tasks/{taskId}/subtasks", taskId())
                        .header("Authorization", bearer(leader))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Поздняя", "description": "Описание"}
                                """))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Подзадача другой задачи по этому адресу — 404 (BR-SUB-10)")
    void subtaskOfAnotherTaskIsNotFound() throws Exception {
        User leader = electLeader();
        UUID otherTask = secondTask(leader);
        UUID foreign = create(leader, otherTask, null, "Чужая", null);

        mockMvc.perform(get("/api/tasks/{taskId}/subtasks/{id}", taskId(), foreign)
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Чужое сообщество и заявка без членства подзадач не видят (BR-PRIV-1)")
    void otherCommunityAndApplicantAreRejected() throws Exception {
        User leader = electLeader();
        UUID subtaskId = create(leader, null, "Петли", null);
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);
        User applicant = userRepository.save(User.register("petr", "hash", "Пётр"));

        mockMvc.perform(get("/api/tasks/{taskId}/subtasks", taskId())
                        .header("Authorization", bearer(stranger)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/tasks/{taskId}/subtasks/{id}", taskId(), subtaskId)
                        .header("Authorization", bearer(applicant)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Без токена подзадачи недоступны (BR-PRIV-1)")
    void subtasksRequireToken() throws Exception {
        electLeader();

        mockMvc.perform(get("/api/tasks/{taskId}/subtasks", taskId()))
                .andExpect(status().isUnauthorized());
    }

    private JsonNode tree(User viewer) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        get("/api/tasks/{taskId}/subtasks", taskId())
                                .header("Authorization", bearer(viewer)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        return json(response);
    }

    private JsonNode card(User viewer, UUID subtaskId) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        get("/api/tasks/{taskId}/subtasks/{id}", taskId(), subtaskId)
                                .header("Authorization", bearer(viewer)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        return json(response);
    }

    private UUID create(User leader, UUID parentId, String title, UUID executorId)
            throws Exception {
        return create(leader, taskId(), parentId, title, executorId);
    }

    private UUID create(User leader, UUID taskId, UUID parentId, String title, UUID executorId)
            throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        post("/api/tasks/{taskId}/subtasks", taskId)
                                .header("Authorization", bearer(leader))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                        new CreateBody(
                                                parentId == null ? null : parentId.toString(),
                                                title,
                                                "Описание",
                                                executorId == null ? null : executorId.toString()))))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return UUID.fromString(json(response).path("id").asText());
    }

    /**
     * Тело запроса создания: идентификаторы строками, как их отправляет клиент.
     *
     * <p>Свой record, а не {@code Map}: {@code Map.of} не принимает
     * {@code null}, а «нет родителя» и «нет исполнителя» — штатные значения.
     */
    private record CreateBody(String parentId, String title, String description,
                              String executorId) {
    }

    /**
     * Вторая задача в том же сообществе: нужна, чтобы проверить адресацию
     * «подзадача принадлежит задаче из пути».
     */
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

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        return objectMapper.readTree(response.getContentAsByteArray());
    }

    private String bearer(User user) {
        return "Bearer " + tokenService.issue(user).value();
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
        candidacyRepository.deleteAll();
        eventRepository.deleteAll();
        taskRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
