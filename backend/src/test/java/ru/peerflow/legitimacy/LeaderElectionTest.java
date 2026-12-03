package ru.peerflow.legitimacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.legitimacy.domain.LeaderElection;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.domain.MandateEndReason;
import ru.peerflow.legitimacy.repo.CandidacyRepository;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.legitimacy.web.dto.LegitimacyBoardResponse;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.domain.ProposalStage;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.proposal.web.dto.ProposalResponse;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.reputation.domain.ReputationEntry;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.ClosureService;

/**
 * Выбор лидера, обгон и конец поддержки ({@code BR-LEGIT-4},
 * {@code BR-LEADER-3}, {@code BR-LEADER-4}, {@code BR-LEADER-9},
 * {@code BR-LEADER-10}, {@code BR-LEADER-11}, {@code BR-TASK-4}).
 *
 * <p>Тай-брейкер теперь один — устойчивый случайный ключ пары «предмет +
 * человек» ({@code BR-LEADER-4}). Поэтому проверяется не порядок слоёв, а два
 * свойства: случайность не включается при строгом преимуществе по поддержке, а
 * при равенстве она не зависит ни от репутации, ни от даты вступления и не
 * меняется от перечитывания.
 *
 * <p>Порога удержания больше нет: мандат кончается, когда лидера обошли
 * (строго большая поддержка) или когда поддержка кончилась вовсе. Задача при
 * этом остаётся в работе ({@code BR-TASK-4}), а не возвращается на
 * переголосование.
 */
@SpringBootTest
class LeaderElectionTest extends PostgresTestBase {

    /** Сообщество из десяти человек: 30% порога досрочки — ровно 3 голоса. */
    private static final int MEMBERS = 10;

    /** Голосов, которых достаточно для досрочного решения в таком составе. */
    private static final int VOTES_TO_ACCEPT = 3;

    /** Цена кандидата: чуть ниже потолка 12000 — бюджет берётся из неё. */
    private static final long BUDGET = 10000L;

    /** Цена второго кандидата — проверяем, что бюджет меняется вместе с мандатом. */
    private static final long OTHER_BUDGET = 8000L;

    @Autowired
    private LegitimacyService legitimacyService;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private ClosureService closureService;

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
    private ProposalRepository proposalRepository;

    @Autowired
    private TaskRepository taskRepository;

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
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Community community;
    private final List<User> members = new ArrayList<>();
    private UUID proposalId;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        members.clear();
        community = communityRepository.save(Community.create("Маяк"));
        for (int i = 0; i < MEMBERS; i++) {
            members.add(member("member" + i, "Член " + i));
        }
        proposalId = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Аренда помещения", "Описание", 12000L)).id();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("После «делаем» лидером становится кандидат с наибольшей поддержкой (BR-LIFE-5)")
    void acceptingProposalElectsLeader() {
        User boris = members.get(1);
        User veronika = members.get(2);
        nominate(boris);
        nominate(veronika);
        delegate(members.get(3), boris);
        delegate(members.get(4), boris);
        delegate(members.get(5), veronika);

        acceptProposal();

        LegitimacyBoardResponse board = board();
        assertThat(board.taskId()).isEqualTo(taskId());
        assertThat(board.leader()).isNotNull();
        assertThat(board.leader().memberId()).isEqualTo(boris.getId());
        assertThat(board.leader().support()).isEqualTo(2);
        assertThat(board.leader().active()).isTrue();
    }

    @Test
    @DisplayName("Кандидат без поддержки лидером не становится (BR-LEGIT-4)")
    void candidateWithoutSupportIsNotElected() {
        nominate(members.get(1));

        acceptProposal();

        assertThat(taskStage()).isEqualTo(TaskStage.IN_WORK);
        assertThat(board().leader())
                .as("мандат без доверия сообщества — это назначение, а не выборы")
                .isNull();
        assertThat(task().getTaskBudget())
                .as("бюджет задачи назначается только вместе с мандатом")
                .isNull();
    }

