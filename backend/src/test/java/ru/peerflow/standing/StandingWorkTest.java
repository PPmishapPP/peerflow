package ru.peerflow.standing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.config.PeerflowThresholds;
import ru.peerflow.legitimacy.repo.CandidacyRepository;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.proposal.domain.WorkKind;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.proposal.web.dto.ProposalResponse;
import ru.peerflow.recognition.domain.RecognitionAccount;
import ru.peerflow.recognition.domain.RecognitionSupply;
import ru.peerflow.recognition.repo.RecognitionAccountRepository;
import ru.peerflow.recognition.repo.RecognitionGiftRepository;
import ru.peerflow.recognition.service.RecognitionService;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.report.service.ReportService;
import ru.peerflow.report.web.dto.ReportResponse;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.standing.domain.StandingSplit;
import ru.peerflow.standing.repo.StandingComplaintRepository;
import ru.peerflow.standing.repo.StandingComplaintVoteRepository;
import ru.peerflow.standing.repo.StandingPeriodRepository;
import ru.peerflow.standing.repo.StandingSubscriptionRepository;
import ru.peerflow.standing.service.StandingCostExceededException;
import ru.peerflow.standing.service.StandingSubscriptionService;
import ru.peerflow.standing.service.StandingWorkService;
import ru.peerflow.subtask.service.SubtaskService;
import ru.peerflow.subtask.web.dto.CreateSubtaskRequest;
import ru.peerflow.subtask.web.dto.SubtaskResponse;
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskEndReason;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.ClosureService;
import ru.peerflow.task.service.TaskService;
import ru.peerflow.task.web.dto.TaskResponse;

/**
 * Постоянная работа целиком ({@code BR-WORK-1} – {@code BR-WORK-8},
 * {@code BR-TASK-6}, {@code BR-TASK-7}, {@code BR-BUDGET-11},
 * {@code BR-VOTE-17}).
 *
 * <p>Проверяется то, чего не видно в чистом домене: как вид работы попадает в
 * задачу, как делится ставка между подписками, как при чтении начисляется
 * оплата и как претензия останавливает её. Часы подменены, потому что сутки —
 * часть правила, а не случайность теста.
 */
@SpringBootTest
@Import(StandingWorkTest.MovableClockConfiguration.class)
class StandingWorkTest extends PostgresTestBase {

    private static final int MEMBERS = 4;

    /** Ставка в сутки: 100 — как в примерах спеки. */
    private static final long RATE = 100L;

    /** Месячный денежный бюджет — 50 000, как в примерах спеки. */
    private static final long MONTHLY_BUDGET = 50_000L;

    private static final Instant START = Instant.parse("2026-11-20T09:00:00Z");

    private static final Instant TERM_END = Instant.parse("2026-12-20T09:00:00Z");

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
    private ProposalService proposalService;

    @Autowired
    private LegitimacyService legitimacyService;

    @Autowired
    private TaskService taskService;

    @Autowired
    private ClosureService closureService;

    @Autowired
    private ReportService reportService;

    @Autowired
    private RecognitionService recognitionService;

    @Autowired
    private StandingSubscriptionService subscriptionService;

    @Autowired
    private StandingWorkService standingWorkService;

    @Autowired
    private SubtaskService subtaskService;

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
    private ProposalRepository proposalRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private SubtaskRepository subtaskRepository;

    @Autowired
    private ClosureVoteRepository closureVoteRepository;

    @Autowired
    private CandidateRepository candidateRepository;

    @Autowired
    private CandidacyRepository candidacyRepository;

    @Autowired
    private LeaderMandateRepository mandateRepository;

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

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private PeerflowThresholds thresholds;

    private Community community;
    private final List<User> members = new ArrayList<>();
    private UUID proposalId;
    private UUID taskId;

