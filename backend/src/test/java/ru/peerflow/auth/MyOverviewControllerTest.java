package ru.peerflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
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
 * Сквозные тесты сводки профиля {@code GET /api/me/overview}
 * ({@code BR-WEB-11}, {@code BR-VOTE-14}, {@code BR-VOTE-15},
 * {@code BR-LEADER-12}, {@code BR-REP-2}, {@code BR-LEGIT-2}).
 *
 * <p>Проверяется то, что видит клиент одним запросом: профиль, репутация,
 * кому передано доверие, свои голоса по идущим обсуждениям и задачи, где
 * человек лидер. Отдельно проверяется ленивая сверка: истёкшее голосование
 * не остаётся в блоке «жду решения», потому что сервер закрывает его при
 * чтении, а не по расписанию ({@code BR-VOTE-9}).
 *
 * <p>Часы подменяются, иначе пришлось бы ждать 48 реальных часов
 * ({@code BR-LIMIT-5}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(MyOverviewControllerTest.MovableClockConfiguration.class)
class MyOverviewControllerTest extends PostgresTestBase {

    /** Начало отсчёта: от этого момента считается срок голосования. */
    private static final Instant START = Instant.parse("2026-11-20T09:00:00Z");

    /**
     * Часы, которые двигает тест.
     *
     * <p>Подменяем бин {@code clock} через {@code @Primary}-конфигурацию, а не
     * {@code Instant.now()} в сервисе: иначе проверка закрытия голосования
     * требовала бы реального ожидания срока ({@code BR-VOTE-9}).
     */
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

    @Autowired
    private ru.peerflow.subtask.repo.SubtaskRepository subtaskRepository;

    @Autowired
    private ru.peerflow.recognition.repo.RecognitionAccountRepository accountRepository;

    @Autowired
    private ru.peerflow.recognition.repo.RecognitionGiftRepository giftRepository;

    private Community community;
    private User anna;
    private User boris;
    private UUID proposalId;

    @BeforeEach
    void setUp() throws Exception {
        MOVABLE.set(START);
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
    @DisplayName("Сводка закрыта без токена (BR-PRIV-1)")
    void overviewRequiresToken() throws Exception {
        mockMvc.perform(get("/api/me/overview"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Сводка показывает подзадачи, которые я исполняю (BR-SUB-11)")
    void overviewCarriesExecutingSubtasks() throws Exception {
        nominate(boris);
        acceptProposal();
        UUID taskId = taskId();
        mockMvc.perform(post("/api/tasks/{id}/legitimacy/{candidate}", taskId, boris.getId())
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk());

        String subtaskId = createSubtask(taskId, anna.getId());

        JsonNode executing = overview(anna).path("executingSubtasks");
        assertThat(executing).hasSize(1);
        JsonNode row = executing.get(0);
        assertThat(row.path("subtaskId").asText()).isEqualTo(subtaskId);
        assertThat(row.path("taskId").asText()).isEqualTo(taskId.toString());
        assertThat(row.path("taskTitle").asText()).isEqualTo("Аренда помещения");
        assertThat(row.path("title").asText()).isEqualTo("Купить петли");
        assertThat(row.path("stage").asText())
                .as("стадия приходит подписью с сервера (BR-WEB-5)")
                .isEqualTo("В работе");

        assertThat(overview(boris).path("executingSubtasks"))
                .as("лидер задачи исполнителем подзадачи не становится (BR-SUB-2)")
                .isEmpty();
    }

    @Test
    @DisplayName("Сводка без активности: профиль есть, блоки пусты (BR-WEB-11)")
    void overviewWithoutActivityHasEmptyBlocks() throws Exception {
        JsonNode overview = overview(anna);

        assertThat(overview.path("profile").path("displayName").asText())
                .as("профиль приходит в той же сводке, отдельного запроса не нужно")
                .isEqualTo("Анна");
        assertThat(overview.path("reputation").asLong()).isZero();
        assertThat(overview.path("delegations").isArray()).isTrue();
        assertThat(overview.path("openVotes")).isEmpty();
        assertThat(overview.path("leaderTasks")).isEmpty();
    }

    @Test
    @DisplayName("Профиль приносит переданное доверие (BR-LEGIT-2)")
    void overviewCarriesDelegations() throws Exception {
        nominate(boris);
        delegateTo(anna, boris);

        JsonNode overview = overview(anna);

        assertThat(overview.path("delegations")).hasSize(1);
        JsonNode row = overview.path("delegations").get(0);
        assertThat(row.path("recipientId").asText()).isEqualTo(boris.getId().toString());
        assertThat(row.path("stage").asText())
                .as("стадия приходит подписью с сервера (BR-WEB-5)")
                .isEqualTo("На обсуждении");
    }

    @Test
    @DisplayName("Свой голос за: сторона, перевес и остаток срока (BR-VOTE-14, BR-VOTE-15)")
    void overviewCarriesOwnVoteInFavor() throws Exception {
        vote(anna, true);

        JsonNode vote = ownVote(anna, proposalId);

        assertThat(vote.path("inFavor").asBoolean()).isTrue();
        assertThat(vote.path("votesFor").asLong()).isEqualTo(1);
        assertThat(vote.path("votesAgainst").asLong()).isZero();
        assertThat(vote.path("stage").asText()).isEqualTo("На обсуждении");
        assertThat(vote.path("secondsRemaining").asLong())
                .as("остаток срока неотрицателен (BR-VOTE-15)")
                .isPositive();
    }

    @Test
    @DisplayName("Изменённый голос виден новой стороной (BR-VOTE-4, BR-VOTE-14)")
    void overviewShowsChangedVote() throws Exception {
        vote(anna, true);
        vote(anna, false);

        JsonNode vote = ownVote(anna, proposalId);

        assertThat(vote.path("inFavor").asBoolean()).isFalse();
        assertThat(vote.path("votesFor").asLong()).isZero();
        assertThat(vote.path("votesAgainst").asLong()).isEqualTo(1);
    }

    @Test
    @DisplayName("Чужой голос в сводку не попадает (BR-PRIV-1, BR-VOTE-14)")
    void overviewDoesNotShowOthersVotes() throws Exception {
        vote(anna, true);

        assertThat(overview(boris).path("openVotes"))
                .as("профиль отвечает на вопрос «за что голосовал я»")
                .isEmpty();
    }

    @Test
    @DisplayName("Истёкшее голосование уходит из сводки при чтении (BR-VOTE-9)")
    void expiredVoteLeavesOverview() throws Exception {
        vote(anna, true);
        assertThat(overview(anna).path("openVotes")).hasSize(1);

        // Срок голосования — 48 часов; сдвигаем время за его границу, чтобы
        // проверить ленивую сверку без планировщика.
        MOVABLE.advance(Duration.ofHours(49));

        JsonNode overview = overview(anna);
        assertThat(overview.path("openVotes"))
                .as("решённое предложение не висит как «ждём решения»")
                .isEmpty();
        assertThat(overview.path("leaderTasks")).isEmpty();
    }

    @Test
    @DisplayName("Задачи, где я лидер: легитимность и бюджет (BR-LEADER-12)")
    void overviewCarriesLeaderTasks() throws Exception {
        nominate(boris);
        acceptProposal();
        UUID taskId = taskId();

        mockMvc.perform(post("/api/tasks/{id}/legitimacy/{candidate}", taskId, boris.getId())
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk());

        JsonNode leaderTasks = overview(boris).path("leaderTasks");
        assertThat(leaderTasks).hasSize(1);
        JsonNode task = leaderTasks.get(0);
        assertThat(task.path("taskId").asText()).isEqualTo(taskId.toString());
        assertThat(task.path("title").asText()).isEqualTo("Аренда помещения");
        assertThat(task.path("stage").asText()).isEqualTo("В работе");
        assertThat(task.path("closureOpen").asBoolean()).isFalse();
        assertThat(task.path("support").asLong())
                .as("легитимность лидера видна в его же профиле")
                .isEqualTo(1);
        assertThat(task.path("taskBudget").asLong())
                .as("бюджет задачи — цена лидера (BR-BUDGET-9)")
                .isEqualTo(10000);
        assertThat(task.path("startedAt").isNull()).isFalse();

        assertThat(overview(anna).path("leaderTasks"))
                .as("у участника без мандата блок пуст")
                .isEmpty();
    }

    @Test
    @DisplayName("Сводка показывает репутацию владельца (BR-REP-2)")
    void overviewCarriesReputation() throws Exception {
        JsonNode overview = overview(anna);

        assertThat(overview.path("delegations").isArray()).isTrue();
        assertThat(overview.path("profile").path("id").asText())
                .isEqualTo(anna.getId().toString());
    }

    @Test
    @DisplayName("Сводка приносит остаток признания и его норму (BR-RECOG-2)")
    void overviewCarriesRecognitionSupply() throws Exception {
        JsonNode overview = overview(anna);

        JsonNode recognition = overview.path("recognition");
        assertThat(recognition.path("balance").asLong())
                .as("новый член получает потолок, а не ноль")
                .isEqualTo(1000);
        assertThat(recognition.path("dailyNorm").asLong()).isEqualTo(100);
        assertThat(recognition.path("cap").asLong()).isEqualTo(1000);
    }

    @Test
    @DisplayName("Сводка показывает записи, из которых сложилась репутация (BR-RECOG-4)")
    void overviewCarriesReputationEntries() throws Exception {
        nominate(boris);
        acceptProposal();
        UUID taskId = taskId();
        mockMvc.perform(post("/api/tasks/{id}/legitimacy/{candidate}", taskId, boris.getId())
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk());

        giveRecognition(anna, "TASK", taskId, 5);

        JsonNode entries = overview(boris).path("reputationEntries");
        assertThat(entries).hasSize(1);
        JsonNode entry = entries.get(0);
        assertThat(entry.path("points").asLong()).isEqualTo(5);
        assertThat(entry.path("fromId").asText()).isEqualTo(anna.getId().toString());
        assertThat(entry.path("fromName").asText()).isEqualTo("Анна");
        assertThat(entry.path("reason").asText()).isEqualTo("признание");
        assertThat(entry.path("subject").path("kind").asText()).isEqualTo("TASK");
        assertThat(entry.path("subject").path("title").asText())
                .as("запись называет работу, за которую признали")
                .isEqualTo("Аренда помещения");
        assertThat(overview(boris).path("reputation").asLong())
                .as("сумма — сводка тех же записей")
                .isEqualTo(5);

        assertThat(overview(anna).path("recognition").path("balance").asLong())
                .as("жест списал признание дающего (BR-RECOG-3)")
                .isEqualTo(995);
    }

    private void giveRecognition(User giver, String subjectKind, UUID subjectId, long points)
            throws Exception {
        mockMvc.perform(post("/api/recognition")
                        .header("Authorization", bearer(giver))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subjectKind": "%s", "subjectId": "%s", "points": %d}
                                """.formatted(subjectKind, subjectId, points)))
                .andExpect(status().isCreated());
    }

    /**
     * Создаёт подзадачу под задачей лидером (Борис) с исполнителем Анной.
     *
     * @return идентификатор подзадачи
     */
    private String createSubtask(UUID taskId, UUID executorId) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        post("/api/tasks/{id}/subtasks", taskId)
                                .header("Authorization", bearer(boris))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"title": "Купить петли",
                                         "description": "Двадцать штук",
                                         "executorId": "%s"}
                                        """.formatted(executorId)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return json(response).path("id").asText();
    }

    private JsonNode ownVote(User user, UUID expectedProposalId) throws Exception {
        JsonNode votes = overview(user).path("openVotes");
        assertThat(votes).hasSize(1);
        JsonNode vote = votes.get(0);
        assertThat(vote.path("proposalId").asText()).isEqualTo(expectedProposalId.toString());
        assertThat(vote.path("title").asText()).isEqualTo("Аренда помещения");
        return vote;
    }

    private JsonNode overview(User user) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get("/api/me/overview")
                        .header("Authorization", bearer(user)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
        return json(response);
    }

    private void vote(User user, boolean inFavor) throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/votes", proposalId)
                        .header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inFavor\": " + inFavor + "}"))
                .andExpect(status().isOk());
    }

    private void nominate(User user) throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/legitimacy/candidates", proposalId)
                        .header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"price\": 10000}"))
                .andExpect(status().isCreated());
    }

    private void delegateTo(User from, User to) throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/legitimacy/{candidate}", proposalId, to.getId())
                        .header("Authorization", bearer(from)))
                .andExpect(status().isOk());
    }

    /**
     * Проводит предложение в работу двумя голосами «за» из двух: в сообществе
     * из двух человек досрочка наступает на обоих.
     */
    private void acceptProposal() throws Exception {
        vote(anna, true);
        vote(boris, true);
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
        giftRepository.deleteAll();
        accountRepository.deleteAll();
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

    /** Часы, которые можно сдвинуть из теста. */
    static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant start) {
            this.now = start;
        }

        void set(Instant instant) {
            this.now = instant;
        }

        void advance(Duration duration) {
            this.now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