    @Test
    @DisplayName("Большая поддержка важнее накоплений (BR-LEADER-3, BR-REP-3)")
    void supportBeatsReputation() {
        User boris = members.get(1);
        User veronika = members.get(2);
        nominate(boris);
        nominate(veronika);
        addReputation(veronika, 50);
        delegate(members.get(3), boris);
        delegate(members.get(4), boris);
        delegate(members.get(5), veronika);

        acceptProposal();

        assertThat(board().leader().memberId())
                .as("репутация не тай-брейкер и не первый слой: решает поддержка")
                .isEqualTo(boris.getId());
    }

    @Test
    @DisplayName("Ни репутация, ни дата вступления не дают преимущества (BR-LEADER-4, BR-REP-3)")
    void unevenReputationAndTenureGiveNoAdvantage() {
        // Один и тот же человек с форой по репутации и выслуге не выигрывает
        // всякий раз: ключ считается от пары «предмет + человек», а не от
        // накоплений. Проверяем на множестве задач — иначе тест ловил бы
        // одну случайную удачу.
        int favoredWins = 0;
        int total = 200;
        for (int i = 0; i < total; i++) {
            UUID subject = UUID.nameUUIDFromBytes(("subject-" + i).getBytes());
            LeaderElection.CandidateScore favored = new LeaderElection.CandidateScore(
                    subject, UUID.nameUUIDFromBytes("a".getBytes()), "Ветеран", 1);
            LeaderElection.CandidateScore newcomer = new LeaderElection.CandidateScore(
                    subject, UUID.nameUUIDFromBytes("b".getBytes()), "Новичок", 1);

            UUID winner = LeaderElection.elect(List.of(favored, newcomer))
                    .orElseThrow().candidateId();
            if (winner.equals(favored.candidateId())) {
                favoredWins++;
            }
        }

        assertThat(favoredWins)
                .as("форы по репутации и дате вступления в ключе нет — иначе "
                        + "один из двоих выигрывал бы всегда")
                .isBetween(1, total - 1);
    }

    @Test
    @DisplayName("При строгом преимуществе по поддержке случайность не включается (BR-LEADER-3)")
    void strictSupportAdvantageIsNotRandom() {
        List<LeaderElection.CandidateScore> scores = List.of(
                new LeaderElection.CandidateScore(UUID.randomUUID(), members.get(1).getId(), "Слабый", 1),
                new LeaderElection.CandidateScore(UUID.randomUUID(), members.get(2).getId(), "Сильный", 2));

        assertThat(LeaderElection.elect(scores).orElseThrow().candidateId())
                .isEqualTo(members.get(2).getId());
    }

    @Test
    @DisplayName("Равная поддержка даёт устойчивый выбор при перечитывании (BR-LEADER-4)")
    void equalSupportElectionIsStable() {
        User boris = members.get(1);
        User veronika = members.get(2);
        nominate(boris);
        nominate(veronika);
        delegate(members.get(3), boris);
        delegate(members.get(4), veronika);

        acceptProposal();

        UUID elected = board().leader().memberId();
        for (int i = 0; i < 5; i++) {
            assertThat(board().leader().memberId())
                    .as("случайный ключ — функция от пары, а не от момента чтения")
                    .isEqualTo(elected);
        }
        assertThat(mandateRepository.findAllForTask(task()))
                .as("мандат выдаётся один раз, а не переизбирается на каждом чтении")
                .hasSize(1);
    }

    @Test
    @DisplayName("Третий равный кандидат не отбирает мандат (BR-LEADER-9, BR-LEADER-4)")
    void thirdEqualCandidateDoesNotUnseatLeader() {
        User boris = members.get(1);
        User veronika = members.get(2);
        nominate(boris);
        nominate(veronika);
        delegate(members.get(3), boris);
        delegate(members.get(4), veronika);
        acceptProposal();
        UUID elected = board().leader().memberId();

        // Третий кандидат с той же поддержкой: случайный выбор заново не идёт.
        nominateForTask(members.get(5), BUDGET);
        delegateToTask(members.get(6), members.get(5));

        assertThat(board().leader().memberId())
                .as("равенство не переизбирает лидера, иначе мандат прыгал бы")
                .isEqualTo(elected);
        assertThat(mandateRepository.findAllForTask(task())).hasSize(1);
    }