    @BeforeEach
    void setUp() {
        MOVABLE.set(START);
        cleanDatabase();
        members.clear();
        community = communityRepository.save(Community.create("Маяк"));
        for (int i = 0; i < MEMBERS; i++) {
            members.add(member("member" + i, "Член " + i));
        }
        proposalId = proposalService.create(members.get(3).getId(),
                new CreateProposalRequest("Бухгалтерия", "Ведение книг",
                        RATE, "Считать взносы", TERM_END)).id();
        taskId = acceptAndElect(members.get(3));
    }

    // ------------------------------------------------------------------
    // 2.1 – 2.3: создание, решение, ответы
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Постоянная работа создаётся со ставкой и без потолка (BR-WORK-1, BR-WORK-2, BR-BUDGET-11)")
    void standingProposalHasRateAndNoBudget() {
        ProposalResponse proposal = proposalService.get(members.get(0).getId(), proposalId);

        assertThat(proposal.kind()).isEqualTo(WorkKind.STANDING);
        assertThat(proposal.rate()).isEqualTo(RATE);
        assertThat(proposal.duties()).isEqualTo("Считать взносы");
        assertThat(proposal.termEnd()).isEqualTo(TERM_END);
        assertThat(proposal.budget())
                .as("ставка — не потолок: у постоянной работы потолка нет")
                .isNull();
        assertThat(proposal.monthlyBudget())
                .as("денежный бюджет необязателен (BR-BUDGET-13)")
                .isNull();
    }

    @Test
    @DisplayName("Постоянная работа с месячным бюджетом (BR-BUDGET-13)")
    void standingProposalWithMonthlyBudget() {
        UUID moneyProposal = proposalService.create(members.get(3).getId(),
                new CreateProposalRequest("Кладовщик", "Выдача инвентаря",
                        MONTHLY_BUDGET, RATE, "Выдавать инвентарь", null)).id();

        ProposalResponse proposal = proposalService.get(members.get(0).getId(), moneyProposal);

        assertThat(proposal.budget()).isNull();
        assertThat(proposal.monthlyBudget()).isEqualTo(MONTHLY_BUDGET);
        assertThat(proposal.rate()).isEqualTo(RATE);
    }

