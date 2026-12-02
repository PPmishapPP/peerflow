package ru.peerflow.subtask.service;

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

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MemberNotFoundException;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.legitimacy.service.NotLeaderException;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.subtask.domain.SubtaskStage;
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.subtask.web.dto.CreateSubtaskRequest;
import ru.peerflow.subtask.web.dto.MyExecutingSubtaskResponse;
import ru.peerflow.subtask.web.dto.SubtaskResponse;
import ru.peerflow.subtask.web.dto.SubtaskTreeResponse;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.ClosureService;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Подзадачи: создание, исполнитель, стадии и дерево ({@code BR-SUB-1} –
 * {@code BR-SUB-5}, {@code BR-SUB-8} – {@code BR-SUB-11}).
 *
 * <p>Проверяется то, что нельзя проверить в чистом домене: права по мандату,
 * заморозка по корню, прогресс ветки и профиль исполнителя. Три члена
 * сообщества: досрочка наступает на двух голосах «за».
 */
@SpringBootTest
class SubtaskServiceTest extends PostgresTestBase {

    private static final int MEMBERS = 3;

    /** Цена лидера: чуть ниже потолка — бюджет задачи берётся из неё. */
    private static final long BUDGET = 10000L;

    @Autowired
    private SubtaskService subtaskService;

    @Autowired
    private SubtaskRepository subtaskRepository;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private ClosureService closureService;

    @Autowired
    private LegitimacyService legitimacyService;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private LegitimacyEventRepository eventRepository;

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