    @Test
    @DisplayName("Обгон: строго большая поддержка заменяет лидера (BR-LEADER-9)")
    void overtakingChangesLeader() {
        User boris = members.get(1);
        User veronika = members.get(2);
        nominate(boris);
        nominate(veronika);
        delegate(members.get(3), boris);
        delegate(members.get(4), boris);
        delegate(members.get(5), boris);
        delegate(members.get(6), boris);
        delegate(members.get(7), veronika);
        delegate(members.get(8), veronika);
        acceptProposal();
        assertThat(board().leader().memberId()).isEqualTo(boris.getId());

        // Прежний лидер и сам передаёт доверие, двое молчавших — тоже:
        // у Вероники 5 против 4 у Бориса.
        delegateToTask(boris, veronika);
        delegateToTask(members.get(0), veronika);
        delegateToTask(members.get(9), veronika);

        LegitimacyBoardResponse board = board();
        assertThat(board.leader()).isNotNull();
        assertThat(board.leader().memberId()).isEqualTo(veronika.getId());
        assertThat(board.leader().active()).isTrue();
        assertThat(board.leader().support()).isEqualTo(5);

        List<LeaderMandate> history = mandateRepository.findAllForTask(task());
        assertThat(history).hasSize(2);
        assertThat(history.get(0).getLeader().getId()).isEqualTo(boris.getId());
        assertThat(history.get(0).isActive()).isFalse();
        assertThat(history.get(0).getEndReason()).isEqualTo(MandateEndReason.OVERTAKEN);
    }

    @Test
    @DisplayName("Равная поддержка оставляет действующего лидера (BR-LEADER-9)")
    void equalSupportKeepsLeader() {
        User boris = members.get(1);
        User veronika = members.get(2);
        nominate(boris);
        nominate(veronika);
        delegate(members.get(3), boris);
        delegate(members.get(4), boris);
        delegate(members.get(5), boris);
        delegate(members.get(6), boris);
        delegate(members.get(7), veronika);
        delegate(members.get(8), veronika);
        acceptProposal();
        assertThat(board().leader().memberId()).isEqualTo(boris.getId());

        // Вероника догоняет: 4 против 4.
        delegateToTask(members.get(0), veronika);
        delegateToTask(members.get(9), veronika);

        LegitimacyBoardResponse board = board();
        assertThat(board.leader().memberId())
                .as("обгон — строгое неравенство, иначе мандат перекидывался бы "
                        + "от каждого обновления экрана")
                .isEqualTo(boris.getId());
        assertThat(board.leader().support()).isEqualTo(4);
        assertThat(mandateRepository.findAllForTask(task())).hasSize(1);
    }

    @Test
    @DisplayName("Обгон сбрасывает начатое закрытие задачи (BR-LEADER-9)")
    void overtakingAbortsClosure() {
        User boris = members.get(1);
        User veronika = members.get(2);
        nominate(boris);
        nominate(veronika);
        delegate(members.get(3), boris);
        delegate(members.get(4), boris);
        acceptProposal();
        assertThat(board().leader().memberId()).isEqualTo(boris.getId());

        closureService.open(boris.getId(), taskId());
        assertThat(task().isClosureOpen()).isTrue();

        delegateToTask(members.get(5), veronika);
        delegateToTask(members.get(6), veronika);
        delegateToTask(members.get(7), veronika);

        assertThat(task().isClosureOpen())
                .as("голосование вёл прежний лидер — новый запускает своё")
                .isFalse();
        assertThat(closureVoteRepository.findAllForTask(task())).isEmpty();
        assertThat(mandateRepository.findActive(task()).orElseThrow()
                .getLeader().getId()).isEqualTo(veronika.getId());
    }

    @Test
    @DisplayName("Обгон меняет бюджет задачи на цену нового лидера (BR-BUDGET-7)")
    void overtakingReassignsTaskBudget() {
        User boris = members.get(1);
        User veronika = members.get(2);
        nominate(boris);
        legitimacyService.nominate(veronika.getId(), proposalId, OTHER_BUDGET);
        delegate(members.get(3), boris);
        delegate(members.get(4), boris);
        acceptProposal();
        assertThat(task().getTaskBudget()).isEqualTo(BUDGET);

        delegateToTask(members.get(5), veronika);
        delegateToTask(members.get(6), veronika);
        delegateToTask(members.get(7), veronika);
        nominateForTask(veronika, OTHER_BUDGET);

        assertThat(task().getTaskBudget())
                .as("бюджет задачи — цена действующего лидера")
                .isEqualTo(OTHER_BUDGET);
        assertThat(task().ceiling())
                .as("потолок утвердило сообщество, и он не меняется")
                .isEqualTo(12000L);
    }