    @Test
    @DisplayName("Постоянная работа без обязанностей или ставки не создаётся (BR-WORK-1, BR-WORK-2)")
    void standingProposalWithoutDutiesOrRateIsRejected() {
        assertThatThrownBy(() -> proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Тема", "Описание", 50L, "  ", TERM_END)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("обязанностей");

        assertThatThrownBy(() -> proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Тема", "Описание", null, "Обязанности", TERM_END)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ставки");
    }

    @Test
    @DisplayName("Задача постоянной работы: тип, ставка, срок, причина окончания (BR-TASK-6, BR-TASK-7, BR-TASK-3)")
    void standingTaskCardShowsTypeRateAndTerm() {
        TaskResponse card = taskService.get(members.get(0).getId(), taskId);

        assertThat(card.kind()).isEqualTo(WorkKind.STANDING);
        assertThat(card.ceiling())
                .as("потолка у постоянной работы нет")
                .isNull();
        assertThat(card.taskBudget())
                .as("цена кандидата у постоянной работы не назначается")
                .isNull();
        assertThat(card.closureOpen())
                .as("состояния закрытия у постоянной работы нет")
                .isFalse();
        assertThat(card.endReason()).isNull();
        assertThat(card.standing()).isNotNull();
        assertThat(card.standing().rate()).isEqualTo(RATE);
        assertThat(card.standing().termEnd()).isEqualTo(TERM_END);
        assertThat(card.standing().shortfall())
                .as("подписчиков нет — недобор равен ставке")
                .isEqualTo(RATE);
        assertThat(card.standing().holder())
                .as("смотрит не держатель — кнопка подтверждения не его")
                .isFalse();
        assertThat(taskService.get(members.get(3).getId(), taskId).standing().holder())
                .as("держатель — четвёртый член")
                .isTrue();
    }

    @Test
    @DisplayName("У разовой задачи блока постоянной работы нет (BR-TASK-3)")
    void oneOffTaskHasNoStandingBlock() {
        UUID oneOff = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Листовки", "Печать", 5000L)).id();
        proposalService.vote(members.get(0).getId(), oneOff, true);
        proposalService.vote(members.get(1).getId(), oneOff, true);
        UUID oneOffTaskId = taskRepository.findByProposalId(oneOff).orElseThrow().getId();

        TaskResponse card = taskService.get(members.get(0).getId(), oneOffTaskId);

        assertThat(card.kind()).isEqualTo(WorkKind.ONE_OFF);
        assertThat(card.standing()).isNull();
        assertThat(card.ceiling()).isEqualTo(5000L);
    }

    // ------------------------------------------------------------------
    // 3.1 – 3.2: подписка и доли
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Подписка делит ставку на подписчиков (BR-WORK-3)")
    void subscriptionSplitsRate() {
        subscriptionService.subscribe(members.get(0).getId(), taskId);
        subscriptionService.subscribe(members.get(1).getId(), taskId);

        StandingSplit split = subscriptionService.splitOf(task());
        assertThat(split.shares()).hasSize(2);
        assertThat(split.covered()).isEqualTo(RATE);
        assertThat(split.shortfall()).isZero();
        assertThat(split.shares()).allSatisfy(share ->
                assertThat(share.planned()).isEqualTo(50L));
    }

    @Test
    @DisplayName("Ставка 100 на 3 подписчиков: доли 34, 33, 33 и сумма ровно 100 (BR-WORK-3)")
    void remainderIsSplitWithoutShortfall() {
        StandingSplit split = StandingSplit.of(RATE,
                List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        assertThat(split.shares()).extracting(share -> share.planned())
                .containsExactly(34L, 33L, 33L);
        assertThat(split.covered()).isEqualTo(RATE);
        assertThat(split.shortfall()).isZero();
    }

    @Test
    @DisplayName("Без подписчиков недобор равен ставке (BR-WORK-4)")
    void noSubscribersMeansFullShortfall() {
        StandingSplit split = subscriptionService.splitOf(task());

        assertThat(split.shares()).isEmpty();
        assertThat(split.shortfall()).isEqualTo(RATE);
    }

    @Test
    @DisplayName("Повторная подписка не дублируется (BR-WORK-3)")
    void repeatedSubscriptionIsIdempotent() {
        subscriptionService.subscribe(members.get(0).getId(), taskId);
        subscriptionService.subscribe(members.get(0).getId(), taskId);

        assertThat(subscriptionRepository.findAllForTask(task())).hasSize(1);
    }

    @Test
    @DisplayName("Подписки сверх нормы признания отклоняются (BR-WORK-3)")
    void subscriptionsAboveNormAreRejected() {
        long norm = thresholds.recognitionDailyNorm();
        // Ставка выше нормы целиком: одна доля уже не помещается.
        UUID expensive = proposalService.create(members.get(3).getId(),
                new CreateProposalRequest("Дорогая работа", "Описание",
                        norm + 1, "Обязанности", null)).id();
        proceed(expensive);
        UUID expensiveTask = taskRepository.findByProposalId(expensive).orElseThrow().getId();

        assertThatThrownBy(() -> subscriptionService.subscribe(
                members.get(0).getId(), expensiveTask))
                .isInstanceOf(StandingCostExceededException.class)
                .hasMessageContaining("норму");
        assertThat(subscriptionRepository.findAllForTask(
                taskRepository.findById(expensiveTask).orElseThrow())).isEmpty();
    }

    @Test
    @DisplayName("Держатель не подписывается на свою работу (BR-WORK-3)")
    void holderCannotSubscribeToOwnWork() {
        User holder = members.get(3);

        assertThatThrownBy(() -> subscriptionService.subscribe(holder.getId(), taskId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("держишь");
    }

    // ------------------------------------------------------------------
    // 3.3 – 3.4: оплата и подтверждение
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Оплата идёт за прошедшие подтверждённые сутки и не дублируется (BR-WORK-4)")
    void paymentIsPaidOncePerPeriod() {
        subscriptionService.subscribe(members.get(0).getId(), taskId);
        standingWorkService.confirm(members.get(3).getId(), taskId);

        MOVABLE.set(START.plus(Duration.ofDays(1)));
        taskService.get(members.get(0).getId(), taskId);
        long paidAfterFirstRead = paidTotal();

        taskService.get(members.get(0).getId(), taskId);
        taskService.get(members.get(1).getId(), taskId);

        assertThat(paidAfterFirstRead).isEqualTo(RATE);
        assertThat(paidTotal())
                .as("повторное чтение не оплачивает те же сутки второй раз")
                .isEqualTo(paidAfterFirstRead);
        assertThat(reputationRepository.sumForMember(members.get(3).getId()))
                .as("репутация растёт из признания, а не отдельным путём")
                .isEqualTo(RATE);
    }

    @Test
    @DisplayName("Без подтверждения период не оплачивается (BR-WORK-5)")
    void unconfirmedPeriodIsNotPaid() {
        subscriptionService.subscribe(members.get(0).getId(), taskId);

        MOVABLE.set(START.plus(Duration.ofDays(1)));
        taskService.get(members.get(0).getId(), taskId);

        assertThat(paidTotal()).isZero();
    }

    @Test
    @DisplayName("Подтвердить может только держатель (BR-WORK-5)")
    void onlyHolderConfirms() {
        assertThatThrownBy(() -> standingWorkService.confirm(
                members.get(0).getId(), taskId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("держател");
    }

    @Test
    @DisplayName("Уход держателя не закрывает работу и не отнимает репутацию (BR-WORK-5, BR-TASK-4)")
    void missedConfirmationEndsMandateButKeepsWork() {
        subscriptionService.subscribe(members.get(0).getId(), taskId);
        standingWorkService.confirm(members.get(3).getId(), taskId);

        // Двое суток без подтверждения: вчерашнее покрывает сегодняшний день,
        // но следующий пропуск — уже «не продолжаю».
        MOVABLE.set(START.plus(Duration.ofDays(2)));
        taskService.get(members.get(0).getId(), taskId);

        assertThat(task().getStage()).isEqualTo(TaskStage.IN_WORK);
        assertThat(mandateRepository.findActive(task())).isEmpty();
        assertThat(reputationRepository.sumForMember(members.get(3).getId()))
                .as("уход держателя — не нарушение")
                .isPositive();
    }

    @Test
    @DisplayName("Срок истёк — работа закончена с причиной (BR-WORK-7, BR-TASK-7)")
    void expiredTermClosesWork() {
        MOVABLE.set(TERM_END.plus(Duration.ofHours(1)));
        taskService.get(members.get(0).getId(), taskId);

        Task task = task();
        assertThat(task.getStage()).isEqualTo(TaskStage.CLOSED);
        assertThat(task.getEndReason()).isEqualTo(TaskEndReason.TERM_EXPIRED);
    }

    // ------------------------------------------------------------------
    // 3.5: норма подписки
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Подписка занимает норму признания, но не останавливается (BR-WORK-8)")
    void subscriptionOccupiesNormWithoutStopping() {
        long norm = thresholds.recognitionDailyNorm();
        UUID allNorm = proposalService.create(members.get(3).getId(),
                new CreateProposalRequest("Работа на всю норму", "Описание",
                        norm, "Обязанности", null)).id();
        proceed(allNorm);
        UUID allNormTask = taskRepository.findByProposalId(allNorm).orElseThrow().getId();
        subscriptionService.subscribe(members.get(0).getId(), allNormTask);

        assertThat(subscriptionService.dailyCostOf(members.get(0).getId()))
                .isEqualTo(norm);
        assertThat(recognitionService.supplyOf(members.get(0).getId()).norm())
                .as("свободной нормы не осталось")
                .isZero();
        assertThat(recognitionService.supplyOf(members.get(0).getId()).balance())
                .as("запас не уходит в минус")
                .isZero();
    }

    @Test
    @DisplayName("Отсутствие входа не останавливает подписку (BR-WORK-8)")
    void absenceDoesNotStopSubscription() {
        subscriptionService.subscribe(members.get(0).getId(), taskId);
        standingWorkService.confirm(members.get(3).getId(), taskId);

        MOVABLE.set(START.plus(Duration.ofDays(3)));
        taskService.get(members.get(2).getId(), taskId);

        assertThat(subscriptionRepository.findAllForTask(task()))
                .as("подписка остаётся, хотя подписчик не заходил")
                .hasSize(1);
        assertThat(paidTotal()).isEqualTo(RATE);
    }

    // ------------------------------------------------------------------
    // 3.6: бюджет, траты, цена кандидата
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Трата по постоянной работе без бюджета отклоняется с причиной (BR-BUDGET-4)")
    void spendingIsRejectedWithoutBudget() {
        assertThatThrownBy(() -> reportService.spend(
                members.get(3).getId(), taskId, 10, "материалы"))
                .as("у работы нет денег — тратить нечего")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("нет денежного бюджета");
        assertThat(expenseRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Держатель тратит месячный бюджет постоянной работы (BR-BUDGET-13)")
    void holderSpendsMonthlyBudget() {
        UUID moneyTask = acceptStandingWithMonthlyBudget(MONTHLY_BUDGET);

        ReportResponse report = reportService.spend(
                members.get(3).getId(), moneyTask, 20_000L, "Материалы");

        assertThat(report.budget())
                .as("бюджет работы — сумма месяца, а не потолок")
                .isEqualTo(MONTHLY_BUDGET);
        assertThat(report.spent()).isEqualTo(20_000L);
        assertThat(report.remaining()).isEqualTo(30_000L);
        assertThat(report.canSpend()).isTrue();
    }

    @Test
    @DisplayName("Трата сверх остатка месяца не записывается (BR-BUDGET-4, BR-BUDGET-13)")
    void spendingAboveMonthlyRemainderIsRejected() {
        UUID moneyTask = acceptStandingWithMonthlyBudget(MONTHLY_BUDGET);
        reportService.spend(members.get(3).getId(), moneyTask, 20_000L, "Материалы");

        assertThatThrownBy(() -> reportService.spend(
                members.get(3).getId(), moneyTask, 40_000L, "Ещё материалы"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("остатка бюджета");
        assertThat(expenseRepository.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("Остаток месяца считается по тратам всей работы при смене держателя (BR-BUDGET-13)")
    void monthlyRemainderCountsAllHolders() {
        UUID moneyTask = acceptStandingWithMonthlyBudget(MONTHLY_BUDGET);
        reportService.spend(members.get(3).getId(), moneyTask, 20_000L, "Материалы");

        // Обгон: член 0 собирает больше поддержки и становится держателем.
        legitimacyService.nominateForTask(members.get(0).getId(), moneyTask, null);
        legitimacyService.delegateToTask(members.get(1).getId(), moneyTask, members.get(0).getId());
        legitimacyService.delegateToTask(members.get(2).getId(), moneyTask, members.get(0).getId());
        legitimacyService.delegateToTask(members.get(3).getId(), moneyTask, members.get(0).getId());

        ReportResponse report = reportService.report(members.get(0).getId(), moneyTask);

        assertThat(report.budget())
                .as("бюджет месяца не удваивается при смене держателя")
                .isEqualTo(MONTHLY_BUDGET);
        assertThat(report.remaining())
                .as("новый держатель видит остаток работы, а не полную сумму")
                .isEqualTo(30_000L);
    }

    @Test
    @DisplayName("В новом месяце остаток снова равен полной сумме (BR-BUDGET-14)")
    void monthlyRemainderResetsNextMonth() {
        UUID moneyTask = acceptStandingWithMonthlyBudget(MONTHLY_BUDGET);
        reportService.spend(members.get(3).getId(), moneyTask, 10_000L, "Материалы");

        MOVABLE.set(START.plus(Duration.ofDays(40)));

        ReportResponse report = reportService.report(members.get(3).getId(), moneyTask);

        assertThat(report.budget()).isEqualTo(MONTHLY_BUDGET);
        assertThat(report.spent())
                .as("прошлые траты остаются историей, но в новый месяц не идут")
                .isZero();
        assertThat(report.remaining()).isEqualTo(MONTHLY_BUDGET);
    }

    @Test
    @DisplayName("Выдвижение без цены по постоянной работе принимается (BR-BUDGET-11)")
    void nominationWithoutPriceIsAccepted() {
        // В setup держатель уже выдвигался — его кандидатура есть. Выдвигаем
        // второго члена, чтобы проверить именно «без цены», а не повтор.
        legitimacyService.nominateForTask(members.get(0).getId(), taskId, null);

        assertThat(candidateRepository.findAllForTask(task()))
                .hasSize(2)
                .allSatisfy(candidate -> assertThat(candidate.getPrice()).isNull());
    }

    @Test
    @DisplayName("Закрытие «выполнено / не выполнено» у постоянной работы недоступно (BR-WORK-7)")
    void closureIsRejectedForStandingWork() {
        assertThatThrownBy(() -> closureService.open(members.get(3).getId(), taskId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("по сроку");
    }

    // ------------------------------------------------------------------
    // 4.1 – 4.3: претензия и прекращение
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Претензия останавливает оплату, «продолжать» доплачивает (BR-WORK-6, BR-VOTE-17)")
    void complaintPausesPaymentAndContinuePaysIt() {
        subscriptionService.subscribe(members.get(0).getId(), taskId);
        standingWorkService.confirm(members.get(3).getId(), taskId);

        // Претензия открыта посреди суток: эти сутки не оплачиваются, пока
        // идёт разбор (BR-WORK-6).
        MOVABLE.set(START.plus(Duration.ofHours(12)));
        standingWorkService.fileComplaint(members.get(1).getId(), taskId);

        MOVABLE.set(START.plus(Duration.ofDays(1)));
        taskService.get(members.get(0).getId(), taskId);
        assertThat(paidTotal())
                .as("открытая претензия приостанавливает оплату")
                .isZero();

        standingWorkService.voteOnComplaint(members.get(1).getId(), taskId, false);
        standingWorkService.voteOnComplaint(members.get(2).getId(), taskId, false);

        assertThat(task().getStage()).isEqualTo(TaskStage.IN_WORK);
        taskService.get(members.get(0).getId(), taskId);
        assertThat(paidTotal())
                .as("«продолжать» доплачивает приостановленные периоды")
                .isEqualTo(RATE);
    }

    @Test
    @DisplayName("Доказанная претензия прекращает работу без доплаты (BR-WORK-6, BR-VOTE-17)")
    void provenComplaintTerminatesWork() {
        subscriptionService.subscribe(members.get(0).getId(), taskId);
        standingWorkService.confirm(members.get(3).getId(), taskId);

        MOVABLE.set(START.plus(Duration.ofHours(12)));
        standingWorkService.fileComplaint(members.get(1).getId(), taskId);

        MOVABLE.set(START.plus(Duration.ofDays(1)));
        standingWorkService.voteOnComplaint(members.get(1).getId(), taskId, true);
        standingWorkService.voteOnComplaint(members.get(2).getId(), taskId, true);

        assertThat(task().getStage()).isEqualTo(TaskStage.CLOSED);
        assertThat(task().getEndReason()).isEqualTo(TaskEndReason.TERMINATED);
        assertThat(paidTotal())
                .as("за приостановленные периоды не доплачивают")
                .isZero();
        assertThat(reputationRepository.sumForMember(members.get(3).getId()))
                .as("претензия не уменьшает репутацию")
                .isZero();
    }

    @Test
    @DisplayName("Вторая претензия не открывает второго голосования (BR-WORK-6)")
    void secondComplaintJoinsTheFirst() {
        standingWorkService.fileComplaint(members.get(0).getId(), taskId);
        standingWorkService.fileComplaint(members.get(1).getId(), taskId);

        assertThat(complaintRepository.findAllForTask(task())).hasSize(1);
    }

    // ------------------------------------------------------------------
    // 4.4: подзадачи постоянной работы
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Подзадачи постоянной работы живут, пока работа идёт (BR-SUB-9)")
    void subtasksOfStandingWorkStayOpenWhileWorking() {
        SubtaskResponse created = subtaskService.create(members.get(3).getId(), taskId,
                new CreateSubtaskRequest(null, "Сверить взносы", "За ноябрь", null));

        assertThat(created.frozen()).isFalse();
        assertThat(created.canReport()).isTrue();
    }

    @Test
    @DisplayName("Окончание постоянной работы замораживает подзадачи (BR-SUB-9, BR-WORK-7)")
    void subtasksFreezeWhenStandingWorkEnds() {
        SubtaskResponse created = subtaskService.create(members.get(3).getId(), taskId,
                new CreateSubtaskRequest(null, "Сверить взносы", "За ноябрь", null));

        MOVABLE.set(TERM_END.plus(Duration.ofHours(1)));
        taskService.get(members.get(0).getId(), taskId);

        SubtaskResponse after = subtaskService.card(members.get(3).getId(), taskId, created.id());
        assertThat(after.frozen())
                .as("закрытая работа замораживает ветку")
                .isTrue();
    }

    // ------------------------------------------------------------------
    // Помощники
    // ------------------------------------------------------------------

    /** Доводит предложение до задачи и выбирает держателем указанного члена. */
    private UUID acceptAndElect(User holder) {
        legitimacyService.nominate(holder.getId(), proposalId, null);
        legitimacyService.delegate(members.get(0).getId(), proposalId, holder.getId());
        legitimacyService.delegate(members.get(1).getId(), proposalId, holder.getId());
        proceed(proposalId);
        taskId = taskRepository.findByProposalId(proposalId).orElseThrow().getId();
        taskService.get(members.get(0).getId(), taskId);
        return taskId;
    }

    /** Новая постоянная работа с месячным бюджетом, держателем — четвёртый член. */
    private UUID acceptStandingWithMonthlyBudget(long monthlyBudget) {
        UUID moneyProposal = proposalService.create(members.get(3).getId(),
                new CreateProposalRequest("Кладовщик", "Выдача инвентаря",
                        monthlyBudget, RATE, "Выдавать инвентарь", null)).id();
        legitimacyService.nominate(members.get(3).getId(), moneyProposal, null);
        legitimacyService.delegate(members.get(0).getId(), moneyProposal, members.get(3).getId());
        legitimacyService.delegate(members.get(1).getId(), moneyProposal, members.get(3).getId());
        proposalService.vote(members.get(0).getId(), moneyProposal, true);
        proposalService.vote(members.get(1).getId(), moneyProposal, true);
        UUID moneyTask = taskRepository.findByProposalId(moneyProposal).orElseThrow().getId();
        taskService.get(members.get(0).getId(), moneyTask);
        return moneyTask;
    }

    /**
     * Проходит голосование «делаем»: два голоса из четырёх — досрочное решение.
     */
    private void proceed(UUID id) {
        proposalService.vote(members.get(0).getId(), id, true);
        proposalService.vote(members.get(1).getId(), id, true);
    }

    private long paidTotal() {
        return giftRepository.findAllForPeriods(taskId).stream()
                .mapToLong(gift -> gift.getPoints())
                .sum();
    }

    private Task task() {
        return taskRepository.findByIdWithProposal(taskId).orElseThrow();
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return userRepository.save(user);
    }

    private void cleanDatabase() {
        complaintVoteRepository.deleteAll();
        complaintRepository.deleteAll();
        periodRepository.deleteAll();
        subscriptionRepository.deleteAll();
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
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}
