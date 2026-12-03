package ru.peerflow.standing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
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
import ru.peerflow.recognition.repo.RecognitionAccountRepository;
import ru.peerflow.recognition.repo.RecognitionGiftRepository;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.standing.repo.StandingComplaintRepository;
import ru.peerflow.standing.repo.StandingComplaintVoteRepository;
import ru.peerflow.standing.repo.StandingPeriodRepository;
import ru.peerflow.standing.repo.StandingSubscriptionRepository;
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;

/**
 * Постоянная работа через HTTP: подписка, подтверждение, претензия и голос по
 * ней ({@code BR-WORK-3} – {@code BR-WORK-6}, {@code BR-VOTE-17}).
 *
 * <p>Проверяется то, что видит клиент: адреса и коды ответов. Правила деления
 * ставки и оплаты проверены в {@code StandingWorkTest} и
 * {@code StandingSplitTest}; здесь — контракт: повторная подписка безопасна,
 * чужое действие отклоняется с ошибкой, а ответ всегда приходит карточкой с
 * пересчитанным состоянием.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StandingWorkControllerTest extends PostgresTestBase {

    private static final int MEMBERS = 4;

    private static final long RATE = 100L;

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
    private StandingSubscriptionRepository subscriptionRepository;

    @Autowired
    private StandingPeriodRepository periodRepository;

    @Autowired
    private StandingComplaintRepository complaintRepository;

    @Autowired
    private StandingComplaintVoteRepository complaintVoteRepository;

    @Autowired
    private RecognitionGiftRepository giftRepository;

    @Autowired
    private RecognitionAccountRepository accountRepository;

    @Autowired
    private ReputationEntryRepository reputationRepository;

    @Autowired
    private SubtaskRepository subtaskRepository;

    @Autowired
    private ClosureVoteRepository closureVoteRepository;

    @Autowired
    private LeaderMandateRepository mandateRepository;

    @Autowired
    private CandidateRepository candidateRepository;

    @Autowired
    private CandidacyRepository candidacyRepository;

    @Autowired
    private LegitimacyEventRepository eventRepository;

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
    private UUID taskId;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        members.clear();
        community = communityRepository.save(Community.create("Маяк"));
        for (int i = 0; i < MEMBERS; i++) {
            members.add(member("member" + i, "Член " + i));
        }
        proposalId = proposalService.create(members.get(3).getId(),
                new CreateProposalRequest("Бухгалтерия", "Ведение книг",
                        RATE, "Считать взносы", null)).id();
        // Держатель — четвёртый член: он выдвигается и получает доверие до
        // решения, иначе задачу пришлось бы отдавать другому.
        legitimacyService.nominate(members.get(3).getId(), proposalId, null);
        legitimacyService.delegate(members.get(0).getId(), proposalId, members.get(3).getId());
        legitimacyService.delegate(members.get(1).getId(), proposalId, members.get(3).getId());
        proposalService.vote(members.get(0).getId(), proposalId, true);
        proposalService.vote(members.get(1).getId(), proposalId, true);
        taskId = taskRepository.findByProposalId(proposalId).orElseThrow().getId();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    // ------------------------------------------------------------------
    // Подписка
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST подписки возвращает карточку с долей и покрытием (BR-WORK-3)")
    void subscribeReturnsCardWithShare() throws Exception {
        JsonNode card = perform(post("/api/tasks/{id}/subscription", taskId), members.get(0));

        JsonNode standing = card.path("standing");
        assertThat(standing.path("subscribed").asBoolean()).isTrue();
        assertThat(standing.path("subscribers").asLong()).isEqualTo(1L);
        assertThat(standing.path("myShare").asLong())
                .as("единственный подписчик платит всю ставку")
                .isEqualTo(RATE);
        assertThat(standing.path("covered").asLong()).isEqualTo(RATE);
        assertThat(standing.path("shortfall").asLong()).isZero();
    }

    @Test
    @DisplayName("Повторный POST подписки не создаёт вторую долю (BR-WORK-3)")
    void repeatedSubscribeIsIdempotent() throws Exception {
        perform(post("/api/tasks/{id}/subscription", taskId), members.get(0));
        JsonNode second = perform(post("/api/tasks/{id}/subscription", taskId), members.get(0));

        assertThat(second.path("standing").path("subscribers").asLong()).isEqualTo(1L);
        assertThat(subscriptionRepository.findAllForTask(
                taskRepository.findByIdWithProposal(taskId).orElseThrow()))
                .hasSize(1);
    }

    @Test
    @DisplayName("DELETE подписки снимает долю и увеличивает недобор (BR-WORK-3, BR-WORK-4)")
    void unsubscribeRestoresShortfall() throws Exception {
        perform(post("/api/tasks/{id}/subscription", taskId), members.get(0));

        JsonNode card = perform(delete("/api/tasks/{id}/subscription", taskId), members.get(0));

        JsonNode standing = card.path("standing");
        assertThat(standing.path("subscribed").asBoolean()).isFalse();
        assertThat(standing.path("subscribers").asLong()).isZero();
        assertThat(standing.path("shortfall").asLong()).isEqualTo(RATE);
    }

    @Test
    @DisplayName("Держатель подписаться не может: 409 (BR-WORK-3)")
    void holderCannotSubscribe() throws Exception {
        mockMvc.perform(post("/api/tasks/{id}/subscription", taskId)
                        .header("Authorization", bearer(members.get(3))))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Подписка дороже нормы признания отклоняется: 409 (BR-WORK-3)")
    void subscriptionAboveNormIsRejected() throws Exception {
        UUID expensive = proposalService.create(members.get(3).getId(),
                new CreateProposalRequest("Дорогая работа", "Описание",
                        10_000L, "Обязанности", null)).id();
        proposalService.vote(members.get(0).getId(), expensive, true);
        proposalService.vote(members.get(1).getId(), expensive, true);
        UUID expensiveTask = taskRepository.findByProposalId(expensive).orElseThrow().getId();

        mockMvc.perform(post("/api/tasks/{id}/subscription", expensiveTask)
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------
    // Подтверждение
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Держатель подтверждает период и видит время (BR-WORK-5)")
    void holderConfirmsPeriod() throws Exception {
        JsonNode card = perform(post("/api/tasks/{id}/confirm", taskId), members.get(3));

        JsonNode standing = card.path("standing");
        assertThat(standing.path("holder").asBoolean()).isTrue();
        assertThat(standing.path("periodConfirmedAt").isNull()).isFalse();
        assertThat(standing.path("canConfirm").asBoolean())
                .as("период уже подтверждён — второй раз не предлагаем")
                .isFalse();
    }

    @Test
    @DisplayName("Подтвердить может только держатель: 409 (BR-WORK-5)")
    void onlyHolderConfirms() throws Exception {
        mockMvc.perform(post("/api/tasks/{id}/confirm", taskId)
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------
    // Претензия и голос
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Претензия открывает разбор и приостанавливает оплату (BR-WORK-6)")
    void complaintOpensReview() throws Exception {
        JsonNode card = perform(post("/api/tasks/{id}/complaints", taskId), members.get(1));

        JsonNode standing = card.path("standing");
        assertThat(standing.path("complaintOpen").asBoolean()).isTrue();
        assertThat(standing.path("complaintStatus").asText()).isNotBlank();
        assertThat(standing.path("canComplain").asBoolean())
                .as("второй разбор одновременно не открывается")
                .isFalse();
    }

    @Test
    @DisplayName("Голос по претензии виден в карточке (BR-VOTE-17)")
    void complaintVoteIsReflected() throws Exception {
        perform(post("/api/tasks/{id}/complaints", taskId), members.get(1));

        JsonNode card = perform(post("/api/tasks/{id}/complaints/votes", taskId),
                members.get(1), "{\"terminate\":true}");

        assertThat(card.path("standing").path("myComplaintVote").asBoolean(false))
                .as("голос «прекратить» виден тому, кто голосовал")
                .isTrue();
    }

    @Test
    @DisplayName("Голос без открытой претензии отклоняется (BR-VOTE-17)")
    void voteWithoutComplaintIsRejected() throws Exception {
        mockMvc.perform(post("/api/tasks/{id}/complaints/votes", taskId)
                        .header("Authorization", bearer(members.get(1)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"terminate\":false}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Два голоса «прекратить» закрывают работу с причиной (BR-VOTE-17, BR-TASK-7)")
    void terminatingVotesCloseWork() throws Exception {
        perform(post("/api/tasks/{id}/complaints", taskId), members.get(1));
        perform(post("/api/tasks/{id}/complaints/votes", taskId),
                members.get(1), "{\"terminate\":true}");
        JsonNode card = perform(post("/api/tasks/{id}/complaints/votes", taskId),
                members.get(2), "{\"terminate\":true}");

        assertThat(card.path("stage").asText())
                .as("досрочка: перевес 2:0 закрывает работу")
                .isEqualTo("CLOSED");
        assertThat(card.path("endReason").asText()).isEqualTo("TERMINATED");
    }

    @Test
    @DisplayName("Подписка на разовую задачу отклоняется (BR-WORK-3)")
    void subscriptionOnOneOffIsRejected() throws Exception {
        UUID oneOff = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Листовки", "Печать", 5000L)).id();
        proposalService.vote(members.get(0).getId(), oneOff, true);
        proposalService.vote(members.get(1).getId(), oneOff, true);
        UUID oneOffTask = taskRepository.findByProposalId(oneOff).orElseThrow().getId();

        mockMvc.perform(post("/api/tasks/{id}/subscription", oneOffTask)
                        .header("Authorization", bearer(members.get(0))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Карточка постоянной работы показывает месячный бюджет и остаток (BR-BUDGET-13)")
    void cardShowsMonthlyBudgetAndRemainder() throws Exception {
        UUID moneyTask = acceptStanding(50_000L);

        JsonNode card = perform(get("/api/tasks/{id}", moneyTask), members.get(0));

        JsonNode standing = card.path("standing");
        assertThat(standing.path("monthlyBudget").asLong())
                .as("денежный бюджет пришёл вместе с карточкой")
                .isEqualTo(50_000L);
        assertThat(standing.path("monthRemaining").asLong())
                .as("трат ещё не было — доступна вся сумма месяца")
                .isEqualTo(50_000L);
        assertThat(card.path("ceiling").isNull())
                .as("потолка у постоянной работы нет")
                .isTrue();
    }

    @Test
    @DisplayName("Постоянная работа без денег не показывает бюджет и остаток (BR-BUDGET-12)")
    void cardOfWorkWithoutMoneyHasNoBudgetFields() throws Exception {
        JsonNode card = perform(get("/api/tasks/{id}", taskId), members.get(0));

        JsonNode standing = card.path("standing");
        assertThat(standing.path("monthlyBudget").isNull()).isTrue();
        assertThat(standing.path("monthRemaining").isNull()).isTrue();
        assertThat(standing.path("rate").asLong()).as("ставка остаётся").isEqualTo(RATE);
    }

    @Test
    @DisplayName("Без токена действия недоступны (BR-PRIV-1)")
    void actionsRequireToken() throws Exception {
        mockMvc.perform(post("/api/tasks/{id}/subscription", taskId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/tasks/{id}", taskId))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Проводит постоянную работу с денежным бюджетом: автор — четвёртый член,
     * держатель — он же, два голоса «за» дают досрочное решение.
     */
    private UUID acceptStanding(long monthlyBudget) {
        UUID moneyProposal = proposalService.create(members.get(3).getId(),
                new CreateProposalRequest("Кладовщик", "Выдача инвентаря",
                        monthlyBudget, RATE, "Выдавать инвентарь", null)).id();
        legitimacyService.nominate(members.get(3).getId(), moneyProposal, null);
        legitimacyService.delegate(members.get(0).getId(), moneyProposal, members.get(3).getId());
        legitimacyService.delegate(members.get(1).getId(), moneyProposal, members.get(3).getId());
        proposalService.vote(members.get(0).getId(), moneyProposal, true);
        proposalService.vote(members.get(1).getId(), moneyProposal, true);
        return taskRepository.findByProposalId(moneyProposal).orElseThrow().getId();
    }

    private JsonNode perform(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,
            User viewer) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        builder.header("Authorization", bearer(viewer)))
                .andExpect(status().is2xxSuccessful())
                .andReturn()
                .getResponse();
        return objectMapper.readTree(response.getContentAsByteArray());
    }

    private JsonNode perform(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,
            User viewer, String body) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(
                        builder.header("Authorization", bearer(viewer))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().is2xxSuccessful())
                .andReturn()
                .getResponse();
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
        complaintVoteRepository.deleteAll();
        complaintRepository.deleteAll();
        giftRepository.deleteAll();
        accountRepository.deleteAll();
        reputationRepository.deleteAll();
        periodRepository.deleteAll();
        subscriptionRepository.deleteAll();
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
}