    @Test
    @DisplayName("Нулевая поддержка прекращает мандат с причиной UNSUPPORTED (BR-LEADER-10)")
    void zeroSupportEndsMandate() {
        User boris = members.get(1);
        nominate(boris);
        delegateOthers(boris, 1);
        acceptProposal();
        assertThat(board().leader().support()).isEqualTo(9);

        revokeAllExcept(1);

        // Правила мандата применяются при чтении доски: без него мандат ещё
        // «жив» в базе, хотя поддержки уже нет (BR-LEADER-10).
        assertThat(board().leader().active()).isFalse();

        LeaderMandate mandate = mandateRepository.findAllForTask(task()).get(0);
        assertThat(mandate.isActive()).isFalse();
        assertThat(mandate.getEndReason()).isEqualTo(MandateEndReason.UNSUPPORTED);
        assertThat(mandate.getLeader().getId()).isEqualTo(boris.getId());
    }

    @Test
    @DisplayName("Задача без лидера остаётся в работе, а не возвращается на переголосование (BR-LEADER-10, BR-TASK-4)")
    void leaderlessTaskStaysInWork() {
        User boris = members.get(1);
        nominate(boris);
        delegateOthers(boris, 1);
        acceptProposal();

        revokeAllExcept(1);

        LegitimacyBoardResponse board = board();
        assertThat(taskStage()).isEqualTo(TaskStage.IN_WORK);
        assertThat(proposal().getStage())
                .as("обсуждение не открывается заново: решение «делаем» уже принято")
                .isEqualTo(ProposalStage.ACCEPTED);
        assertThat(task().getTaskBudget())
                .as("бюджет принадлежал прежнему лидеру и сброшен")
                .isNull();
        assertThat(board.leader())
                .as("лидера нет: осталась только история мандата")
                .isNotNull();
        assertThat(board.leader().active()).isFalse();
    }

    @Test
    @DisplayName("Без переголосования голоса «делаем» остаются как были (BR-TASK-4)")
    void votesAreNotResetOnMandateLoss() {
        User boris = members.get(1);
        nominate(boris);
        delegateOthers(boris, 1);
        acceptProposal();

        revokeAllExcept(1);
        board();

        ProposalResponse proposal = proposalService.get(members.get(0).getId(), proposalId);
        assertThat(proposal.votesFor())
                .as("вопрос «делаем» не переоткрывается")
                .isEqualTo(VOTES_TO_ACCEPT);
        assertThat(proposal.votesAgainst()).isZero();
    }

    @Test
    @DisplayName("Конец поддержки объясняется причиной (BR-LEADER-6)")
    void mandateEndHasReason() {
        User boris = members.get(1);
        nominate(boris);
        delegateOthers(boris, 1);
        acceptProposal();

        revokeAllExcept(1);

        LegitimacyBoardResponse board = board();
        assertThat(board.leader()).isNotNull();
        assertThat(board.leader().memberId()).isEqualTo(boris.getId());
        assertThat(board.leader().active()).isFalse();
        assertThat(board.leader().endReason()).isEqualTo(MandateEndReason.UNSUPPORTED);
    }

    @Test
    @DisplayName("Выдвигаться по предложению можно только пока идёт обсуждение (BR-LEADER-1)")
    void cannotNominateAfterDecision() {
        nominate(members.get(1));
        delegate(members.get(2), members.get(1));
        acceptProposal();

        assertThatThrownBy(() -> legitimacyService.nominate(
                members.get(3).getId(), proposalId, BUDGET))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("голосование по предложению закрыто");
    }

