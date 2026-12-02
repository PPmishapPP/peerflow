package ru.peerflow.subtask.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MemberNotFoundException;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.subtask.domain.Subtask;
import ru.peerflow.subtask.domain.SubtaskStage;
import ru.peerflow.subtask.domain.SubtaskTree;
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.subtask.repo.SubtaskRepository.SubtaskStageCount;
import ru.peerflow.subtask.web.dto.CreateSubtaskRequest;
import ru.peerflow.subtask.web.dto.MyExecutingSubtaskResponse;
import ru.peerflow.subtask.web.dto.SubtaskResponse;
import ru.peerflow.subtask.web.dto.SubtaskTreeResponse;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Подзадачи: создание, исполнитель, заявление о готовности, подтверждение
 * закрытия и дерево ({@code BR-SUB-1} – {@code BR-SUB-11}).
 *
 * <p>Правила «кто вправе» спрашивает {@link SubtaskAccess}, заморозку ветки —
 * корневая задача. Сервис не хранит собственных копий этих правил: иначе через
 * месяц «можно отчёт» и «можно закрыть» отвечали бы по-разному.
 *
 * <p>Заморозка проверяется по корню, а не каскадом записей
 * ({@code design.md}, решение 6): закрытая задача запрещает действия над всем
 * деревом, но стадии подзадач не переписывает — при «не выполнено» задачу
 * возвращают в работу, и восстанавливать прежние стадии пришлось бы по
 * истории.
 */
@Service
@RequiredArgsConstructor
public class SubtaskService {

    private final SubtaskRepository subtaskRepository;
    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final SubtaskAccess access;
    private final Clock clock;

    /**
     * Дерево подзадач задачи плоским списком с глубиной ({@code BR-SUB-8}).
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @return подзадачи в порядке обхода и признак «можно декомпозировать»
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     */
    @Transactional
    public SubtaskTreeResponse tree(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        LeaderMandate leader = access.leaderOf(task).orElse(null);
        boolean canDecompose = canDecompose(task, leader, member);

        List<SubtaskResponse> responses = new ArrayList<>();
        for (SubtaskTree.Node node : treeOf(task)) {
            responses.add(response(node, leader, member, canDecompose));
        }
        return new SubtaskTreeResponse(task.getId(), responses, canDecompose);
    }

    /**
     * Карточка подзадачи ({@code BR-SUB-3}, {@code BR-SUB-5}).
     *
     * @param memberId  аккаунт из токена
     * @param taskId    задача
     * @param subtaskId подзадача
     * @return подзадача глазами клиента
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws SubtaskNotFoundException    если подзадачи нет в этой задаче
     */
    @Transactional
    public SubtaskResponse card(UUID memberId, UUID taskId, UUID subtaskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        LeaderMandate leader = access.leaderOf(task).orElse(null);

        List<SubtaskTree.Node> nodes = treeOf(task);
        for (SubtaskTree.Node node : nodes) {
            if (Objects.equals(node.subtask().getId(), subtaskId)) {
                return response(node, leader, member, canDecompose(task, leader, member));
            }
        }
        throw new SubtaskNotFoundException(subtaskId);
    }

    /**
     * Создаёт подзадачу ({@code BR-SUB-1}, {@code BR-SUB-2}).
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @param request  заголовок, описание, родитель и исполнитель
     * @return созданная подзадача
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws ru.peerflow.legitimacy.service.NotLeaderException если создаёт не лидер
     * @throws IllegalStateException       если задача закрыта
     * @throws IllegalArgumentException    если поля пусты или исполнитель не член
     */
    @Transactional
    public SubtaskResponse create(UUID memberId, UUID taskId, CreateSubtaskRequest request) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        requireWorkingTask(task, "создавать подзадачу можно только в задаче в работе");
        LeaderMandate leader = access.leaderOf(task).orElse(null);
        access.requireTaskLeader(task, member);

        Subtask parent = null;
        if (request.parentId() != null && !request.parentId().isBlank()) {
            parent = loadSubtask(task, parseId(request.parentId(), "родительская подзадача"));
        }

