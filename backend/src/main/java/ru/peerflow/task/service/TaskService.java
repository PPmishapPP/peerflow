package ru.peerflow.task.service;

import java.util.ArrayList;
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
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.legitimacy.web.dto.MyLeaderTaskResponse;
import ru.peerflow.standing.service.StandingWorkService;
import ru.peerflow.subtask.service.SubtaskService;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.web.dto.TaskResponse;

/**
 * Карточка задачи ({@code BR-TASK-2}, {@code BR-TASK-3}, {@code BR-TASK-5}).
 *
 * <p>Сервис отвечает на один вопрос: «что человек видит, открыв задачу». Правила
 * при этом не дублируются — их применяют {@link LegitimacyService} и
 * {@link ClosureService} в момент чтения, как и закрытие голосования по
 * предложению. Иначе задача показывалась бы с лидером, которого уже нет, или с
 * закрытием, которое уже состоялось.
 *
 * <p>Порядок важен. Сначала легитимность: обгон и конец поддержки меняют
 * лидера и бюджет задачи. Потом закрытие: голосование «выполнено / не
 * выполнено» могло истечь и закрыть задачу. Обратный порядок закрыл бы задачу
 * по голосам лидера, которого уже обошли.
 *
 * <p>Список задач живёт здесь же, а не в {@code ProposalService}: раздел
 * «Задачи» — отдельная страница со своей сортировкой ({@code BR-RANK-5},
 * {@code design.md}, решение 8), и правило сверки у него то же, что у карточки.
 */
@Service
@RequiredArgsConstructor
public class TaskService {

    private final TaskRepository taskRepository;
    private final LeaderMandateRepository mandateRepository;
    private final LegitimacyService legitimacyService;
    private final ClosureService closureService;
    private final StandingWorkService standingWorkService;
    private final UserRepository userRepository;
    private final SubtaskService subtaskService;
    private final ru.peerflow.proposal.service.ProposalFormatService formatService;

    /**
     * Карточка задачи глазами члена сообщества ({@code BR-TASK-3},
     * {@code BR-TASK-5}).
     *
     * <p>Закрытая задача читается: отчёты, комментарии и итог остаются
     * доступными, меняется только возможность действовать
     * ({@code BR-TASK-5}). Правила мандата к закрытой задаче не применяются —
     * иначе она «ожила» бы при первом открытии.
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @return карточка задачи
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     */
    @Transactional
    public TaskResponse get(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        reconcile(task);
        return card(task, member);
    }

    /**
     * Список задач в работе ({@code BR-RANK-4}, {@code BR-RANK-5}).
     *
     * <p>Закрытые задачи в раздел не попадают: они остаются доступны по
     * прямому адресу. Прогресс ветки считается одним агрегатным запросом на
     * весь список ({@code design.md}, решение 9).
     *
     * @param memberId аккаунт из токена
     * @param sort     сортировка задач
     * @return задачи в порядке, посчитанном сервером
     * @throws MembershipRequiredException если аккаунт не действующий член
     */
    @Transactional
    public List<TaskResponse> list(UUID memberId, TaskSort sort) {
        User member = loadActiveMember(memberId);
        List<Task> tasks = new ArrayList<>(taskRepository.findAllForCommunity(
                member.getCommunity(), List.of(TaskStage.IN_WORK)));
        tasks.forEach(this::reconcile);

        Map<UUID, SubtaskService.Progress> progress = subtaskService.progressFor(tasks);
        return tasks.stream()
                .sorted(sort.comparator())
                .map(task -> card(task,
                        progress.getOrDefault(task.getId(), SubtaskService.Progress.EMPTY),
                        member, false))
                .toList();
    }

    /**
     * Применяет правила лидерства и закрытия к задаче ({@code BR-LEADER-9},
     * {@code BR-LEADER-10}, {@code BR-LIFE-9}).
     *
     * <p>Публично, потому что список задач делает то же самое одним проходом и
     * не должен повторять порядок вызовов.
     *
     * @param task задача
     */
    @Transactional
    public void reconcile(Task task) {
        legitimacyService.reconcile(task);
        if (task.isStanding()) {
            // BR-WORK-4 – BR-WORK-7: у постоянной работы нет голосования
            // «выполнено / не выполнено», зато есть оплата прошедших суток,
            // разбор претензии, уход держателя и срок.
            standingWorkService.reconcile(task);
            return;
        }
        if (task.isClosureOpen()) {
            closureService.reconcile(task);
        }
    }

    /**
     * Карточка задачи без обращения к базе за доступом.
     *
     * <p>Нужна списку: он уже прочитал задачи сообщества и применяет правила
     * одним проходом, поэтому повторная проверка доступа на каждую строку была
     * бы лишним запросом.
     *
     * @param task   задача
     * @param viewer тот, кто смотрит
     * @return карточка задачи
     */
    @Transactional(readOnly = true)
    public TaskResponse card(Task task, User viewer) {
        Map<UUID, SubtaskService.Progress> progress =
                subtaskService.progressFor(List.of(task));
        return card(task,
                progress.getOrDefault(task.getId(), SubtaskService.Progress.EMPTY),
                viewer);
    }

    /**
     * Карточка задачи с уже посчитанным прогрессом ветки.
     *
     * @param task     задача
     * @param progress сколько подзадач открыто и закрыто
     * @param viewer   тот, кто смотрит
     * @return карточка задачи
     */
    @Transactional(readOnly = true)
    public TaskResponse card(Task task, SubtaskService.Progress progress, User viewer) {
        return card(task, progress, viewer, true);
    }