    @Test
    @DisplayName("После решения выдвигаются уже по задаче (BR-LEADER-1)")
    void canNominateByTaskAfterDecision() {
        nominate(members.get(1));
        delegate(members.get(2), members.get(1));
        acceptProposal();

        legitimacyService.nominateForTask(members.get(3).getId(), taskId(), BUDGET);

        assertThat(candidateRepository.findAllForTask(task()))
                .extracting(candidate -> candidate.getMember().getId())
                .contains(members.get(3).getId());
    }

    @Test
    @DisplayName("Повторное выдвижение не создаёт второго кандидата (BR-LEADER-1)")
    void nominationIsIdempotent() {
        nominate(members.get(1));
        nominate(members.get(1));

        assertThat(candidacyRepository.findAllForProposal(proposal())).hasSize(1);
    }

    @Test
    @DisplayName("Бюджет задачи — цена победившего кандидата, а не потолок (BR-LIFE-6, BR-BUDGET-8)")
    void taskBudgetComesFromWinnerPrice() {
        User boris = members.get(1);
        nominate(boris);
        delegate(members.get(2), boris);
        delegate(members.get(3), boris);
        acceptProposal();

        assertThat(proposal().getBudget())
                .as("потолок не меняется: его утвердило сообщество")
                .isEqualTo(12000L);
        assertThat(task().getTaskBudget())
                .as("лидер работает за свою цену внутри потолка")
                .isEqualTo(BUDGET);
    }