        User executor = null;
        if (request.executorId() != null && !request.executorId().isBlank()) {
            executor = loadAssignableMember(member, parseId(request.executorId(), "исполнитель"));
        }

        Subtask saved = subtaskRepository.save(Subtask.create(
                task, parent, request.title(), request.description(),
                executor, clock.instant()));

        return response(new SubtaskTree.Node(saved, depthOf(saved)), leader, member,
                canDecompose(task, leader, member));
    }

    /**
     * Назначает или снимает исполнителя ({@code BR-SUB-2}).
     *
     * @param memberId  аккаунт из токена
     * @param taskId    задача
     * @param subtaskId подзадача
     * @param executorId новый исполнитель; {@code null} — снять назначение
     * @return подзадача после изменения
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws SubtaskNotFoundException    если подзадачи нет в этой задаче
     * @throws ru.peerflow.legitimacy.service.NotLeaderException если меняет не лидер
     * @throws IllegalStateException       если задача закрыта
     * @throws IllegalArgumentException    если назначаемый не действующий член
     */
    @Transactional
    public SubtaskResponse assignExecutor(UUID memberId, UUID taskId, UUID subtaskId,
                                          UUID executorId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        requireWorkingTask(task, "менять исполнителя можно только в задаче в работе");
        LeaderMandate leader = access.leaderOf(task).orElse(null);
        access.requireTaskLeader(task, member);

        Subtask subtask = loadSubtask(task, subtaskId);
        User executor = executorId == null
                ? null
                : loadAssignableMember(member, executorId);
        subtask.assignExecutor(executor);

        return response(new SubtaskTree.Node(subtask, depthOf(subtask)), leader, member,
                canDecompose(task, leader, member));
    }

    /**
     * Исполнитель заявляет готовность ({@code BR-SUB-5}).
     *
     * @param memberId  аккаунт из токена
     * @param taskId    задача
     * @param subtaskId подзадача
     * @return подзадача в стадии «на проверке»
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws SubtaskNotFoundException    если подзадачи нет в этой задаче
     * @throws ru.peerflow.legitimacy.service.NotLeaderException если заявляет не ведущий
     * @throws IllegalStateException       если задача закрыта или подзадача не в работе
     */
    @Transactional
    public SubtaskResponse claim(UUID memberId, UUID taskId, UUID subtaskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        requireWorkingTask(task, "заявить готовность можно только в задаче в работе");
        LeaderMandate leader = access.leaderOf(task).orElse(null);

        Subtask subtask = loadSubtask(task, subtaskId);
        access.requireExecutor(subtask, member, leader);
        subtask.claim(clock.instant());

        return response(new SubtaskTree.Node(subtask, depthOf(subtask)), leader, member,
                canDecompose(task, leader, member));
    }

    /**
     * Лидер подтверждает закрытие подзадачи ({@code BR-SUB-5}).
     *
     * @param memberId  аккаунт из токена
     * @param taskId    задача
     * @param subtaskId подзадача
     * @return подзадача в стадии «закрыта»
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws SubtaskNotFoundException    если подзадачи нет в этой задаче
     * @throws ru.peerflow.legitimacy.service.NotLeaderException если закрывает не лидер
     * @throws IllegalStateException       если задача закрыта или подзадача не на проверке
     */
    @Transactional
    public SubtaskResponse close(UUID memberId, UUID taskId, UUID subtaskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        requireWorkingTask(task, "подтвердить закрытие можно только в задаче в работе");
        LeaderMandate leader = access.leaderOf(task).orElse(null);
        access.requireTaskLeader(task, member);

        Subtask subtask = loadSubtask(task, subtaskId);
        // BR-SUB-7: закрытие подзадачи не даёт репутации и не трогает мандат.
        // Здесь только стадия — больше ничего происходить не должно.
        subtask.confirmClose(clock.instant());

        return response(new SubtaskTree.Node(subtask, depthOf(subtask)), leader, member,
                canDecompose(task, leader, member));
    }

    /**
     * Лидер возвращает подзадачу в работу ({@code BR-SUB-5}).
     *
     * @param memberId  аккаунт из токена
     * @param taskId    задача
     * @param subtaskId подзадача
     * @return подзадача снова в работе
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws SubtaskNotFoundException    если подзадачи нет в этой задаче
     * @throws ru.peerflow.legitimacy.service.NotLeaderException если возвращает не лидер
     * @throws IllegalStateException       если задача закрыта или подзадача не на проверке
     */
    @Transactional
    public SubtaskResponse reopen(UUID memberId, UUID taskId, UUID subtaskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        requireWorkingTask(task, "вернуть в работу можно только в задаче в работе");
        LeaderMandate leader = access.leaderOf(task).orElse(null);
        access.requireTaskLeader(task, member);

        Subtask subtask = loadSubtask(task, subtaskId);
        subtask.returnToWork(clock.instant());

        return response(new SubtaskTree.Node(subtask, depthOf(subtask)), leader, member,
                canDecompose(task, leader, member));
    }

    /**
     * Прогресс ветки по списку задач — одним запросом ({@code BR-SUB-8},
     * {@code design.md}, решение 9).
     *
     * <p>Подзапрос в JPQL на каждую строку списка дал бы N+1; здесь один
     * {@code group by task_id, stage} на весь список, а результат
     * раскладывается в map.
     *
     * @param tasks задачи списка
     * @return прогресс по каждой задаче, у которой есть подзадачи
     */
    @Transactional(readOnly = true)
    public Map<UUID, Progress> progressFor(Collection<Task> tasks) {
        if (tasks.isEmpty()) {
            return Map.of();
        }
        List<UUID> taskIds = tasks.stream().map(Task::getId).toList();
        Map<UUID, Progress> progress = new HashMap<>();
        for (SubtaskStageCount count : subtaskRepository.countByStage(taskIds)) {
            progress.merge(
                    count.getTaskId(),
                    new Progress(
                            count.getStage() == SubtaskStage.CLOSED ? 0 : count.getTotal(),
                            count.getStage() == SubtaskStage.CLOSED ? count.getTotal() : 0),
                    Progress::plus);
        }
        return progress;
    }

    /**
     * Подзадачи, которые человек исполняет ({@code BR-SUB-11}).
     *
     * @param memberId аккаунт из токена
     * @return подзадачи с задачей и стадией; возможно пусто
     * @throws MembershipRequiredException если аккаунт не действующий член
     */
    @Transactional
    public List<MyExecutingSubtaskResponse> myExecutingSubtasks(UUID memberId) {
        User member = loadActiveMember(memberId);
        List<MyExecutingSubtaskResponse> executing = new ArrayList<>();
        for (Subtask subtask : subtaskRepository.findExecutedBy(member.getId())) {
            executing.add(new MyExecutingSubtaskResponse(
                    subtask.getId(),
                    subtask.getTask().getId(),
                    subtask.getTask().getProposal().getTitle(),
                    subtask.getTitle(),
                    subtask.getStage().label()));
        }
        return executing;
    }

    private List<SubtaskTree.Node> treeOf(Task task) {
        return SubtaskTree.order(subtaskRepository.findAllForTask(task));
    }

    private SubtaskResponse response(SubtaskTree.Node node, LeaderMandate leader,
                                     User member, boolean canDecompose) {
        Subtask subtask = node.subtask();
        boolean working = subtask.getTask().getStage() == TaskStage.IN_WORK;
        User executor = access.currentExecutor(subtask, leader).orElse(null);
        User taskLeader = leader == null ? null : leader.getLeader();

        boolean isExecutor = access.isExecutor(subtask, member, leader);
        boolean isLeader = access.isTaskLeader(member, leader);
        boolean canReport = working && access.isLead(subtask, member, leader);

        return new SubtaskResponse(
                subtask.getId(),
                subtask.getTask().getId(),
                subtask.getParent() == null ? null : subtask.getParent().getId(),
                node.depth(),
                subtask.getTitle(),
                subtask.getDescription(),
                subtask.getStage(),
                subtask.getStage().label(),
                executor == null ? null : executor.getId(),
                executor == null ? null : executor.getDisplayName(),
                executor != null && executor.hasAvatar(),
                subtask.executor().isPresent(),
                taskLeader == null ? null : taskLeader.getId(),
                taskLeader == null ? null : taskLeader.getDisplayName(),
                taskLeader != null && taskLeader.hasAvatar(),
                subtask.getCreatedAt(),
                subtask.getClaimedAt(),
                subtask.getClosedAt(),
                canReport,
                // BR-SUB-5: заявляет только исполнитель и только у подзадачи в
                // работе. Повторное заявление на проверке — не новое действие.
                working && isExecutor && subtask.getStage() == SubtaskStage.IN_WORK,
                working && isLeader && subtask.getStage() == SubtaskStage.ON_REVIEW,
                working && isLeader && subtask.getStage() == SubtaskStage.ON_REVIEW,
                working && isLeader,
                canDecompose,
                // BR-SUB-9: закрытая задача замораживает всю ветку. Клиент по
                // этому признаку переводит отчёты и комментарии в режим чтения —
                // иначе он выводил бы «заморожено» из стадии задачи, которой у
                // карточки подзадачи нет.
                !working);
    }

    private boolean canDecompose(Task task, LeaderMandate leader, User member) {
        return task.getStage() == TaskStage.IN_WORK
                && access.isTaskLeader(member, leader);
    }

    /**
     * Глубина подзадачи — для ответа на действие.
     *
     * <p>Отдельным запросом дерево не читается: карточка после действия всё
     * равно читается заново, а глубина считается по предкам строки.
     */
    private int depthOf(Subtask subtask) {
        int depth = 0;
        Subtask current = subtask.getParent();
        while (current != null && depth < 1000) {
            depth++;
            current = current.getParent();
        }
        return depth;
    }

    /**
     * Задача в работе или отказ ({@code BR-SUB-9}).
     *
     * <p>Проверка идёт по корню: каждая подзадача знает свою задачу
     * независимо от глубины, поэтому обход дерева не нужен.
     */
    private void requireWorkingTask(Task task, String action) {
        task.requireWorkOpen(action);
    }

    private Subtask loadSubtask(Task task, UUID subtaskId) {
        Objects.requireNonNull(subtaskId, "подзадача обязательна");
        return subtaskRepository.findByIdWithTask(subtaskId)
                .filter(found -> Objects.equals(found.getTask().getId(), task.getId()))
                .orElseThrow(() -> new SubtaskNotFoundException(subtaskId));
    }

    private User loadAssignableMember(User viewer, UUID executorId) {
        Objects.requireNonNull(executorId, "исполнитель обязателен");
        return userRepository.findById(executorId)
                .filter(candidate -> candidate.isActiveMember()
                        && Objects.equals(candidate.getCommunity(), viewer.getCommunity()))
                .orElseThrow(() -> new MemberNotFoundException(executorId));
    }

    private UUID parseId(String value, String what) {
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("некорректный идентификатор: " + what);
        }
    }

    private Task loadTask(User member, UUID taskId) {
        Objects.requireNonNull(taskId, "задача обязательна");
        return taskRepository.findByIdWithProposal(taskId)
                .filter(task -> Objects.equals(task.getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new TaskNotFoundException(taskId));
    }

    private User loadActiveMember(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountNotFoundException(userId));
        if (!user.isActiveMember()) {
            throw new MembershipRequiredException(
                    "действие доступно только действующему члену сообщества");
        }
        return user;
    }

    /**
     * Прогресс ветки строки задачи ({@code BR-SUB-8}).
     *
     * @param open   сколько подзадач открыто
     * @param closed сколько закрыто
     */
    public record Progress(long open, long closed) {

        /** Пустой прогресс: подзадач у задачи нет. */
        public static final Progress EMPTY = new Progress(0, 0);

        /**
         * Складывает два счётчика — по одной строке на стадию.
         *
         * @param other другая часть прогресса
         * @return сумма
         */
        public Progress plus(Progress other) {
            return new Progress(open + other.open, closed + other.closed);
        }
    }
}
