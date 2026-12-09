package ru.peerflow.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.ClosureService;

/**
 * Карточка задачи через HTTP ({@code BR-TASK-2}, {@code BR-TASK-3},
 * {@code BR-TASK-5}, {@code BR-PRIV-1}).
 *
 * <p>Проверяется контракт, который видит клиент: адрес от задачи, а не от
 * предложения, видимость члену и невидимость чужому, признак «я лидер» и
 * читаемость закрытой задачи. Правила выбора лидера и закрытия проверены в
 * {@code LeaderElectionTest} и {@code ClosureServiceTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TaskControllerTest extends PostgresTestBase {

    /** Цена лидера: чуть ниже потолка — бюджет задачи берётся из неё. */
    private static final long BUDGET = 10000L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TokenService tokenService;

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
    private ru.peerflow.proposal.repo.ProposalImageRepository imageRepository;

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
    @DisplayName("Карточка задачи: потолок, бюджет лидера и переход к предложению (BR-TASK-2, BR-TASK-3)")
    void returnsTaskCard() throws Exception {
        User leader = electLeader();

        JsonNode card = card(leader);

        assertThat(card.path("id").asText()).isEqualTo(taskId().toString());
        assertThat(card.path("proposalId").asText())
                .as("задача помнит своё предложение")
                .isEqualTo(proposalId.toString());
        assertThat(card.path("title").asText()).isEqualTo("Печать листовок");
        assertThat(card.path("ceiling").asLong())
                .as("потолок утвердило сообщество")
                .isEqualTo(12000L);
        assertThat(card.path("taskBudget").asLong())
                .as("бюджет задачи — цена лидера")
                .isEqualTo(BUDGET);
        assertThat(card.path("stage").asText()).isEqualTo("IN_WORK");
        assertThat(card.path("leaderId").asText()).isEqualTo(leader.getId().toString());
        assertThat(card.path("leaderName").asText()).isEqualTo("Член 2");
    }

    @Test
    @DisplayName("Кнопки видит только действующий лидер (BR-TASK-3)")
    void onlyLeaderGetsActions() throws Exception {
        User leader = electLeader();

        assertThat(card(leader).path("leader").asBoolean())
                .as("лидер видит кнопки отчёта и закрытия")
                .isTrue();
        assertThat(card(members.get(0)).path("leader").asBoolean())
                .as("остальные — нет")
                .isFalse();
    }

    @Test
    @DisplayName("Задача без лидера читается и ждёт кандидата (BR-TASK-4)")
    void leaderlessTaskIsReadable() throws Exception {
        proposalService.vote(members.get(0).getId(), proposalId, true);
        proposalService.vote(members.get(1).getId(), proposalId, true);

        JsonNode card = card(members.get(0));

        assertThat(card.path("stage").asText()).isEqualTo("IN_WORK");
        assertThat(card.path("leaderId").isNull())
                .as("лидера нет")
                .isTrue();
        assertThat(card.path("leaderName").isNull()).isTrue();
        assertThat(card.path("taskBudget").isNull())
                .as("бюджета задачи нет, пока лидера нет")
                .isTrue();
        assertThat(card.path("ceiling").asLong())
                .as("потолок остаётся утверждённым")
                .isEqualTo(12000L);
        assertThat(card.path("leader").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("Закрытая задача читается по прямому адресу (BR-TASK-5)")
    void closedTaskIsReadable() throws Exception {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);

        JsonNode card = card(members.get(0));

        assertThat(card.path("stage").asText()).isEqualTo("CLOSED");
        assertThat(card.path("decidedAt").isNull())
                .as("итог закрытия виден человеку")
                .isFalse();
        assertThat(card.path("leader").asBoolean())
                .as("кнопок в закрытой задаче нет")
                .isFalse();
    }

    @Test
    @DisplayName("Закрытая задача уходит из раздела, но читается по прямому адресу (BR-RANK-5)")
    void closedTaskLeavesListButStaysReachable() throws Exception {
        User leader = electLeader();
        assertThat(taskIdsInList()).containsExactly(taskId().toString());

        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);

        assertThat(taskIdsInList())
                .as("закрытая задача не висит в разделе «Задачи»")
                .doesNotContain(taskId().toString());
        assertThat(card(members.get(0)).path("stage").asText())
                .as("но по прямому адресу остаётся читаемой")
                .isEqualTo("CLOSED");
    }

    @Test
    @DisplayName("Предложение адресом задачи не открывается (BR-TASK-1)")
    void proposalIsNotAddressedAsTask() throws Exception {
        electLeader();

        mockMvc.perform(get("/api/tasks/{id}", proposalId)
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Чужое сообщество не видит задачу: 404 (BR-PRIV-1)")
    void taskOfOtherCommunityIsHidden() throws Exception {
        electLeader();
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);

        mockMvc.perform(get("/api/tasks/{id}", taskId())
                        .header("Authorization", bearer(stranger)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Заявка без членства задачу не видит: 403 (BR-PRIV-1)")
    void nonMemberIsForbidden() throws Exception {
        electLeader();
        User applicant = userRepository.save(User.register("petr", "hash", "Пётр"));

        mockMvc.perform(get("/api/tasks/{id}", taskId())
                        .header("Authorization", bearer(applicant)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Без токена задача недоступна (BR-PRIV-1)")
    void taskRequiresToken() throws Exception {
        electLeader();

        mockMvc.perform(get("/api/tasks/{id}", taskId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Карточка задачи показывает описания оформление, список — нет (BR-FORMAT-4, BR-POLL-6)")
    void taskCardCarriesPollsAndListDoesNot() throws Exception {
        proposalService.create(members.get(0).getId(), new CreateProposalRequest(
                ru.peerflow.proposal.domain.WorkKind.ONE_OFF,
                "Пилот кофе",
                "Описание\n\n[[poll:coffee]]",
                null, null, null, null, null,
                List.of(new ru.peerflow.proposal.web.dto.CreatePollRequest(
                        "coffee", "Какую машину берём?", List.of("Weissgauff", "Другая")))));
        UUID coffeeProposal = proposalRepository.findAll().stream()
                .filter(proposal -> proposal.getTitle().equals("Пилот кофе"))
                .findFirst()
                .orElseThrow()
                .getId();
        legitimacyService.nominate(members.get(2).getId(), coffeeProposal, 42_700L);
        legitimacyService.delegate(members.get(0).getId(), coffeeProposal, members.get(2).getId());
        legitimacyService.delegate(members.get(1).getId(), coffeeProposal, members.get(2).getId());
        proposalService.vote(members.get(0).getId(), coffeeProposal, true);
        proposalService.vote(members.get(1).getId(), coffeeProposal, true);

        UUID coffeeTask = taskRepository.findByProposalId(coffeeProposal).orElseThrow().getId();
        JsonNode card = objectMapper.readTree(mockMvc.perform(
                        get("/api/tasks/{id}", coffeeTask)
                                .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsByteArray());

        assertThat(card.path("description").asText())
                .as("задача показывает то же описание, что и предложение (BR-FORMAT-4)")
                .contains("[[poll:coffee]]");
        assertThat(card.path("polls")).hasSize(1);
        assertThat(card.path("polls").get(0).path("key").asText()).isEqualTo("coffee");
        assertThat(card.path("polls").get(0).path("canAnswer").asBoolean())
                .as("после решения ответить нельзя (BR-POLL-5)")
                .isFalse();

        JsonNode list = objectMapper.readTree(mockMvc.perform(get("/api/tasks")
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsByteArray());
        JsonNode listedCoffee = java.util.stream.StreamSupport
                .stream(list.spliterator(), false)
                .filter(item -> item.path("proposalId").asText()
                        .equals(coffeeProposal.toString()))
                .findFirst()
                .orElseThrow();
        assertThat(listedCoffee.path("polls"))
                .as("строка списка опросы не тянет (design.md, решение 6)")
                .isEmpty();
        assertThat(listedCoffee.path("images")).isEmpty();
    }

    private JsonNode card(User viewer) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        get("/api/tasks/{id}", taskId())
                                .header("Authorization", bearer(viewer)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        return objectMapper.readTree(response.getContentAsByteArray());
    }

    /**
     * Идентификаторы задач из раздела «Задачи» списка (`BR-RANK-5`).
     *
     * <p>Список читаем через HTTP, а не через сервис: правило «закрытая задача
     * уходит из раздела» должно проверяться на том ответе, который видит
     * клиент.
     */
    private List<String> taskIdsInList() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        get("/api/tasks")
                                .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        JsonNode list = objectMapper.readTree(response.getContentAsByteArray());
        List<String> ids = new ArrayList<>();
        list.forEach(node -> ids.add(node.path("id").asText()));
        return ids;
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

    private UUID taskId() {
        return taskRepository.findByProposalId(proposalId).orElseThrow().getId();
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
        closureVoteRepository.deleteAll();
        reputationRepository.deleteAll();
        mandateRepository.deleteAll();
        candidateRepository.deleteAll();
        candidacyRepository.deleteAll();
        eventRepository.deleteAll();
        taskRepository.deleteAll();
        imageRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