    @Test
    @DisplayName("Кандидат не может назвать цену выше потолка (BR-BUDGET-8)")
    void candidatePriceCannotExceedCeiling() {
        assertThatThrownBy(() -> legitimacyService.nominate(
                members.get(1).getId(), proposalId, 12001L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("больше потолка");
    }

    @Test
    @DisplayName("Кандидат может назвать ноль — работа бесплатна (BR-BUDGET-12)")
    void candidateMayNameZeroPrice() {
        User boris = members.get(1);
        legitimacyService.nominate(boris.getId(), proposalId, 0L);
        delegate(members.get(2), boris);
        delegate(members.get(3), boris);
        acceptProposal();

        assertThat(candidacyRepository.findForProposalAndMember(proposal(), boris.getId())
                .orElseThrow().getPrice())
                .as("ноль сохраняется как ноль, а не превращается в пусто")
                .isZero();
        assertThat(task().getTaskBudget())
                .as("бесплатная работа не получает бюджета")
                .isNull();
    }

    @Test
    @DisplayName("Кандидат может выдвинуться без цены при потолке (BR-BUDGET-12)")
    void candidateWithoutPriceTakesCeiling() {
        User boris = members.get(1);
        legitimacyService.nominate(boris.getId(), proposalId, null);
        delegate(members.get(2), boris);
        delegate(members.get(3), boris);
        acceptProposal();

        assertThat(task().getTaskBudget())
                .as("пустая цена — «согласен с утверждённым потолком»")
                .isEqualTo(12000L);
    }

    @Test
    @DisplayName("Передумать о цене можно, пока идёт обсуждение (BR-BUDGET-8)")
    void candidateCanChangePriceBeforeDecision() {
        User boris = members.get(1);
        nominate(boris);
        legitimacyService.nominate(boris.getId(), proposalId, 4000L);

        assertThat(candidacyRepository.findForProposalAndMember(proposal(), boris.getId())
                .orElseThrow().getPrice()).isEqualTo(4000L);
    }

    @Test
    @DisplayName("Обойдённый лидер репутацию не получает: её даёт только признание (BR-LEADER-11, BR-REP-1)")
    void overtakenLeaderGetsNoReputation() {
        User boris = members.get(1);
        User veronika = members.get(2);
        nominate(boris);
        nominate(veronika);
        delegate(members.get(3), boris);
        delegate(members.get(4), boris);
        acceptProposal();
        assertThat(board().leader().memberId()).isEqualTo(boris.getId());

        delegateToTask(members.get(5), veronika);
        delegateToTask(members.get(6), veronika);
        delegateToTask(members.get(7), veronika);
        assertThat(board().leader().memberId()).isEqualTo(veronika.getId());

        // Закрываем задачу уже при новом лидере. В сообществе из десяти
        // досрочка требует трёх голосов (BR-VOTE-11).
        closureService.open(veronika.getId(), taskId());
        closureService.vote(members.get(3).getId(), taskId(), true);
        closureService.vote(members.get(4).getId(), taskId(), true);
        closureService.vote(members.get(5).getId(), taskId(), true);

        assertThat(taskStage()).isEqualTo(TaskStage.CLOSED);
        assertThat(reputationRepository.sumForMember(boris.getId()))
                .as("обойдённому лидеру репутация не начисляется")
                .isZero();
        assertThat(reputationRepository.sumForMember(veronika.getId()))
                .as("закрытие задачи репутации не даёт: её приносит только признание (BR-REP-1)")
                .isZero();
        assertThat(reputationRepository.findAll())
                .as("журнал остаётся пустым, пока работу никто не признал")
                .isEmpty();
    }

    /**
     * Голосует «делаем» столькими голосами, сколько нужно для досрочного
     * решения в сообществе из десяти человек.
     */
    private void acceptProposal() {
        for (int i = 0; i < VOTES_TO_ACCEPT; i++) {
            proposalService.vote(members.get(i).getId(), proposalId, true);
        }
    }

    private void nominate(User user) {
        legitimacyService.nominate(user.getId(), proposalId, BUDGET);
    }

    private void nominateForTask(User user, long price) {
        legitimacyService.nominateForTask(user.getId(), taskId(), price);
    }

    private void delegate(User from, User to) {
        legitimacyService.delegate(from.getId(), proposalId, to.getId());
    }

    private void delegateToTask(User from, User to) {
        legitimacyService.delegateToTask(from.getId(), taskId(), to.getId());
    }

    /**
     * Передаёт доверие кандидату от всех, кроме него самого: себе передавать
     * нечего ({@code BR-LEGIT-2}).
     */
    private void delegateOthers(User candidate, int candidateIndex) {
        for (int i = 0; i < MEMBERS; i++) {
            if (i != candidateIndex) {
                delegate(members.get(i), candidate);
            }
        }
    }

    private void revoke(User from) {
        legitimacyService.revoke(from.getId(), proposalId);
    }

    /**
     * Отзывает доверие у всех, кроме самого лидера: поддержка становится
     * нулевой ({@code BR-LEADER-10}). Себе передавать нечего, поэтому его
     * собственный голос в журнале отсутствует и отзывать у него нечего.
     */
    private void revokeAllExcept(int leaderIndex) {
        for (int i = 0; i < MEMBERS; i++) {
            if (i != leaderIndex) {
                revoke(members.get(i));
            }
        }
    }

    /**
     * Кандидаты, лидер и доверие по задаче — чтение применяет правила мандата.
     */
    private LegitimacyBoardResponse board() {
        return legitimacyService.boardForTask(members.get(0).getId(), taskId());
    }

    private Proposal proposal() {
        return proposalRepository.findById(proposalId).orElseThrow();
    }

    private Task task() {
        return taskRepository.findByProposalId(proposalId).orElseThrow();
    }

    private UUID taskId() {
        return task().getId();
    }

    private TaskStage taskStage() {
        return task().getStage();
    }

    /**
     * Даёт человеку репутацию за ранее закрытую задачу.
     *
     * <p>Репутация — это достижение за закрытую работу ({@code BR-REP-1}), а не
     * произвольное число. Поэтому сначала появляется настоящая задача, затем в
     * журнал пишется начисление за неё: проверка должна видеть данные той же
     * формы, что и в жизни.
     */
    private void addReputation(User member, long points) {
        UUID otherProposal = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Старая задача", "Описание", 12000L)).id();
        legitimacyService.nominate(members.get(1).getId(), otherProposal, BUDGET);
        legitimacyService.delegate(members.get(2).getId(), otherProposal,
                members.get(1).getId());
        legitimacyService.delegate(members.get(3).getId(), otherProposal,
                members.get(1).getId());
        for (int i = 0; i < VOTES_TO_ACCEPT; i++) {
            proposalService.vote(members.get(i).getId(), otherProposal, true);
        }
        Task otherTask = taskRepository.findByProposalId(otherProposal).orElseThrow();
        jdbcTemplate.update("""
                insert into reputation_ledger (member_id, task_id, points, reason)
                values (?, ?, ?, 'TASK_CLOSED')
                """, member.getId(), otherTask.getId(), points);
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