    /**
     * Карточка задачи с выбором, нужно ли оформление описания.
     *
     * <p>{@code BR-FORMAT-4}: карточке нужны картинки и опросы, строке списка —
     * нет. Список иначе тянул бы их на каждую задачу (N+1), а рисует он только
     * заголовок.
     *
     * @param task       задача
     * @param progress   сколько подзадач открыто и закрыто
     * @param viewer     тот, кто смотрит
     * @param withFormat читать ли изображения и опросы описания
     * @return карточка задачи
     */
    @Transactional(readOnly = true)
    public TaskResponse card(Task task, SubtaskService.Progress progress, User viewer,
                             boolean withFormat) {
        LeaderMandate mandate = mandateRepository.findActive(task).orElse(null);
        boolean leader = mandate != null && Objects.equals(mandate.getLeader(), viewer);
        boolean working = task.getStage() == TaskStage.IN_WORK;

        return new TaskResponse(
                task.getId(),
                task.getProposal().getId(),
                task.getProposal().getTitle(),
                task.getProposal().getDescription(),
                task.kind(),
                task.getEndReason(),
                task.ceiling(),
                task.getTaskBudget(),
                task.getStage(),
                mandate == null ? null : mandate.getLeader().getId(),
                mandate == null ? null : mandate.getLeader().getDisplayName(),
                mandate != null && mandate.getLeader().hasAvatar(),
                task.getCreatedAt(),
                task.getDecidedAt(),
                // BR-LIFE-8: у постоянной работы закрытия не бывает, и признак
                // «голосование идёт» для неё всегда ложь (BR-TASK-3).
                task.isClosureOpen(),
                // BR-TASK-3: кнопки отчёта и закрытия видит только действующий
                // лидер. Решает сервер, а не клиент: у клиента нет данных о
                // мандате, и правило разъехалось бы между экранами.
                leader,
                progress.open(),
                progress.closed(),
                // BR-SUB-1: декомпозиция доступна только действующему лидеру и
                // только в задаче в работе (BR-SUB-9).
                leader && working,
                // У разовой работы блока нет вовсе: клиенту не нужно угадывать,
                // какие из нулей означают «не применимо» (BR-WEB-5).
                task.isStanding() ? standingWorkService.stateOf(task, viewer) : null,
                // BR-FORMAT-4, BR-POLL-6: карточка задачи показывает то же
                // описание, что и предложение, поэтому оформление берётся из
                // того же места.
                withFormat
                        ? formatService.images(task.getProposal().getId())
                        : java.util.List.of(),
                // BR-POLL-5: у задачи обсуждение уже закончилось — решение
                // принято. Итоги опроса читаются, ответить больше нельзя, и
                // решает это сервер, а не клиент.
                withFormat
                        ? formatService.polls(task.getProposal().getId(), viewer, false)
                        : java.util.List.of());
    }

    /**
     * Задачи, где у человека сейчас действует мандат лидера
     * ({@code BR-LEADER-12}).
     *
     * <p>Сверка идёт здесь же, а не в вызывающем коде: легитимность, смена
     * лидера и конец поддержки — правила задачи, и владелец этих правил —
     * этот сервис. Профиль читает задачи, предложения и голоса в одном
     * ответе, и если бы он сам решал, что и в каком порядке пересчитывать,
     * порядок разъехался бы с карточкой задачи.
     *
     * <p>Порядок ровно тот же, что в {@link #get}: сначала легитимность, потом
     * закрытие. Обратный порядок закрыл бы задачу по голосам лидера, которого
     * уже обошли.
     *
     * <p>Стадия перепроверяется после сверки: задача, закрытая в этом запросе,
     * лидера уже не имеет права показывать — мандат завершается вместе с ней
     * ({@code BR-LIFE-9}).
     *
     * @param memberId аккаунт из токена
     * @return задачи под мандатом этого человека, возможно пустой список
     * @throws MembershipRequiredException если аккаунт не действующий член
     */
    @Transactional
    public List<MyLeaderTaskResponse> myLeaderTasks(UUID memberId) {
        User member = loadActiveMember(memberId);
        List<Task> tasks = new ArrayList<>(taskRepository.findAllForCommunity(
                member.getCommunity(), List.of(TaskStage.IN_WORK)));

        tasks.forEach(this::reconcile);

        List<MyLeaderTaskResponse> leaderTasks = new ArrayList<>();
        // BR-LEADER-12: спрашиваем про действующие мандаты одним запросом.
        // Задачи, где человек лидером не был, в ответ не попадают: искать
        // историю здесь незачем — профиль отвечает на «где я лидер сейчас».
        for (LeaderMandate mandate : mandateRepository.findActiveFor(tasks)) {
            if (!Objects.equals(mandate.getLeader().getId(), memberId)) {
                continue;
            }
            Task task = mandate.getTask();
            if (task.getStage() != TaskStage.IN_WORK) {
                continue;
            }
            leaderTasks.add(new MyLeaderTaskResponse(
                    task.getId(),
                    task.getProposal().getId(),
                    task.getProposal().getTitle(),
                    task.getStage().label(),
                    task.isClosureOpen(),
                    // BR-LEGIT-4: поддержка считается по журналу доверия
                    // предложения — задача и предложение делят одну единицу
                    // состояния.
                    legitimacyService.supporters(task.getProposal(), memberId),
                    task.getTaskBudget(),
                    mandate.getStartedAt()));
        }
        return leaderTasks;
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
}
