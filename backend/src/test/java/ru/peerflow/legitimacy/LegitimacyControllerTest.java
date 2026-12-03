package ru.peerflow.legitimacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ru.peerflow.auth.service.TokenService;
import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.legitimacy.repo.CandidacyRepository;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;

/**
 * Сквозные тесты легитимности через HTTP ({@code BR-LEGIT-2}–{@code BR-LEGIT-5},
 * {@code BR-LEADER-1}, {@code BR-LEADER-9}, {@code BR-PRIV-1}).
 *
 * <p>Проверяется то, что видит клиент: коды ответа, форма тела и закрытость
 * точек. До решения «делаем» доверие живёт у предложения, после — у задачи
 * ({@code BR-LEGIT-2}); поэтому проверяются оба адреса. Выбор лидера и обгон
 * здесь не дублируются — они проверены в {@link LeaderElectionTest} на домене.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LegitimacyControllerTest extends PostgresTestBase {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private TaskRepository taskRepository;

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
    private ClosureVoteRepository closureVoteRepository;

    @Autowired
    private ReportRepository reportRepository;

    @Autowired
    private ReportCommentRepository reportCommentRepository;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private BudgetExpenseRepository expenseRepository;

    private Community community;
    private User anna;
    private User boris;
    private UUID proposalId;

    @BeforeEach
    void setUp() throws Exception {
        cleanDatabase();
        community = communityRepository.save(Community.create("Маяк"));
        anna = member("anna", "Анна");
        boris = member("boris", "Борис");
        proposalId = createProposal();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Доска предложения: пустые кандидаты и нулевая передача (BR-LEGIT-2)")
    void emptyProposalBoard() throws Exception {
        JsonNode board = json(mockMvc.perform(get("/api/proposals/{id}/legitimacy", proposalId)
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(board.path("candidates")).isEmpty();
        assertThat(board.path("total").asLong()).isZero();
        assertThat(board.path("members").asLong()).isEqualTo(2);
        assertThat(board.path("leader").isNull()).isTrue();
        assertThat(board.path("myDelegation").isNull()).isTrue();
        assertThat(board.path("taskId").isNull())
                .as("до решения задачи нет")
                .isTrue();
    }

    @Test
    @DisplayName("Выдвижение по предложению: 201 и кандидат в ответе (BR-LEADER-1)")
    void nominateByProposalAddsCandidacy() throws Exception {
        JsonNode board = json(mockMvc.perform(
                        post("/api/proposals/{id}/legitimacy/candidates", proposalId)
                                .header("Authorization", bearer(boris))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"price\": 9000}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());

        assertThat(board.path("candidates")).hasSize(1);
        assertThat(board.path("candidates").get(0).path("memberId").asText())
                .isEqualTo(boris.getId().toString());
        assertThat(board.path("candidates").get(0).path("price").asLong())
                .as("цена кандидата видна до голосования (BR-BUDGET-9)")
                .isEqualTo(9000L);
        assertThat(board.path("candidates").get(0).path("me").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("Доска: у кандидата виден признак фото (BR-WEB-12)")
    void candidateCarriesAvatarFlag() throws Exception {
        boris.updateAvatarPath("avatars/boris-1.png");
        userRepository.save(boris);

        JsonNode board = json(mockMvc.perform(
                        post("/api/proposals/{id}/legitimacy/candidates", proposalId)
                                .header("Authorization", bearer(boris))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"price\": 9000}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());

        assertThat(board.path("candidates").get(0).path("hasAvatar").asBoolean())
                .as("фото показывается рядом с именем кандидата, а не инициалами")
                .isTrue();
    }

    @Test
    @DisplayName("Выдвижение без цены принимается, цена пуста (BR-BUDGET-12)")
    void nominateWithoutPriceIsAccepted() throws Exception {
        JsonNode board = json(mockMvc.perform(
                        post("/api/proposals/{id}/legitimacy/candidates", proposalId)
                                .header("Authorization", bearer(boris))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse());

        assertThat(board.path("candidates").get(0).path("price").isNull())
                .as("пустая цена значит «согласен с потолком» (BR-BUDGET-12)")
                .isTrue();
    }

    @Test
    @DisplayName("Выдвижение с ценой ноль сохраняет ноль (BR-BUDGET-12)")
    void nominateWithZeroPriceKeepsZero() throws Exception {
        JsonNode board = json(mockMvc.perform(
                        post("/api/proposals/{id}/legitimacy/candidates", proposalId)
                                .header("Authorization", bearer(boris))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"price\": 0}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse());

        assertThat(board.path("candidates").get(0).path("price").asLong())
                .as("ноль — осознанный отказ от денег, а не пустая цена")
                .isZero();
    }

    @Test
    @DisplayName("Цена выше потолка — 400 (BR-BUDGET-8)")
    void nominateRejectsPriceAboveCeiling() throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/legitimacy/candidates", proposalId)
                        .header("Authorization", bearer(boris))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"price\": 12001}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Передача легитимности по предложению: 200 и myDelegation (BR-LEGIT-2)")
    void delegateByProposalSetsMyDelegation() throws Exception {
        nominate(boris);

        JsonNode board = json(mockMvc.perform(
                        post("/api/proposals/{id}/legitimacy/{candidate}",
                                proposalId, boris.getId())
                                .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(board.path("myDelegation").asText()).isEqualTo(boris.getId().toString());
        assertThat(board.path("total").asLong()).isEqualTo(1);
        assertThat(board.path("candidates").get(0).path("support").asLong()).isEqualTo(1);
    }

    @Test
    @DisplayName("Отзыв легитимности по предложению: 200 и пустая передача (BR-LEGIT-5)")
    void revokeByProposalClearsDelegation() throws Exception {
        nominate(boris);
        delegate(anna, boris);

        JsonNode board = json(mockMvc.perform(
                        delete("/api/proposals/{id}/legitimacy", proposalId)
                                .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(board.path("myDelegation").isNull()).isTrue();
        assertThat(board.path("total").asLong()).isZero();
        assertThat(board.path("candidates").get(0).path("support").asLong()).isZero();
    }

    @Test
    @DisplayName("Передать легитимность себе — 400 (BR-LEGIT-2)")
    void cannotDelegateToSelf() throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/legitimacy/{candidate}",
                        proposalId, anna.getId())
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("После решения доверие идёт по задаче (BR-LEGIT-2, BR-LEADER-9)")
    void afterDecisionLegitimacyMovesToTask() throws Exception {
        nominate(boris);
        acceptProposal();

        UUID taskId = taskId();
        JsonNode board = json(mockMvc.perform(get("/api/tasks/{id}/legitimacy", taskId)
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(board.path("taskId").asText()).isEqualTo(taskId.toString());
        assertThat(board.path("proposalId").asText()).isEqualTo(proposalId.toString());
        assertThat(board.path("candidates")).hasSize(1);
        assertThat(board.path("candidates").get(0).path("memberId").asText())
                .isEqualTo(boris.getId().toString());
    }

    @Test
    @DisplayName("Передача легитимности по задаче: 200 и myDelegation (BR-LEGIT-2)")
    void delegateByTaskSetsMyDelegation() throws Exception {
        nominate(boris);
        acceptProposal();
        UUID taskId = taskId();

        JsonNode board = json(mockMvc.perform(
                        post("/api/tasks/{id}/legitimacy/{candidate}", taskId, boris.getId())
                                .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(board.path("myDelegation").asText()).isEqualTo(boris.getId().toString());
        assertThat(board.path("leader").path("memberId").asText())
                .as("обогнавший получает мандат по задаче")
                .isEqualTo(boris.getId().toString());
    }

    @Test
    @DisplayName("Доска: у лидера виден признак фото (BR-WEB-12)")
    void leaderCarriesAvatarFlag() throws Exception {
        boris.updateAvatarPath("avatars/boris-1.png");
        userRepository.save(boris);
        nominate(boris);
        acceptProposal();

        JsonNode board = json(mockMvc.perform(
                        post("/api/tasks/{id}/legitimacy/{candidate}", taskId(), boris.getId())
                                .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(board.path("leader").path("hasAvatar").asBoolean())
                .as("фото лидера показывается рядом с именем")
                .isTrue();
    }

    @Test
    @DisplayName("Выдвижение по задаче: 201 и кандидат в ответе (BR-LEADER-1)")
    void nominateByTaskAddsCandidate() throws Exception {
        nominate(boris);
        acceptProposal();
        UUID taskId = taskId();

        JsonNode board = json(mockMvc.perform(
                        post("/api/tasks/{id}/legitimacy/candidates", taskId)
                                .header("Authorization", bearer(anna))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"price\": 7000}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());

        assertThat(board.path("candidates"))
                .extracting(candidate -> candidate.path("memberId").asText())
                .contains(anna.getId().toString());
        assertThat(board.path("candidates").findValuesAsText("price"))
                .contains("7000");
    }

    @Test
    @DisplayName("Чужое сообщество не видно: 404 (BR-PRIV-1)")
    void otherCommunityIsHidden() throws Exception {
        nominate(boris);
        acceptProposal();
        UUID taskId = taskId();
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);

        mockMvc.perform(get("/api/proposals/{id}/legitimacy", proposalId)
                        .header("Authorization", bearer(stranger)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/tasks/{id}/legitimacy", taskId)
                        .header("Authorization", bearer(stranger)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/tasks/{id}/legitimacy/{candidate}", taskId, boris.getId())
                        .header("Authorization", bearer(stranger)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Без токена доска недоступна (BR-PRIV-1)")
    void boardRequiresToken() throws Exception {
        mockMvc.perform(get("/api/proposals/{id}/legitimacy", proposalId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Профиль: передачи доверия и репутация (BR-LEGIT-2, BR-REP-2)")
    void myLegitimacyShowsDelegationsAndReputation() throws Exception {
        nominate(boris);
        delegate(anna, boris);

        JsonNode profile = json(mockMvc.perform(get("/api/me/legitimacy")
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(profile.path("reputation").asLong()).isZero();
        assertThat(profile.path("delegations")).hasSize(1);
        JsonNode row = profile.path("delegations").get(0);
        assertThat(row.path("proposalId").asText()).isEqualTo(proposalId.toString());
        assertThat(row.path("title").asText()).isEqualTo("Аренда помещения");
        assertThat(row.path("recipientId").asText()).isEqualTo(boris.getId().toString());
        assertThat(row.path("recipientName").asText()).isEqualTo("Борис");
    }

    @Test
    @DisplayName("Профиль: предложение без переданной легитимности тоже видно (BR-LEGIT-5)")
    void myLegitimacyShowsProposalsWithOwnLegitimacy() throws Exception {
        JsonNode profile = json(mockMvc.perform(get("/api/me/legitimacy")
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(profile.path("delegations")).hasSize(1);
        JsonNode row = profile.path("delegations").get(0);
        assertThat(row.path("proposalId").asText()).isEqualTo(proposalId.toString());
        assertThat(row.path("recipientId").isNull())
                .as("доверие у себя — это состояние, а не отсутствие строки")
                .isTrue();
        assertThat(row.path("recipientName").isNull()).isTrue();
    }

    @Test
    @DisplayName("Профиль: строка задачи отличается от строки предложения (BR-LEGIT-3)")
    void myLegitimacySeparatesTaskFromProposal() throws Exception {
        nominate(boris);
        acceptProposal();

        JsonNode profile = json(mockMvc.perform(get("/api/me/legitimacy")
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(profile.path("delegations")).hasSize(1);
        JsonNode row = profile.path("delegations").get(0);
        assertThat(row.path("taskId").asText())
                .as("после решения работа — задача")
                .isEqualTo(taskId().toString());
        assertThat(row.path("proposalId").isNull()).isTrue();
    }

    @Test
    @DisplayName("Профиль: легитимность разных задач не смешивается (BR-LEGIT-3)")
    void myLegitimacyKeepsProposalsSeparate() throws Exception {
        UUID otherProposal = anotherProposal();
        nominate(boris);
        delegate(anna, boris);
        mockMvc.perform(post("/api/proposals/{id}/legitimacy/{candidate}",
                        otherProposal, anna.getId())
                        .header("Authorization", bearer(boris)))
                .andExpect(status().isOk());

        JsonNode profile = json(mockMvc.perform(get("/api/me/legitimacy")
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        Map<String, String> byProposal = new HashMap<>();
        profile.path("delegations").forEach(row -> byProposal.put(
                row.path("proposalId").asText(),
                row.path("recipientId").isNull() ? "" : row.path("recipientId").asText()));
        assertThat(byProposal.get(proposalId.toString())).isEqualTo(boris.getId().toString());
        assertThat(byProposal.get(otherProposal.toString()))
                .as("по другой задаче доверие осталось у себя")
                .isEmpty();
    }

    @Test
    @DisplayName("Профиль: у передачи по предложению видна стадия обсуждения (BR-LEGIT-7)")
    void myLegitimacyCarriesProposalStage() throws Exception {
        JsonNode profile = json(mockMvc.perform(get("/api/me/legitimacy")
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        JsonNode row = profile.path("delegations").get(0);
        assertThat(row.path("stage").asText())
                .as("подпись приходит с сервера — клиент её не выводит (BR-WEB-5)")
                .isEqualTo("На обсуждении");
        assertThat(row.path("closureOpen").asBoolean())
                .as("у предложения закрытия работы не бывает")
                .isFalse();
    }

    @Test
    @DisplayName("Профиль: у передачи по задаче в работе видна её стадия (BR-LEGIT-7)")
    void myLegitimacyCarriesTaskStage() throws Exception {
        nominate(boris);
        delegate(anna, boris);
        acceptProposal();

        JsonNode profile = json(mockMvc.perform(get("/api/me/legitimacy")
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(profile.path("delegations")).hasSize(1);
        JsonNode row = profile.path("delegations").get(0);
        assertThat(row.path("taskId").asText()).isEqualTo(taskId().toString());
        assertThat(row.path("stage").asText()).isEqualTo("В работе");
        assertThat(row.path("closureOpen").asBoolean())
                .as("закрытие ещё не запускали")
                .isFalse();
    }

    @Test
    @DisplayName("Профиль: идущее закрытие видно в строке задачи (BR-LEGIT-7, BR-LIFE-8)")
    void myLegitimacyShowsOpenClosure() throws Exception {
        nominate(boris);
        delegate(anna, boris);
        acceptProposal();
        mockMvc.perform(post("/api/tasks/{id}/closure", taskId())
                        .header("Authorization", bearer(boris)))
                .andExpect(status().isCreated());

        JsonNode profile = json(mockMvc.perform(get("/api/me/legitimacy")
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        JsonNode row = profile.path("delegations").get(0);
        assertThat(row.path("stage").asText())
                .as("работа ещё идёт — сообщество только голосует о закрытии")
                .isEqualTo("В работе");
        assertThat(row.path("closureOpen").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("Профиль легитимности закрыт без токена (BR-PRIV-1)")
    void myLegitimacyRequiresToken() throws Exception {
        mockMvc.perform(get("/api/me/legitimacy"))
                .andExpect(status().isUnauthorized());
    }

    private UUID anotherProposal() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer(boris))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Второй проект", "description": "Другое", "budget": 5000}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return UUID.fromString(json(response).path("id").asText());
    }

    private void nominate(User user) throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/legitimacy/candidates", proposalId)
                        .header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"price\": 10000}"))
                .andExpect(status().isCreated());
    }

    private void delegate(User from, User to) throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/legitimacy/{candidate}",
                        proposalId, to.getId())
                        .header("Authorization", bearer(from)))
                .andExpect(status().isOk());
    }

    /**
     * Проводит предложение в работу двумя голосами «за» из двух: в сообществе
     * из двух человек досрочка наступает на обоих.
     */
    private void acceptProposal() throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/votes", proposalId)
                        .header("Authorization", bearer(anna))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inFavor\": true}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/proposals/{id}/votes", proposalId)
                        .header("Authorization", bearer(boris))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inFavor\": true}"))
                .andExpect(status().isOk());
    }

    private UUID taskId() {
        return taskRepository.findByProposalId(proposalId).orElseThrow().getId();
    }

    private UUID createProposal() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer(anna))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Аренда помещения", "description": "Описание", "budget": 12000}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return UUID.fromString(json(response).path("id").asText());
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
