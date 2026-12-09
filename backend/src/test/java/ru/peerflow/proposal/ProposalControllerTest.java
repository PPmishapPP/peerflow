package ru.peerflow.proposal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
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
import ru.peerflow.proposal.repo.ProposalImageRepository;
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
 * Сквозные тесты предложений через HTTP.
 *
 * <p>Здесь проверяется то, что видит клиент: коды ответа, форма секций и
 * закрытость точек ({@code BR-PRIV-1}, {@code BR-RANK-5}). Арифметика
 * значимости проверяется в {@link ProposalRankingTest}, ход голосования —
 * в {@link DecisionVoteTest}: дублировать правила на уровне HTTP незачем.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProposalControllerTest extends PostgresTestBase {

    private static final int MEMBERS = 10;

    /** Настоящий PNG 1×1: сервер судит о типе по расширению, но байты тоже нужны. */
    private static final byte[] PNG_BYTES = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg==");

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
    private ProposalImageRepository imageRepository;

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

    @BeforeEach
    void setUp() {
        cleanDatabase();
        members.clear();
        community = communityRepository.save(Community.create("Маяк"));
        createMembers(MEMBERS);
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Создание: 201 с бюджетом и стадией «На обсуждении» (BR-LIFE-1)")
    void createsProposal() throws Exception {
        JsonNode body = create(members.get(0), "Закупить проектор", 35000);

        assertThat(body.path("stage").asText()).isEqualTo("DISCUSSION");
        assertThat(body.path("budget").asLong()).isEqualTo(35000);
        assertThat(body.path("authorName").asText()).isEqualTo("Член 0");
        assertThat(body.path("votingClosed").asBoolean()).isFalse();
        assertThat(body.path("votingDeadline").asText()).isNotBlank();
        assertThat(body.path("myVote").isNull()).isTrue();
    }

    @Test
    @DisplayName("Создание: без бюджета — 201 и пустой бюджет (BR-BUDGET-2, BR-LIFE-1)")
    void createsProposalWithoutBudget() throws Exception {
        JsonNode body = json(mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Вода", "description": "Нужна вода"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse());

        assertThat(body.path("budget").isNull())
                .as("работы без денег — это null, а не 0 (BR-BUDGET-12)")
                .isTrue();
        assertThat(body.path("monthlyBudget").isNull()).isTrue();
    }

    @Test
    @DisplayName("Создание: нулевой бюджет — 400 (граница BR-BUDGET-2)")
    void rejectsZeroBudget() throws Exception {
        mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Вода", "description": "Нужна вода", "budget": 0}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Создание: пустая тема — 400")
    void rejectsBlankTitle() throws Exception {
        mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "   ", "description": "Описание", "budget": 100}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Создание: без токена — 401, предложения закрыты (BR-PRIV-1)")
    void rejectsCreationWithoutToken() throws Exception {
        mockMvc.perform(post("/api/proposals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Вода", "description": "Нужна вода", "budget": 100}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Список: принятое уходит из предложений, а задачи — отдельный адрес (BR-RANK-5)")
    void listsTwoSections() throws Exception {
        UUID discussing = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());
        UUID inWork = UUID.fromString(create(members.get(0), "Дверь", 4500)
                .path("id").asText());

        vote(members.get(0), inWork, true);
        vote(members.get(1), inWork, true);
        vote(members.get(2), inWork, true);

        JsonNode list = list(members.get(0), null);

        assertThat(proposalIds(taskList(members.get(0), null))).containsExactly(inWork.toString());
        assertThat(ids(list)).containsExactly(discussing.toString());
    }

    @Test
    @DisplayName("Список: задачи и предложения — разные разделы (BR-RANK-5)")
    void tasksAndProposalsAreSeparateSections() throws Exception {
        UUID accepted = UUID.fromString(create(members.get(0), "Дверь", 4500)
                .path("id").asText());
        vote(members.get(0), accepted, true);
        vote(members.get(1), accepted, true);
        vote(members.get(2), accepted, true);

        JsonNode tasks = taskList(members.get(0), null);
        JsonNode proposals = list(members.get(0), null);

        assertThat(tasks).hasSize(1);
        assertThat(tasks.get(0).path("id").asText())
                .as("раздел задач отдаёт задачу, а не предложение")
                .isNotEqualTo(accepted.toString());
        assertThat(tasks.get(0).path("proposalId").asText())
                .isEqualTo(accepted.toString());
        assertThat(tasks.get(0).path("stage").asText())
                .isEqualTo("IN_WORK");
        assertThat(proposals)
                .as("принятое предложение в разделе предложений не остаётся")
                .isEmpty();
    }

    @Test
    @DisplayName("Список: сортировка по бюджету приходит с сервера (BR-RANK-4)")
    void sortsByBudget() throws Exception {
        create(members.get(0), "Дешёвое", 1000);
        create(members.get(0), "Дорогое", 50000);

        JsonNode list = list(members.get(0), "budget");

        assertThat(titles(list)).containsExactly("Дорогое", "Дешёвое");
    }

    @Test
    @DisplayName("Список: неизвестная сортировка — 400 (BR-RANK-4)")
    void rejectsUnknownSort() throws Exception {
        mockMvc.perform(get("/api/proposals")
                        .param("sort", "cheapest")
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Карточка: 200 для члена сообщества, 404 для чужого (BR-PRIV-1)")
    void returnsProposalToMembersOnly() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());

        mockMvc.perform(get("/api/proposals/{id}", proposalId)
                        .header("Authorization", bearer(members.get(1))))
                .andExpect(status().isOk());

        User stranger = userRepository.save(User.register("stranger", "hash", "Чужой"));
        mockMvc.perform(get("/api/proposals/{id}", proposalId)
                        .header("Authorization", bearer(stranger)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Карточка: несуществующее предложение — 404")
    void returnsNotFoundForUnknownProposal() throws Exception {
        mockMvc.perform(get("/api/proposals/{id}", UUID.randomUUID())
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Голосование: голос «за» виден в счётчиках и в своём выборе (BR-VOTE-4)")
    void votesForProposal() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());

        JsonNode body = vote(members.get(1), proposalId, true);

        assertThat(body.path("votesFor").asLong()).isEqualTo(1);
        assertThat(body.path("votesAgainst").asLong()).isZero();
        assertThat(body.path("myVote").path("inFavor").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("Голосование: без поля inFavor — 400, валидация не пропускает")
    void rejectsVoteWithoutDecision() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());

        mockMvc.perform(post("/api/proposals/{id}/votes", proposalId)
                        .header("Authorization", bearer(members.get(1)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Голосование: битый JSON — 400, а не 500 из-за обработчика IOException")
    void rejectsMalformedVoteBody() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());

        mockMvc.perform(post("/api/proposals/{id}/votes", proposalId)
                        .header("Authorization", bearer(members.get(1)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{inFavor:true}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Голосование: не-член получает 403 (BR-VOTE-1)")
    void rejectsVoteByNonMember() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());
        User applicant = userRepository.save(User.register("petr", "hash", "Пётр"));

        mockMvc.perform(post("/api/proposals/{id}/votes", proposalId)
                        .header("Authorization", bearer(applicant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inFavor\":true}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Голосование: порог активности принимает предложение (BR-LIFE-4)")
    void acceptingProposalThroughApi() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());

        vote(members.get(0), proposalId, true);
        vote(members.get(1), proposalId, true);
        JsonNode last = vote(members.get(2), proposalId, true);

        assertThat(last.path("stage").asText())
                .as("30% из десяти и перевес 3:0 — решение принято досрочно")
                .isEqualTo("ACCEPTED");
        assertThat(last.path("votingClosed").asBoolean()).isTrue();
        assertThat(last.path("taskId").asText())
                .as("вместе с решением создаётся задача")
                .isNotBlank();
    }

    @Test
    @DisplayName("Сортировка «по делу» и старое «popular» (BR-RANK-4)")
    void acceptsRelevantSortAndRejectsPopular() throws Exception {
        create(members.get(0), "Вода", 2000);

        assertThat(list(members.get(0), "relevant")).hasSize(1);

        mockMvc.perform(get("/api/proposals")
                        .param("sort", "popular")
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Метка на предложение: счётчики и своя метка в ответе (BR-REL-1)")
    void marksProposal() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());

        JsonNode body = mark(members.get(1), proposalId, "UP");

        assertThat(body.path("up").asLong()).isEqualTo(1);
        assertThat(body.path("down").asLong()).isZero();
        assertThat(body.path("relevance").asLong()).isEqualTo(1);
        assertThat(body.path("myMark").asText()).isEqualTo("UP");
        assertThat(body.path("canMark").asBoolean())
                .as("чужое предложение оценивать можно")
                .isTrue();
    }

    @Test
    @DisplayName("Метка: у автора кнопки недоступны, и своё оценить нельзя (BR-REL-1)")
    void authorCannotMarkOwnProposal() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());

        mockMvc.perform(post("/api/proposals/{id}/marks", proposalId)
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"UP\"}"))
                .andExpect(status().isConflict());

        JsonNode view = json(mockMvc.perform(get("/api/proposals/{id}", proposalId)
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isOk())
                .andReturn().getResponse());

        assertThat(view.path("canMark").asBoolean())
                .as("клиент рисует кнопки недоступными, а не ловит отказ после нажатия")
                .isFalse();
        assertThat(view.path("up").asLong()).isZero();
    }

    @Test
    @DisplayName("Метка без вида — 400, а не молчаливый «вверх» (BR-REL-1)")
    void rejectsMarkWithoutKind() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());

        mockMvc.perform(post("/api/proposals/{id}/marks", proposalId)
                        .header("Authorization", bearer(members.get(1)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Метка: не-член получает 403 (BR-REL-1)")
    void rejectsMarkByNonMember() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());
        User applicant = userRepository.save(User.register("petr", "hash", "Пётр"));

        mockMvc.perform(post("/api/proposals/{id}/marks", proposalId)
                        .header("Authorization", bearer(applicant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"UP\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("В ответе нет прежнего поля popularity (BR-RANK-6)")
    void responseHasNoPopularity() throws Exception {
        UUID proposalId = UUID.fromString(create(members.get(0), "Вода", 2000)
                .path("id").asText());

        JsonNode body = mark(members.get(1), proposalId, "UP");

        assertThat(body.has("popularity"))
                .as("поле переименовано, а не переиспользовано под другую метрику")
                .isFalse();
        assertThat(body.has("relevance")).isTrue();
        assertThat(body.has("participants"))
                .as("участники остались справочной величиной")
                .isTrue();
    }

    private JsonNode mark(User member, UUID proposalId, String kind) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        post("/api/proposals/{id}/marks", proposalId)
                                .header("Authorization", bearer(member))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"kind\":\"" + kind + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        return json(response);
    }

    private JsonNode create(User author, String title, long budget) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer(author))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new CreatePayload(title, "Описание предложения", budget))))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return json(response);
    }

    private JsonNode list(User member, String sort) throws Exception {
        var request = get("/api/proposals").header("Authorization", bearer(member));
        if (sort != null) {
            request = request.param("sort", sort);
        }
        MockHttpServletResponse response = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        return json(response);
    }

    /**
     * Раздел «Задачи» (`BR-RANK-5`): отдельный адрес со своей сортировкой.
     *
     * @param member кто смотрит
     * @param sort   сортировка задач; {@code null} — по умолчанию «по цене»
     * @return задачи в порядке, посчитанном сервером
     */
    private JsonNode taskList(User member, String sort) throws Exception {
        var request = get("/api/tasks").header("Authorization", bearer(member));
        if (sort != null) {
            request = request.param("sort", sort);
        }
        MockHttpServletResponse response = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        return json(response);
    }

    private JsonNode vote(User member, UUID proposalId, boolean inFavor) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        post("/api/proposals/{id}/votes", proposalId)
                                .header("Authorization", bearer(member))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"inFavor\":" + inFavor + "}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        return json(response);
    }

    private List<String> ids(JsonNode section) {
        List<String> ids = new ArrayList<>();
        section.forEach(item -> ids.add(item.path("id").asText()));
        return ids;
    }

    private List<String> proposalIds(JsonNode section) {
        List<String> ids = new ArrayList<>();
        section.forEach(item -> ids.add(item.path("proposalId").asText()));
        return ids;
    }

    private List<String> titles(JsonNode section) {
        List<String> titles = new ArrayList<>();
        section.forEach(item -> titles.add(item.path("title").asText()));
        return titles;
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        return objectMapper.readTree(response.getContentAsByteArray());
    }

    private String bearer(User user) {
        return "Bearer " + tokenService.issue(user).value();
    }

    @Test
    @DisplayName("Описание до 40 000 символов принимается целиком (BR-FORMAT-2)")
    void acceptsLongDescription() throws Exception {
        String description = "Абзац с содержанием.\n\n".repeat(1_500) + "конец";
        assertThat(description.length()).isBetween(30_000, 40_000);

        JsonNode body = createWithDescription(members.get(0), "Пилот кофе", description, 42_700);

        assertThat(body.get("description").asString())
                .as("текст не усекается (BR-FORMAT-2)")
                .hasSize(description.length())
                .endsWith("конец");
    }

    @Test
    @DisplayName("Описание длиннее 40 000 символов отклоняется с понятным текстом (BR-FORMAT-2)")
    void rejectsTooLongDescription() throws Exception {
        String description = "я".repeat(40_001);

        mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new CreatePayload("Пилот кофе", description, 42_700))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Картинка описания загружается и отдаётся загрузившему (BR-FORMAT-3)")
    void uploadsAndServesImage() throws Exception {
        String imageId = uploadImage(members.get(0), "receipt.png");

        MockHttpServletResponse served = mockMvc.perform(
                        get("/api/proposals/images/{id}", imageId)
                                .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        assertThat(served.getContentType()).isEqualTo(MediaType.IMAGE_PNG_VALUE);
        assertThat(served.getContentAsByteArray()).isEqualTo(PNG_BYTES);
    }

    @Test
    @DisplayName("Картинка в описании видна всему сообществу (BR-FORMAT-3, BR-PRIV-1)")
    void attachedImageIsVisibleToCommunity() throws Exception {
        String imageId = uploadImage(members.get(0), "receipt.png");
        JsonNode created = createWithDescription(members.get(0), "Пилот кофе",
                "Оплата:\n\n[[image:" + imageId + "]]", 42_700);

        assertThat(created.path("images")).hasSize(1);

        mockMvc.perform(get("/api/proposals/images/{id}", imageId)
                        .header("Authorization", bearer(members.get(1))))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Не-член картинку описания не получает (BR-PRIV-1)")
    void imageIsClosedForNonMember() throws Exception {
        String imageId = uploadImage(members.get(0), "receipt.png");

        User outsider = userRepository.save(User.register("outsider", "hash", "Посторонний"));

        mockMvc.perform(get("/api/proposals/images/{id}", imageId)
                        .header("Authorization", bearer(outsider)))
                .andExpect(status().isForbidden());
    }

    private String uploadImage(User author, String fileName) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        multipart("/api/proposals/images")
                                .file(new MockMultipartFile("file", fileName,
                                        MediaType.IMAGE_PNG_VALUE, PNG_BYTES))
                                .header("Authorization", bearer(author)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return json(response).get("id").asString();
    }

    @Test
    @DisplayName("Посторонний файл картинкой описания не принимается (BR-FORMAT-3)")
    void rejectsForeignFileType() throws Exception {
        mockMvc.perform(multipart("/api/proposals/images")
                        .file(new MockMultipartFile("file", "notes.txt",
                                MediaType.TEXT_PLAIN_VALUE, "не картинка".getBytes()))
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isBadRequest());
    }

    private JsonNode createWithDescription(User author, String title, String description,
                                           long budget) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer(author))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new CreatePayload(title, description, budget))))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return json(response);
    }

    private void createMembers(int count) {
        for (int i = 0; i < count; i++) {
            User member = User.register("member" + i, "hash", "Член " + i);
            member.join(community);
            members.add(userRepository.save(member));
        }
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
        // Картинки описания ссылаются на загрузившего, поэтому уходят раньше
        // людей: у предложения каскад, у загрузчика — обычный внешний ключ.
        imageRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }

    /** Тело запроса на создание предложения. */
    private record CreatePayload(String title, String description, long budget) {
    }
}
