package ru.peerflow.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import ru.peerflow.auth.service.TokenService;
import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.config.StorageProperties;
import ru.peerflow.discussion.repo.MessageRepository;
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

/**
 * Сквозные тесты отчётов и вложений через HTTP ({@code BR-LIFE-7},
 * {@code BR-BUDGET-4}, {@code BR-PRIV-1}).
 *
 * <p>Адреса идут от задачи, а не от предложения ({@code BR-TASK-1}): отчёт и
 * трата принадлежат задаче. Проверяется контракт, который видит клиент: коды
 * ответа, имя поля с файлом, заголовок скачивания и закрытость точек. Правила
 * «кто может отчитываться» и «сколько можно потратить» проверены в
 * {@link ReportServiceTest} — дублировать их через HTTP незачем.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReportControllerTest extends PostgresTestBase {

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
    private MessageRepository messageRepository;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private BudgetExpenseRepository expenseRepository;

    @Autowired
    private ReportRepository reportRepository;

    @Autowired
    private ReportCommentRepository reportCommentRepository;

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
    private StorageProperties storageProperties;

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
    @DisplayName("Отчёт с файлом: 201 и файл в ответе (BR-LIFE-7)")
    void reportWithFileIsCreated() throws Exception {
        User leader = electLeader();

        JsonNode report = json(mockMvc.perform(multipart("/api/tasks/{id}/reports", taskId())
                        .file(pdf())
                        .param("text", "Листовки напечатаны")
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());

        JsonNode entry = report.path("reports").get(0);
        assertThat(entry.path("body").asText()).isEqualTo("Листовки напечатаны");
        assertThat(entry.path("files")).hasSize(1);
        assertThat(entry.path("files").get(0).path("fileName").asText())
                .isEqualTo("листовки.pdf");
        assertThat(entry.path("files").get(0).path("authorName").asText()).isEqualTo("Член 2");
    }

    @Test
    @DisplayName("Отчёт с текстом: 201, текст в отчёте и пустой список файлов (BR-LIFE-7)")
    void reportWithTextOnlyIsCreated() throws Exception {
        User leader = electLeader();

        JsonNode report = json(mockMvc.perform(multipart("/api/tasks/{id}/reports", taskId())
                        .param("text", "Готово, листовки развезены")
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());

        JsonNode entry = report.path("reports").get(0);
        assertThat(entry.path("files")).isEmpty();
        assertThat(entry.path("body").asText()).isEqualTo("Готово, листовки развезены");
        assertThat(messageRepository.findAllForProposal(proposal()))
                .as("отчёт не превращается в сообщение обсуждения")
                .isEmpty();
    }

    @Test
    @DisplayName("Отчёт: у автора виден признак фото (BR-WEB-12)")
    void reportCarriesAuthorAvatarFlag() throws Exception {
        User leader = electLeader();
        leader.updateAvatarPath("avatars/leader-1.png");
        userRepository.save(leader);

        JsonNode report = json(mockMvc.perform(multipart("/api/tasks/{id}/reports", taskId())
                        .param("text", "С фото")
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());

        assertThat(report.path("reports").get(0).path("authorHasAvatar").asBoolean())
                .as("отчёт показывает фото лидера рядом с именем")
                .isTrue();
    }

    @Test
    @DisplayName("Пустой отчёт — 400 (BR-LIFE-7)")
    void emptyReportIsBadRequest() throws Exception {
        User leader = electLeader();

        mockMvc.perform(multipart("/api/tasks/{id}/reports", taskId())
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Недопустимый тип файла — 400 (BR-LIFE-7)")
    void forbiddenFileTypeIsBadRequest() throws Exception {
        User leader = electLeader();
        MockMultipartFile exe = new MockMultipartFile(
                "file", "virus.exe", "application/octet-stream", new byte[]{1, 2, 3});

        mockMvc.perform(multipart("/api/tasks/{id}/reports", taskId())
                        .file(exe)
                        .param("text", "отчёт")
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Отчёт не лидера — 403 (BR-LIFE-6)")
    void reportFromNonLeaderIsForbidden() throws Exception {
        electLeader();

        mockMvc.perform(multipart("/api/tasks/{id}/reports", taskId())
                        .param("text", "Отчёт от лица лидера")
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Файл скачивается как вложение с исходным именем (BR-LIFE-7)")
    void attachmentIsDownloaded() throws Exception {
        User leader = electLeader();
        JsonNode report = json(mockMvc.perform(multipart("/api/tasks/{id}/reports", taskId())
                        .file(pdf())
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());
        String url = report.path("reports").get(0).path("files").get(0).path("url").asText();

        MockHttpServletResponse response = mockMvc.perform(get(url)
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("attachment")))
                .andReturn()
                .getResponse();

        assertThat(response.getContentAsByteArray())
                .isEqualTo("%PDF-1.4 тест".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("Трата бюджета: 201 и остаток в ответе (BR-BUDGET-4)")
    void expenseIsCreated() throws Exception {
        User leader = electLeader();

        JsonNode report = json(mockMvc.perform(post("/api/tasks/{id}/expenses", taskId())
                        .header("Authorization", bearer(leader))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": 2500, "note": "Печать"}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());

        assertThat(report.path("budget").asLong()).isEqualTo(BUDGET);
        assertThat(report.path("spent").asLong()).isEqualTo(2500L);
        assertThat(report.path("remaining").asLong())
                .as("бюджет задачи — цена лидера (10000), а не потолок")
                .isEqualTo(7500L);
        assertThat(report.path("expenses").get(0).path("memberHasAvatar").asBoolean())
                .as("в журнале трат человек тоже назван — фото идёт рядом с именем")
                .isFalse();
    }

    @Test
    @DisplayName("Работа без денег: в ответе null вместо нулей (BR-BUDGET-12, BR-WEB-15)")
    void workWithoutMoneyReturnsNulls() throws Exception {
        UUID noBudgetProposal = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Субботник", "Описание", (Long) null)).id();
        User leader = members.get(2);
        legitimacyService.nominate(leader.getId(), noBudgetProposal, null);
        legitimacyService.delegate(members.get(0).getId(), noBudgetProposal, leader.getId());
        legitimacyService.delegate(members.get(1).getId(), noBudgetProposal, leader.getId());
        proposalService.vote(members.get(0).getId(), noBudgetProposal, true);
        proposalService.vote(members.get(1).getId(), noBudgetProposal, true);
        UUID noBudgetTask = taskRepository.findByProposalId(noBudgetProposal)
                .orElseThrow().getId();

        JsonNode report = json(mockMvc.perform(get("/api/tasks/{id}/report", noBudgetTask)
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(report.path("budget").isNull())
                .as("бюджета нет — приходит null, а не 0")
                .isTrue();
        assertThat(report.path("remaining").isNull()).isTrue();
        assertThat(report.path("canReport").asBoolean()).isTrue();
        assertThat(report.path("canSpend").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("Трата: у потратившего виден признак фото (BR-WEB-12)")
    void expenseCarriesMemberAvatarFlag() throws Exception {
        User leader = electLeader();
        leader.updateAvatarPath("avatars/leader-2.png");
        userRepository.save(leader);

        JsonNode report = json(mockMvc.perform(post("/api/tasks/{id}/expenses", taskId())
                        .header("Authorization", bearer(leader))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": 1000, "note": "Печать"}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());

        assertThat(report.path("expenses").get(0).path("memberHasAvatar").asBoolean())
                .as("фото потратившего показывается в журнале трат")
                .isTrue();
    }

    @Test
    @DisplayName("Нулевая трата — 400 (BR-BUDGET-4)")
    void zeroExpenseIsBadRequest() throws Exception {
        User leader = electLeader();

        mockMvc.perform(post("/api/tasks/{id}/expenses", taskId())
                        .header("Authorization", bearer(leader))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": 0}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Чужое сообщество не видит отчёт: 404 (BR-PRIV-1)")
    void reportOfOtherCommunityIsHidden() throws Exception {
        electLeader();
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);

        mockMvc.perform(get("/api/tasks/{id}/report", taskId())
                        .header("Authorization", bearer(stranger)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Отчёт предложения, а не задачи, адреса не имеет (BR-TASK-1)")
    void reportIsNotAddressedByProposal() throws Exception {
        User leader = electLeader();

        mockMvc.perform(get("/api/proposals/{id}/report", proposalId)
                        .header("Authorization", bearer(leader)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Без токена отчёт недоступен (BR-PRIV-1)")
    void reportRequiresToken() throws Exception {
        electLeader();

        mockMvc.perform(get("/api/tasks/{id}/report", taskId()))
                .andExpect(status().isUnauthorized());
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

    private MockMultipartFile pdf() {
        return new MockMultipartFile("file", "листовки.pdf", "application/pdf",
                "%PDF-1.4 тест".getBytes(StandardCharsets.UTF_8));
    }

    private ru.peerflow.proposal.domain.Proposal proposal() {
        return proposalRepository.findById(proposalId).orElseThrow();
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
        for (var attachment : attachmentRepository.findAll()) {
            Path path = storageProperties.rootPath().resolve(attachment.getPath());
            try {
                Files.deleteIfExists(path);
            } catch (Exception ignored) {
                // Файла может уже не быть.
            }
        }
        expenseRepository.deleteAll();
        attachmentRepository.deleteAll();
        reportCommentRepository.deleteAll();
        reportRepository.deleteAll();
        messageRepository.deleteAll();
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