    @Autowired
    private ClosureVoteRepository closureVoteRepository;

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
                new CreateProposalRequest("Печать листовок", "Описание", 12000L)).id();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Лидер создаёт подзадачу, она видна в дереве в работе (BR-SUB-1)")
    void leaderCreatesSubtask() {
        User leader = electLeader();

        SubtaskResponse created = create(leader, "Купить петли", "Двадцать штук");

        assertThat(created.stage()).isEqualTo(SubtaskStage.IN_WORK);
        assertThat(created.depth()).isZero();
        assertThat(created.parentId()).isNull();
        assertThat(created.taskId()).isEqualTo(taskId());
        assertThat(created.executorId())
                .as("без назначения исполняет действующий лидер (BR-SUB-3)")
                .isEqualTo(leader.getId());
        assertThat(created.executorAssigned()).isFalse();
        assertThat(created.canDecompose()).isTrue();

        SubtaskTreeResponse tree = subtaskService.tree(leader.getId(), taskId());
        assertThat(tree.subtasks()).extracting(SubtaskResponse::id)
                .containsExactly(created.id());
        assertThat(tree.canDecompose()).isTrue();
    }

    @Test
    @DisplayName("Создать подзадачу может только лидер задачи (BR-SUB-1)")
    void onlyLeaderCreates() {
        User leader = electLeader();

        assertThatThrownBy(() -> create(members.get(0), "Петли", "Двадцать штук"))
                .as("исполнитель уже созданной подзадачи — тоже не лидер")
                .isInstanceOf(NotLeaderException.class);
        assertThat(subtaskRepository.findAllForTask(task())).isEmpty();

        create(leader, "Петли", "Двадцать штук");
        assertThatThrownBy(() -> create(members.get(0), "Ещё", "Описание"))
                .isInstanceOf(NotLeaderException.class);
    }

    @Test
    @DisplayName("В закрытой задаче подзадача не создаётся (BR-SUB-1, BR-SUB-9)")
    void noCreationInClosedTask() {
        User leader = electLeader();
        SubtaskResponse saved = create(leader, "Петли", "Двадцать штук");
        closeTask();

        assertThatThrownBy(() -> create(leader, "Поздняя", "Описание"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(subtaskRepository.findAllForTask(task()))
                .as("уже сохранённые подзадачи не изменились")
                .extracting(subtask -> subtask.getId())
                .containsExactly(saved.id());
    }

    @Test
    @DisplayName("Пустые поля не создают подзадачу (BR-SUB-1)")
    void rejectsBlankFields() {
        User leader = electLeader();

        assertThatThrownBy(() -> create(leader, "  ", "Описание"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("заголовок");
        assertThatThrownBy(() -> create(leader, "Заголовок", "  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("описание");
    }

    @Test
    @DisplayName("Декомпозиция: подзадача под подзадачей становится дочерней (BR-SUB-1, BR-SUB-8)")
    void decomposesSubtask() {
        User leader = electLeader();
        SubtaskResponse root = create(leader, "Корень", "Описание");

        SubtaskResponse child = subtaskService.create(leader.getId(), taskId(),
                new CreateSubtaskRequest(root.id().toString(), "Ребёнок", "Описание", null));
        SubtaskResponse grandchild = subtaskService.create(leader.getId(), taskId(),
                new CreateSubtaskRequest(child.id().toString(), "Внук", "Описание", null));

        assertThat(child.parentId()).isEqualTo(root.id());
        assertThat(child.depth()).isEqualTo(1);
        assertThat(grandchild.depth()).isEqualTo(2);

        SubtaskTreeResponse tree = subtaskService.tree(leader.getId(), taskId());
        assertThat(tree.subtasks()).extracting(SubtaskResponse::title)
                .containsExactly("Корень", "Ребёнок", "Внук");
        assertThat(tree.subtasks()).extracting(SubtaskResponse::depth)
                .containsExactly(0, 1, 2);
    }

    @Test
    @DisplayName("Родитель из чужой задачи не принимается (BR-SUB-1)")
    void rejectsParentFromOtherTask() {
        User leader = electLeader();
        UUID otherTask = secondTask(leader);
        SubtaskResponse foreign = subtaskService.create(leader.getId(), otherTask,
                new CreateSubtaskRequest(null, "Чужая", "Описание", null));

        assertThatThrownBy(() -> subtaskService.create(leader.getId(), taskId(),
                new CreateSubtaskRequest(foreign.id().toString(), "Своя", "Описание", null)))
                .isInstanceOf(SubtaskNotFoundException.class);
    }

    @Test
    @DisplayName("Исполнителя назначает и снимает лидер (BR-SUB-2)")
    void leaderAssignsAndClearsExecutor() {
        User leader = electLeader();
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");
        User executor = members.get(0);

        SubtaskResponse assigned = subtaskService.assignExecutor(
                leader.getId(), taskId(), subtask.id(), executor.getId());

        assertThat(assigned.executorId()).isEqualTo(executor.getId());
        assertThat(assigned.executorAssigned()).isTrue();
        assertThat(assigned.canClaim())
                .as("назначенный исполнитель может заявить готовность")
                .isFalse();

        SubtaskResponse cleared = subtaskService.assignExecutor(
                leader.getId(), taskId(), subtask.id(), null);

        assertThat(cleared.executorId())
                .as("снятие возвращает подзадачу лидеру (BR-SUB-3)")
                .isEqualTo(leader.getId());
        assertThat(cleared.executorAssigned()).isFalse();
    }

    @Test
    @DisplayName("Исполнитель не меняет назначение сам (BR-SUB-2)")
    void executorCannotReassign() {
        User leader = electLeader();
        User executor = members.get(0);
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");
        subtaskService.assignExecutor(leader.getId(), taskId(), subtask.id(), executor.getId());

        assertThatThrownBy(() -> subtaskService.assignExecutor(
                executor.getId(), taskId(), subtask.id(), null))
                .as("снять себя исполнитель не может")
                .isInstanceOf(NotLeaderException.class);
        assertThat(subtaskRepository.findByIdWithTask(subtask.id()).orElseThrow().getExecutor())
                .isNotNull();
    }

    @Test
    @DisplayName("Назначается только действующий член сообщества (BR-SUB-2)")
    void rejectsExecutorFromOutside() {
        User leader = electLeader();
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");
        User outsider = userRepository.save(User.register("petr", "hash", "Пётр"));

        assertThatThrownBy(() -> subtaskService.assignExecutor(
                leader.getId(), taskId(), subtask.id(), outsider.getId()))
                .isInstanceOf(MemberNotFoundException.class);
    }

    @Test
    @DisplayName("Готовность заявляет исполнитель, лидер закрывает (BR-SUB-5)")
    void executorClaimsAndLeaderCloses() {
        User leader = electLeader();
        User executor = members.get(0);
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");
        subtaskService.assignExecutor(leader.getId(), taskId(), subtask.id(), executor.getId());

        SubtaskResponse claim = subtaskService.claim(executor.getId(), taskId(), subtask.id());
        assertThat(claim.stage()).isEqualTo(SubtaskStage.ON_REVIEW);
        assertThat(claim.claimedAt()).isNotNull();

        SubtaskResponse closed = subtaskService.close(leader.getId(), taskId(), subtask.id());
        assertThat(closed.stage()).isEqualTo(SubtaskStage.CLOSED);
        assertThat(closed.closedAt()).isNotNull();
    }

    @Test
    @DisplayName("Заявить готовность может только исполнитель (BR-SUB-5)")
    void onlyExecutorClaims() {
        User leader = electLeader();
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");
        SubtaskResponse assigned = subtaskService.assignExecutor(
                leader.getId(), taskId(), subtask.id(), members.get(0).getId());

        assertThatThrownBy(() -> subtaskService.claim(
                members.get(1).getId(), taskId(), subtask.id()))
                .as("посторонний не заявляет готовность")
                .isInstanceOf(NotLeaderException.class);
        assertThatThrownBy(() -> subtaskService.claim(
                leader.getId(), taskId(), subtask.id()))
                .as("лидер задачи не исполнитель, когда исполнитель назначен")
                .isInstanceOf(NotLeaderException.class);
        assertThat(assigned.stage()).isEqualTo(SubtaskStage.IN_WORK);
    }

    @Test
    @DisplayName("Закрыть незаявленную подзадачу нельзя (BR-SUB-5)")
    void closesOnlyClaimed() {
        User leader = electLeader();
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");

        assertThatThrownBy(() -> subtaskService.close(leader.getId(), taskId(), subtask.id()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("на проверке");
    }

    @Test
    @DisplayName("Закрывает только лидер задачи (BR-SUB-5)")
    void onlyLeaderCloses() {
        User leader = electLeader();
        User executor = members.get(0);
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");
        subtaskService.assignExecutor(leader.getId(), taskId(), subtask.id(), executor.getId());
        subtaskService.claim(executor.getId(), taskId(), subtask.id());

        assertThatThrownBy(() -> subtaskService.close(executor.getId(), taskId(), subtask.id()))
                .isInstanceOf(NotLeaderException.class);
        assertThat(subtaskService.card(leader.getId(), taskId(), subtask.id()).stage())
                .isEqualTo(SubtaskStage.ON_REVIEW);
    }

    @Test
    @DisplayName("Возврат в работу снова позволяет заявить готовность (BR-SUB-5)")
    void leaderReturnsToWork() {
        User leader = electLeader();
        User executor = members.get(0);
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");
        subtaskService.assignExecutor(leader.getId(), taskId(), subtask.id(), executor.getId());
        subtaskService.claim(executor.getId(), taskId(), subtask.id());

        SubtaskResponse reopened = subtaskService.reopen(leader.getId(), taskId(), subtask.id());

        assertThat(reopened.stage()).isEqualTo(SubtaskStage.IN_WORK);
        assertThat(reopened.claimedAt()).isNull();
        assertThat(subtaskService.claim(executor.getId(), taskId(), subtask.id()).stage())
                .isEqualTo(SubtaskStage.ON_REVIEW);
    }

    @Test
    @DisplayName("В закрытой задаче ветка только читается (BR-SUB-9)")
    void closedTaskFreezesBranch() {
        User leader = electLeader();
        User executor = members.get(0);
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");
        subtaskService.assignExecutor(leader.getId(), taskId(), subtask.id(), executor.getId());
        closeTask();

        assertThat(subtaskService.tree(executor.getId(), taskId()).subtasks()).hasSize(1);
        assertThat(subtaskService.card(executor.getId(), taskId(), subtask.id()).stage())
                .as("стадии подзадач закрытие задачи не переписывает")
                .isEqualTo(SubtaskStage.IN_WORK);

        assertThatThrownBy(() -> subtaskService.claim(executor.getId(), taskId(), subtask.id()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> subtaskService.assignExecutor(
                leader.getId(), taskId(), subtask.id(), null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> subtaskService.close(leader.getId(), taskId(), subtask.id()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Прогресс ветки: открытые и закрытые считаются сервером (BR-SUB-8)")
    void countsOpenAndClosed() {
        User leader = electLeader();
        SubtaskResponse first = create(leader, "Первая", "Описание");
        SubtaskResponse second = create(leader, "Вторая", "Описание");
        SubtaskResponse third = create(leader, "Третья", "Описание");

        subtaskService.close(leader.getId(), taskId(), closeNow(leader, first));
        subtaskService.close(leader.getId(), taskId(), closeNow(leader, third));

        SubtaskService.Progress progress =
                subtaskService.progressFor(List.of(task())).get(taskId());

        assertThat(progress).isNotNull();
        assertThat(progress.open()).isEqualTo(1);
        assertThat(progress.closed()).isEqualTo(2);
        assertThat(subtaskRepository.findAllForTask(task()))
                .as("закрытые подзадачи остаются в дереве")
                .hasSize(3);
        assertThat(subtaskService.tree(leader.getId(), taskId()).subtasks())
                .extracting(SubtaskResponse::id)
                .containsExactly(first.id(), second.id(), third.id());
    }

    @Test
    @DisplayName("Задача без подзадач не даёт прогресса и не падает (BR-SUB-8)")
    void taskWithoutSubtasksHasNoProgress() {
        electLeader();

        assertThat(subtaskService.progressFor(List.of(task())))
                .as("искать нечего — задачи в ответе нет, а ошибки тоже")
                .isEmpty();
    }

    @Test
    @DisplayName("Профиль показывает подзадачи исполнителя (BR-SUB-11)")
    void profileListsExecutingSubtasks() {
        User leader = electLeader();
        User executor = members.get(0);
        SubtaskResponse explicit = create(leader, "Петли", "Двадцать штук");
        subtaskService.assignExecutor(leader.getId(), taskId(), explicit.id(), executor.getId());
        SubtaskResponse implicit = create(leader, "Молоток", "Один штук");

        List<MyExecutingSubtaskResponse> executing =
                subtaskService.myExecutingSubtasks(executor.getId());

        assertThat(executing).extracting(MyExecutingSubtaskResponse::subtaskId)
                .containsExactly(explicit.id());
        assertThat(executing.get(0).taskId()).isEqualTo(taskId());
        assertThat(executing.get(0).taskTitle()).isEqualTo("Печать листовок");
        assertThat(executing.get(0).stage()).isEqualTo("В работе");

        assertThat(subtaskService.myExecutingSubtasks(leader.getId()))
                .as("подзадача без исполнителя исполняется лидером (BR-SUB-3)")
                .extracting(MyExecutingSubtaskResponse::subtaskId)
                .containsExactly(implicit.id());
    }

    @Test
    @DisplayName("Чужое сообщество не видит ни задачи, ни подзадачи (BR-PRIV-1)")
    void otherCommunityIsHidden() {
        User leader = electLeader();
        SubtaskResponse subtask = create(leader, "Петли", "Двадцать штук");
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);

        assertThatThrownBy(() -> subtaskService.tree(stranger.getId(), taskId()))
                .isInstanceOf(TaskNotFoundException.class);
        assertThatThrownBy(() -> subtaskService.card(stranger.getId(), taskId(), subtask.id()))
                .isInstanceOf(TaskNotFoundException.class);
    }

    @Test
    @DisplayName("Подзадача другой задачи по этому адресу не находится (BR-SUB-10)")
    void subtaskOfAnotherTaskIsNotFound() {
        User leader = electLeader();
        UUID otherTask = secondTask(leader);
        SubtaskResponse foreign = subtaskService.create(leader.getId(), otherTask,
                new CreateSubtaskRequest(null, "Чужая", "Описание", null));

        assertThatThrownBy(() -> subtaskService.card(
                leader.getId(), taskId(), foreign.id()))
                .isInstanceOf(SubtaskNotFoundException.class);
    }

    private UUID closeNow(User leader, SubtaskResponse subtask) {
        // Заявление делает тот, кто исполняет: без явного исполнителя — лидер.
        User executor = subtask.executorId() == null
                ? leader
                : memberById(subtask.executorId());
        subtaskService.claim(executor.getId(), taskId(), subtask.id());
        return subtask.id();
    }

    private User memberById(UUID id) {
        return members.stream()
                .filter(member -> member.getId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private SubtaskResponse create(User leader, String title, String description) {
        return subtaskService.create(leader.getId(), taskId(),
                new CreateSubtaskRequest(null, title, description, null));
    }

    /**
     * Вторая задача в том же сообществе: нужна, чтобы проверить адресацию
     * «подзадача принадлежит задаче из пути».
     */
    private UUID secondTask(User leader) {
        UUID secondProposal = proposalService.create(leader.getId(),
                new CreateProposalRequest("Вторая тема", "Описание", 5000L)).id();
        legitimacyService.nominate(leader.getId(), secondProposal, 4000L);
        legitimacyService.delegate(members.get(0).getId(), secondProposal, leader.getId());
        legitimacyService.delegate(members.get(1).getId(), secondProposal, leader.getId());
        proposalService.vote(members.get(0).getId(), secondProposal, true);
        proposalService.vote(members.get(1).getId(), secondProposal, true);
        return taskRepository.findByProposalId(secondProposal).orElseThrow().getId();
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

    private void closeTask() {
        User leader = mandateRepository.findActive(task()).orElseThrow().getLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);
    }

    private Task task() {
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
        expenseRepository.deleteAll();
        attachmentRepository.deleteAll();
        reportCommentRepository.deleteAll();
        reportRepository.deleteAll();
        // Подзадачи удаляем одним оператором: у дерева самоссылочный ключ с
        // каскадом, и построчное удаление «родитель → ребёнок» дало бы
        // «строку уже удалили» — база успевает убрать ребёнка раньше.
        subtaskRepository.deleteAllInBatch();
        closureVoteRepository.deleteAll();
        reputationRepository.deleteAll();
        mandateRepository.deleteAll();
        candidateRepository.deleteAll();
        eventRepository.deleteAll();
        taskRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
