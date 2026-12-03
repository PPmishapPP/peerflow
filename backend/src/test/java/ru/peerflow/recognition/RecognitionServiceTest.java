package ru.peerflow.recognition;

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
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.recognition.domain.RecognitionAccount;
import ru.peerflow.recognition.domain.RecognitionGift;
import ru.peerflow.recognition.domain.RecognitionSubject;
import ru.peerflow.recognition.domain.RecognitionSubjectKind;
import ru.peerflow.recognition.domain.RecognitionSupply;
import ru.peerflow.recognition.repo.RecognitionAccountRepository;
import ru.peerflow.recognition.repo.RecognitionGiftRepository;
import ru.peerflow.recognition.service.InsufficientRecognitionException;
import ru.peerflow.recognition.service.RecognitionService;
import ru.peerflow.recognition.service.RecognitionTargetException;
import ru.peerflow.recognition.web.dto.GiveRecognitionRequest;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.reputation.domain.ReputationEntry;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.subtask.service.SubtaskService;
import ru.peerflow.subtask.web.dto.CreateSubtaskRequest;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.ClosureService;

/**
 * Жест признания и запас ({@code BR-RECOG-1} – {@code BR-RECOG-4},
 * {@code BR-REP-1}).
 *
 * <p>Проверяется то, чего не видно в чистом домене: получатель выводится по
 * работе, запас меняется в базе, а журнал репутации пополняется ровно одной
 * записью на жест. Получателя сервер не берёт из запроса, поэтому «кого
 * наградили» — это отдельная проверка, а не следствие разбора тела.
 */
@SpringBootTest
@Import(RecognitionServiceTest.MovableClockConfiguration.class)
class RecognitionServiceTest extends PostgresTestBase {

    private static final int MEMBERS = 3;

    /** Цена лидера: чуть ниже потолка — бюджет задачи берётся из неё. */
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
    private RecognitionService recognitionService;

    @Autowired
    private RecognitionAccountRepository accountRepository;

    @Autowired
    private RecognitionGiftRepository giftRepository;

    @Autowired
    private ReputationEntryRepository reputationRepository;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private LegitimacyService legitimacyService;

    @Autowired
    private ClosureService closureService;

    @Autowired
    private SubtaskService subtaskService;

    @Autowired
    private PeerflowThresholds thresholds;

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
    @DisplayName("Жест за задачу идёт лидеру и прибавляет репутацию (BR-RECOG-3, BR-REP-1)")
    void giftForTaskGoesToLeader() {
        User leader = electLeader();
        User giver = members.get(0);

        RecognitionGift gift = recognitionService.give(giver.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 5));

        assertThat(gift.getFrom().getId()).isEqualTo(giver.getId());
        assertThat(gift.getTo().getId())
                .as("получателя сервер выводит по работе, а не берёт из запроса")
                .isEqualTo(leader.getId());
        assertThat(gift.subject())
                .isEqualTo(new RecognitionSubject(RecognitionSubjectKind.TASK, taskId()));
        assertThat(reputationRepository.sumForMember(leader.getId())).isEqualTo(5);

