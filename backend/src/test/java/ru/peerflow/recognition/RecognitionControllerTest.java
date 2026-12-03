package ru.peerflow.recognition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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
import ru.peerflow.recognition.repo.RecognitionAccountRepository;
import ru.peerflow.recognition.repo.RecognitionGiftRepository;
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

/**
 * Признание через HTTP ({@code BR-RECOG-1} – {@code BR-RECOG-3}).
 *
 * <p>Проверяется контракт, который видит клиент: свой запас приходит с сервера,
 * жест возвращает новый остаток, отказы различимы по коду. Получатель в теле не
 * присылается — сервер выводит его по работе.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(RecognitionControllerTest.MovableClockConfiguration.class)
class RecognitionControllerTest extends PostgresTestBase {

    private static final int MEMBERS = 3;

    private static final long BUDGET = 10000L;

    private static final Instant START = Instant.parse("2026-11-20T09:00:00Z");

    private static final MovableClock MOVABLE = new MovableClock(START);

    @TestConfiguration
    static class MovableClockConfiguration {

        @Bean
        @Primary
        Clock movableClock() {
            return MOVABLE;
        }
    }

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
    private SubtaskService subtaskService;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private SubtaskRepository subtaskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private LegitimacyEventRepository eventRepository;

    @Autowired
    private CandidateRepository candidateRepository;

    @Autowired
    private CandidacyRepository candidacyRepository;

    @Autowired
    private LeaderMandateRepository mandateRepository;

    @Autowired
    private ReputationEntryRepository reputationRepository;

    @Autowired
    private RecognitionAccountRepository accountRepository;

    @Autowired
    private RecognitionGiftRepository giftRepository;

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
    private final List<User> members = new ArrayList<>();
    private UUID proposalId;

    @BeforeEach
    void setUp() {
        MOVABLE.set(START);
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
    @DisplayName("Свой запас приходит с сервера: остаток, норма и потолок (BR-RECOG-2)")
    void supplyIsReturnedByServer() throws Exception {
        JsonNode supply = json(mockMvc.perform(get("/api/recognition")
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(supply.path("balance").asLong()).isEqualTo(1000);
        assertThat(supply.path("dailyNorm").asLong()).isEqualTo(100);
        assertThat(supply.path("cap").asLong()).isEqualTo(1000);
    }

    @Test
    @DisplayName("Жест возвращает 201 и уменьшенный остаток (BR-RECOG-3)")
    void giftReducesGiversSupply() throws Exception {
        User leader = electLeader();
        User giver = members.get(0);

        JsonNode supply = json(mockMvc.perform(post("/api/recognition")
                        .header("Authorization", bearer(giver))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subjectKind": "TASK", "subjectId": "%s", "points": 30}
                                """.formatted(taskId())))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());

        assertThat(supply.path("balance").asLong()).isEqualTo(970);
        assertThat(reputationRepository.sumForMember(leader.getId())).isEqualTo(30);
    }

    @Test
    @DisplayName("Признание без остатка — 409 с причиной (BR-RECOG-3)")
    void insufficientSupplyIsConflict() throws Exception {
        electLeader();

        mockMvc.perform(post("/api/recognition")
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subjectKind": "TASK", "subjectId": "%s", "points": 1001}
                                """.formatted(taskId())))
                .andExpect(status().isConflict());
        assertThat(giftRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Ноль единиц — 400, а не жест без признания (BR-RECOG-3)")
    void nonPositivePointsIsBadRequest() throws Exception {
        electLeader();

        mockMvc.perform(post("/api/recognition")
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subjectKind": "TASK", "subjectId": "%s", "points": 0}
                                """.formatted(taskId())))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Работа без исполнителя — 409, а не 500 (BR-RECOG-3)")
    void workWithoutExecutorIsConflict() throws Exception {
        UUID accepted = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Вторая тема", "Описание", 5000L)).id();
        proposalService.vote(members.get(0).getId(), accepted, true);
        proposalService.vote(members.get(1).getId(), accepted, true);
        UUID taskWithoutLeader = taskRepository.findByProposalId(accepted)
                .orElseThrow().getId();

        mockMvc.perform(post("/api/recognition")
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subjectKind": "TASK", "subjectId": "%s", "points": 5}
                                """.formatted(taskWithoutLeader)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Жест за подзадачу несёт вид предмета (BR-RECOG-3)")
    void giftForSubtaskIsAccepted() throws Exception {
        User leader = electLeader();
        UUID subtaskId = subtaskService.create(leader.getId(), taskId(),
                new CreateSubtaskRequest(null, "Купить петли", "Двадцать штук",
                        members.get(1).getId().toString()))
                .id();

        mockMvc.perform(post("/api/recognition")
                        .header("Authorization", bearer(members.get(0)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subjectKind": "SUBTASK", "subjectId": "%s", "points": 5}
                                """.formatted(subtaskId)))
                .andExpect(status().isCreated());

        assertThat(reputationRepository.sumForMember(members.get(1).getId())).isEqualTo(5);
    }

    @Test
    @DisplayName("Непринятому признание и запас недоступны (BR-RECOG-1)")
    void nonMemberIsForbidden() throws Exception {
        electLeader();
        User applicant = userRepository.save(User.register("petr", "hash", "Пётр"));

        mockMvc.perform(get("/api/recognition")
                        .header("Authorization", bearer(applicant)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/recognition")
                        .header("Authorization", bearer(applicant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subjectKind": "TASK", "subjectId": "%s", "points": 5}
                                """.formatted(taskId())))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Без токена признание недоступно (BR-PRIV-1)")
    void requiresToken() throws Exception {
        mockMvc.perform(get("/api/recognition"))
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
        reputationRepository.deleteAll();
        giftRepository.deleteAll();
        accountRepository.deleteAll();
        expenseRepository.deleteAll();
        attachmentRepository.deleteAll();
        reportCommentRepository.deleteAll();
        reportRepository.deleteAll();
        subtaskRepository.deleteAllInBatch();
        closureVoteRepository.deleteAll();
        mandateRepository.deleteAll();
        candidateRepository.deleteAll();
        candidacyRepository.deleteAll();
        eventRepository.deleteAll();
        taskRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }

    /** Часы, которые можно сдвинуть из теста. */
    static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant start) {
            this.now = start;
        }

        void set(Instant instant) {
            this.now = instant;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