        List<ReputationEntry> entries = reputationRepository.findAllForMember(leader.getId());
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).getReason()).isEqualTo(ReputationEntry.Reason.RECOGNITION);
        assertThat(entries.get(0).getGift().getId()).isEqualTo(gift.getId());
        assertThat(entries.get(0).subject().id()).isEqualTo(taskId());
    }

    @Test
    @DisplayName("Жест списывает запас дающего (BR-RECOG-3)")
    void giftSpendsGiversSupply() {
        electLeader();
        User giver = members.get(0);
        long before = recognitionService.supplyOf(giver.getId()).balance();

        recognitionService.give(giver.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 30));

        assertThat(recognitionService.supplyOf(giver.getId()).balance())
                .isEqualTo(before - 30);
    }

    @Test
    @DisplayName("Признание больше остатка отклоняется и не тратит запас (BR-RECOG-3)")
    void giftLargerThanBalanceIsRejected() {
        electLeader();
        User giver = members.get(0);
        accountRepository.save(RecognitionAccount.open(
                giver, 3, RecognitionSupply.dayStart(MOVABLE.instant())));

        assertThatThrownBy(() -> recognitionService.give(giver.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 5)))
                .isInstanceOf(InsufficientRecognitionException.class)
                .hasMessageContaining("не хватает");

        assertThat(recognitionService.supplyOf(giver.getId()).balance()).isEqualTo(3);
        assertThat(giftRepository.findAll()).isEmpty();
        assertThat(reputationRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Признать себя нельзя, даже если работа своя (BR-RECOG-3)")
    void cannotRecogniseOwnWork() {
        User leader = electLeader();

        assertThatThrownBy(() -> recognitionService.give(leader.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("самого себя");
        assertThat(giftRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Работа без исполнителя не признаётся (BR-RECOG-3)")
    void workWithoutExecutorIsRejected() {
        // Предложение принято, но кандидата не выдвигали: задача ждёт
        // поддержанного лидера (BR-TASK-4), и награждать некого.
        UUID accepted = acceptWithoutLeader();
        UUID taskWithoutLeader = taskRepository.findByProposalId(accepted).orElseThrow().getId();

        assertThatThrownBy(() -> recognitionService.give(members.get(0).getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskWithoutLeader, 5)))
                .isInstanceOf(RecognitionTargetException.class);
    }

    @Test
    @DisplayName("Закрытую задачу признают последнему лидеру (BR-RECOG-3)")
    void closedTaskGoesToLastLeader() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);
        assertThat(mandateRepository.findActive(task()).isPresent())
                .as("закрытие задачи завершает мандат")
                .isFalse();

        recognitionService.give(members.get(0).getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 5));

        assertThat(reputationRepository.sumForMember(leader.getId()))
                .as("награда идёт тому, кто работу вёл")
                .isEqualTo(5);
    }

    @Test
    @DisplayName("Жест за подзадачу идёт назначенному исполнителю (BR-RECOG-3)")
    void giftForSubtaskGoesToExecutor() {
        User leader = electLeader();
        User executor = members.get(1);
        UUID subtaskId = subtask(leader, executor.getId());

        recognitionService.give(members.get(0).getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.SUBTASK, subtaskId, 7));

        assertThat(reputationRepository.sumForMember(executor.getId())).isEqualTo(7);
        assertThat(reputationRepository.sumForMember(leader.getId()))
                .as("назначенный исполнитель важнее лидера")
                .isZero();
        assertThat(reputationRepository.findAllForMember(executor.getId()).get(0).subject().kind())
                .isEqualTo(RecognitionSubjectKind.SUBTASK);
    }

    @Test
    @DisplayName("Подзадача без исполнителя считается работой лидера (BR-SUB-3, BR-RECOG-3)")
    void subtaskWithoutExecutorGoesToLeader() {
        User leader = electLeader();
        UUID subtaskId = subtask(leader, null);

        recognitionService.give(members.get(0).getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.SUBTASK, subtaskId, 4));

        assertThat(reputationRepository.sumForMember(leader.getId())).isEqualTo(4);
    }

    @Test
    @DisplayName("Повторное чтение в те же сутки не пополняет запас (BR-RECOG-2)")
    void supplyDoesNotGrowWithinTheSameDay() {
        electLeader();
        User giver = members.get(0);
        recognitionService.give(giver.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 300));

        long spent = recognitionService.supplyOf(giver.getId()).balance();
        assertThat(recognitionService.supplyOf(giver.getId()).balance()).isEqualTo(spent);
        assertThat(recognitionService.remainingOf(giver.getId())).isEqualTo(spent);
        assertThat(spent).isEqualTo(thresholds.recognitionCap() - 300);
    }

    @Test
    @DisplayName("На следующий день запас пополняется нормой (BR-RECOG-2)")
    void supplyTopsUpNextDay() {
        electLeader();
        User giver = members.get(0);
        recognitionService.give(giver.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 300));
        long spent = recognitionService.supplyOf(giver.getId()).balance();

        MOVABLE.advance(Duration.ofDays(1));

        assertThat(recognitionService.supplyOf(giver.getId()).balance())
                .isEqualTo(spent + thresholds.recognitionDailyNorm());
    }

    @Test
    @DisplayName("Нового члена запас — потолок, а не ноль (BR-RECOG-2)")
    void newMemberStartsWithCap() {
        RecognitionSupply supply = recognitionService.supplyOf(members.get(0).getId());

        assertThat(supply.balance()).isEqualTo(thresholds.recognitionCap());
        assertThat(supply.norm()).isEqualTo(thresholds.recognitionDailyNorm());
    }

    @Test
    @DisplayName("Непринятому признание не положено (BR-RECOG-1)")
    void nonMemberHasNoSupply() {
        electLeader();
        User applicant = userRepository.save(User.register("petr", "hash", "Пётр"));

        assertThatThrownBy(() -> recognitionService.supplyOf(applicant.getId()))
                .isInstanceOf(
                        ru.peerflow.community.service.MembershipRequiredException.class);
        assertThatThrownBy(() -> recognitionService.give(applicant.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 5)))
                .isInstanceOf(
                        ru.peerflow.community.service.MembershipRequiredException.class);
        assertThat(giftRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Три признания по 5 дают 15 и три записи (BR-REP-1)")
    void threeRecognitionsAddUpToFifteen() {
        User leader = electLeader();
        // Лидер — третий член, поэтому третий голос даёт новый участник: себе
        // признание передать нельзя (BR-RECOG-3).
        User third = member("member3", "Член 3");
        recognitionService.give(members.get(0).getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 5));
        recognitionService.give(members.get(1).getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 5));
        recognitionService.give(third.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 5));

        assertThat(reputationRepository.sumForMember(leader.getId())).isEqualTo(15);
        assertThat(reputationRepository.findAllForMember(leader.getId()))
                .as("каждый жест — отдельная строка журнала")
                .hasSize(3);
    }

    @Test
    @DisplayName("Одну работу можно признать несколько раз: ограничения нет (BR-REP-1)")
    void sameWorkCanBeRecognisedTwiceBySameMember() {
        User leader = electLeader();
        User giver = members.get(0);

        recognitionService.give(giver.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 2));
        recognitionService.give(giver.getId(),
                new GiveRecognitionRequest(RecognitionSubjectKind.TASK, taskId(), 3));

        assertThat(reputationRepository.sumForMember(leader.getId())).isEqualTo(5);
        assertThat(giftRepository.findAll()).hasSize(2);
    }

    @Test
    @DisplayName("Закрытие задачи без признания не создаёт записи (BR-REP-1)")
    void closureWithoutRecognitionLeavesLedgerEmpty() {
        User leader = electLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);

        assertThat(reputationRepository.findAll()).isEmpty();
        assertThat(reputationRepository.sumForMember(leader.getId())).isZero();
    }

    private UUID subtask(User leader, UUID executorId) {
        return subtaskService.create(leader.getId(), taskId(),
                new CreateSubtaskRequest(null, "Купить петли", "Двадцать штук",
                        executorId == null ? null : executorId.toString()))
                .id();
    }

    /**
     * Проводит предложение в работу без лидера: голосов достаточно для
     * решения, но кандидата никто не выдвигал.
     */
    private UUID acceptWithoutLeader() {
        UUID second = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Вторая тема", "Описание", 5000L)).id();
        proposalService.vote(members.get(0).getId(), second, true);
        proposalService.vote(members.get(1).getId(), second, true);
        return second;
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

        void advance(Duration duration) {
            this.now = now.plus(duration);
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
