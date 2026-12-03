package ru.peerflow.report.service;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.config.PeerflowThresholds;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.service.NotLeaderException;
import ru.peerflow.realtime.EventPublisher;
import ru.peerflow.realtime.EventType;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.report.domain.Attachment;
import ru.peerflow.report.domain.BudgetExpense;
import ru.peerflow.report.domain.BudgetMonth;
import ru.peerflow.report.domain.Report;
import ru.peerflow.report.domain.ReportAuthorRole;
import ru.peerflow.report.domain.ReportComment;
import ru.peerflow.report.domain.ReportCommentReaction;
import ru.peerflow.report.domain.ReportReaction;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.report.web.dto.AttachmentResponse;
import ru.peerflow.report.web.dto.BudgetExpenseResponse;
import ru.peerflow.report.web.dto.CommentRequest;
import ru.peerflow.report.web.dto.ReportCommentResponse;
import ru.peerflow.report.web.dto.ReportEntry;
import ru.peerflow.report.web.dto.ReportResponse;
import ru.peerflow.report.web.dto.SubtaskReportResponse;
import ru.peerflow.report.web.mapper.ReportMapper;
import ru.peerflow.subtask.domain.Subtask;
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.subtask.service.SubtaskAccess;
import ru.peerflow.subtask.service.SubtaskNotFoundException;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Отчёты лидера и исполнителя, комментарии к ним и траты бюджета задачи
 * ({@code BR-LIFE-7}, {@code BR-SUB-4}, {@code BR-REPORT-1},
 * {@code BR-REPORT-2}, {@code BR-BUDGET-4}).
 *
 * <p>Отчёт — самостоятельная запись под задачей или подзадачей, а не сообщение
 * обсуждения ({@code BR-LIFE-7}): только так сообщество отличает исполнителя от
 * комментатора. Текст и файлы одного отчёта сохраняются одной транзакцией:
 * человек отправляет отчёт один раз, а не «сначала текст, потом файл».
 *
 * <p>Владельцев у отчёта два и ровно один за раз
 * ({@code design.md}, решение 2). Поэтому запросы идут парами — задача и
 * подзадача, — а корень для бюджета, сообщества и заморозки даёт
 * {@link Report#ownerTask()}.
 *
 * <p>Право писать отчёт спрашивает не «лидер ли это», а «ведущий ли это»
 * ({@code design.md}, решение 3): под задачей ведущий — действующий лидер, под
 * подзадачей — её исполнитель или действующий лидер задачи. Это правило живёт в
 * {@link SubtaskAccess}, чтобы «можно отчёт» и «можно ответ на комментарий» не
 * разъехались.
 *
 * <p>Читать отчёты может любой член сообщества — они и нужны сообществу для
 * решения «выполнено / нет» ({@code BR-LIFE-9}).
 *
 * <p>Траты бюджета пишет только лидер задачи ({@code BR-BUDGET-4},
 * {@code BR-SUB-6}): у подзадачи своего бюджета нет, и исполнитель через неё
 * бюджетом не распоряжается. Сумма всех трат действующего мандата не может
 * превысить бюджет: в MVP деньги виртуальны ({@code BR-BUDGET-1}), но учёт
 * обязан сходиться, иначе «остаток» перестал бы быть числом.
 *
 * <p>Закрытая задача только читается ({@code BR-TASK-5}, {@code BR-SUB-9}):
 * новые отчёты, комментарии, метки и траты не принимаются ни в задачу, ни в её
 * подзадачи.
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    private final ReportRepository reportRepository;
    private final ReportCommentRepository commentRepository;
    private final AttachmentRepository attachmentRepository;
    private final BudgetExpenseRepository expenseRepository;
    private final TaskRepository taskRepository;
    private final SubtaskRepository subtaskRepository;
    private final UserRepository userRepository;
    private final LeaderMandateRepository mandateRepository;
    private final SubtaskAccess access;
    private final ReportStorage storage;
    private final EventPublisher events;
    private final PeerflowThresholds thresholds;
    private final Clock clock;
    private final ReportMapper reportMapper;

    /**
     * Публикует отчёт под задачей: текст, файл или оба ({@code BR-LIFE-7}).
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @param text     текст отчёта; может быть пустым, если есть файл
     * @param file     приложенный файл; может отсутствовать
     * @return состояние отчётов задачи после публикации
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws NotLeaderException          если отчёт публикует не лидер
     * @throws IllegalStateException       если задача закрыта
     * @throws IllegalArgumentException    если нет ни текста, ни файла либо
     *                                     файл не принят
     * @throws IOException                 если файл не удалось сохранить
     */
    @Transactional
    public ReportResponse post(UUID memberId, UUID taskId, String text,
                               MultipartFile file) throws IOException {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        requireLeader(task, member);

        requireContent(text, file);
        Report report = save(Report.create(
                task, member, textOrEmpty(text), ReportAuthorRole.LEADER, clock.instant()), text, file, member);

        events.publishTaskAfterCommit(
                task.getCommunity(), EventType.REPORT_POSTED, task.getId());

        return reportOf(task, member);
    }

    /**
     * Публикует отчёт под подзадачей ({@code BR-SUB-4}).
     *
     * <p>Писать может исполнитель подзадачи или действующий лидер задачи.
     * Исполнитель получает в отчёте роль {@code EXECUTOR}, лидер — {@code LEADER},
     * чтобы клиент показывал автора отличимо. Роль фиксируется в момент
     * публикации: после смены лидера старый отчёт не должен «переписаться».
     *
     * @param memberId  аккаунт из токена
     * @param taskId    задача
     * @param subtaskId подзадача
     * @param text      текст отчёта; может быть пустым, если есть файл
     * @param file      приложенный файл; может отсутствовать
     * @return состояние отчётов подзадачи после публикации
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws SubtaskNotFoundException    если подзадачи нет в этой задаче
     * @throws NotLeaderException          если отчёт публикует не ведущий
     * @throws IllegalStateException       если задача закрыта
     * @throws IllegalArgumentException    если нет ни текста, ни файла
     * @throws IOException                 если файл не удалось сохранить
     */
    @Transactional
    public SubtaskReportResponse postToSubtask(UUID memberId, UUID taskId, UUID subtaskId,
                                               String text, MultipartFile file) throws IOException {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        task.requireWorkOpen("отчёт по подзадаче доступен только задаче в работе");
        LeaderMandate leader = access.leaderOf(task).orElse(null);
        Subtask subtask = loadSubtask(task, subtaskId);
        access.requireLead(subtask, member, leader);

        requireContent(text, file);
        ReportAuthorRole role = access.isTaskLeader(member, leader)
                ? ReportAuthorRole.LEADER
                : ReportAuthorRole.EXECUTOR;
        Report report = save(Report.create(
                subtask, member, textOrEmpty(text), role, clock.instant()), text, file, member);

        events.publishTaskAfterCommit(
                task.getCommunity(), EventType.REPORT_POSTED, task.getId());

        return subtaskReportOf(subtask, member);
    }

    /**
     * Отчёты и траты задачи ({@code BR-LIFE-7}, {@code BR-BUDGET-4}).
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @return отчёты, журнал трат и остаток
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     */
    @Transactional(readOnly = true)
    public ReportResponse report(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        return reportOf(loadTask(member, taskId), member);
    }

    /**
     * Отчёты подзадачи ({@code BR-SUB-4}).
     *
     * <p>Бюджета и трат в ответе нет: у подзадачи их не бывает
     * ({@code BR-SUB-6}). Бюджет задачи человек видит на её странице.
     *
     * @param memberId  аккаунт из токена
     * @param taskId    задача
     * @param subtaskId подзадача
     * @return отчёты подзадачи глазами клиента
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws SubtaskNotFoundException    если подзадачи нет в этой задаче
     */
    @Transactional(readOnly = true)
    public SubtaskReportResponse subtaskReport(UUID memberId, UUID taskId, UUID subtaskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        return subtaskReportOf(loadSubtask(task, subtaskId), member);
    }

    /**
     * Записывает трату бюджета ({@code BR-BUDGET-4}, {@code BR-BUDGET-13}).
     *
     * <p>У разовой работы лимит — остаток цены лидера в рамках мандата; у
     * постоянной — остаток текущего календарного месяца по {@code BR-BUDGET-14}.
     * Месячный остаток считается по тратам всей работы за месяц, чей бы мандат
     * их ни записал: бюджет выделен работе, а не держателю, и после смены
     * держателя сумма не удваивается.
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @param amount   сколько потрачено; больше нуля
     * @param note     на что; может отсутствовать
     * @return состояние отчётов задачи после записи
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws TaskNotFoundException       если задачи нет в этом сообществе
     * @throws NotLeaderException          если тратит не лидер
     * @throws IllegalStateException       если задача закрыта
     * @throws IllegalArgumentException    если сумма не положительна или
     *                                     больше остатка, либо бюджета нет
     */
    @Transactional
    public ReportResponse spend(UUID memberId, UUID taskId, long amount, String note) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        LeaderMandate mandate = requireLeader(task, member);

        Long budget = budgetOf(task);
        if (budget == null) {
            // BR-BUDGET-4, BR-BUDGET-12: работы без денег не тратят. Причина
            // видна человеку, а не молчаливое «ничего не произошло».
            throw new IllegalStateException(
                    "у работы нет денежного бюджета: тратить нечего");
        }

        long spent = spentOf(task, mandate);
        long remaining = budget - spent;
        if (amount > remaining) {
            // BR-BUDGET-4, BR-BUDGET-13: остаток — не бесконечный счёт. Трата
            // сверх него сделала бы «остаток» отрицательным и бессмысленным.
            throw new IllegalArgumentException(
                    "трата больше остатка бюджета: осталось " + remaining);
        }

        expenseRepository.save(
                BudgetExpense.of(task, mandate, member, amount, note, clock.instant()));
        return reportOf(task, member);
    }

    /**
     * Комментирует отчёт или отвечает на комментарий ({@code BR-REPORT-2},
     * {@code BR-DISC-8}).
     *
     * @param memberId аккаунт из токена
     * @param reportId отчёт
     * @param request  текст и, возможно, комментарий, на который отвечают
     * @return комментарии отчёта после добавления
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws ReportNotFoundException     если отчёта нет в этом сообществе
     * @throws IllegalStateException       если задача закрыта или отвечает не
     *                                     ведущий
     * @throws IllegalArgumentException    если текст пуст или ответ глубже
     *                                     одного уровня
     */
    @Transactional
    public List<ReportCommentResponse> comment(UUID memberId, UUID reportId,
                                               CommentRequest request) {
        User member = loadActiveMember(memberId);
        Report report = loadReport(member, reportId);
        Task task = report.ownerTask();
        task.requireWorkOpen("комментировать отчёт можно только в задаче в работе");

        ReportComment parent = loadParent(report, request.parentId());
        ReportComment comment = ReportComment.create(
                report, member, parent, request.body(), isLead(report, member),
                clock.instant());
        commentRepository.save(comment);

        events.publishTaskAfterCommit(
                task.getCommunity(), EventType.REPORT_POSTED, task.getId());

        return commentsOf(report, member);
    }

    /**
     * Ставит или меняет метку «по делу» на отчёте ({@code BR-REL-1},
     * {@code BR-REL-4}).
     *
     * <p>Метка отчёта — счётчик мнений и порядок не меняет
     * ({@code BR-REPORT-1}): поэтому ответ возвращает отчёт в прежнем месте.
     *
     * @param memberId аккаунт из токена
     * @param reportId отчёт
     * @param mark     вид метки
     * @return отчёт после метки
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws ReportNotFoundException     если отчёта нет в этом сообществе
     * @throws IllegalStateException       если задача закрыта или это свой отчёт
     */
    @Transactional
    public ReportEntry markReport(UUID memberId, UUID reportId, RelevanceMark mark) {
        User member = loadActiveMember(memberId);
        Report report = loadReport(member, reportId);
        report.ownerTask().requireWorkOpen("оценивать отчёт можно только в задаче в работе");
        report.react(member, mark);
        return entryOf(report, member, filesOf(List.of(report)));
    }

    /**
     * Ставит или меняет метку «по делу» на комментарии ({@code BR-REL-1},
     * {@code BR-REL-3}).
     *
     * @param memberId  аккаунт из токена
     * @param reportId  отчёт, под которым комментарий
     * @param commentId комментарий
     * @param mark      вид метки
     * @return комментарий после метки
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws CommentNotFoundException    если комментария нет в этом
     *                                     сообществе или под этим отчётом
     * @throws IllegalStateException       если задача закрыта или это свой
     *                                     комментарий
     */
    @Transactional
    public ReportCommentResponse markComment(UUID memberId, UUID reportId, UUID commentId,
                                             RelevanceMark mark) {
        User member = loadActiveMember(memberId);
        ReportComment comment = loadComment(member, reportId, commentId);
        comment.getReport().ownerTask()
                .requireWorkOpen("оценивать комментарий можно только в задаче в работе");
        comment.react(member, mark);
        return commentResponse(comment, member, clock.instant());
    }

    /**
     * Описание файла, если он доступен этому члену сообщества
     * ({@code BR-PRIV-1}).
     *
     * @param memberId     аккаунт из токена
     * @param attachmentId вложение
     * @return вложение и путь на диске
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws AttachmentNotFoundException если файла нет или он в чужом сообществе
     */
    @Transactional(readOnly = true)
    public AttachmentFile file(UUID memberId, UUID attachmentId) {
        User member = loadActiveMember(memberId);
        Attachment attachment = attachmentRepository.findById(attachmentId)
                .filter(found -> Objects.equals(
                        found.getReport().ownerTask().getCommunity(),
                        member.getCommunity()))
                .orElseThrow(() -> new AttachmentNotFoundException(attachmentId));
        return new AttachmentFile(attachment, storage.resolve(attachment.getPath()));
    }

    private ReportResponse reportOf(Task task, User viewer) {
        List<Report> reports = reportRepository.findAllForTask(task);
        Map<UUID, List<Attachment>> filesByReport = filesOf(reports);

        List<ReportEntry> entries = new ArrayList<>();
        for (Report report : reports) {
            entries.add(entryOf(report, viewer, filesByReport));
        }

        List<BudgetExpenseResponse> expenses = new ArrayList<>();
        for (BudgetExpense expense : expenseRepository.findAllForTask(task)) {
            expenses.add(reportMapper.toResponse(expense));
        }

        long spent = spentOf(task, mandateRepository.findActive(task).orElse(null));
        Long budget = budgetOf(task);
        boolean working = task.getStage() == TaskStage.IN_WORK;
        boolean leader = isLeader(task, viewer);
        return new ReportResponse(
                task.getId(),
                entries,
                expenses,
                budget,
                spent,
                // BR-BUDGET-4: остаток не бывает отрицательным, даже если
                // исторические данные противоречат этому правилу. Нет бюджета —
                // нет и остатка: ноль показывал бы «денег ровно на ноль».
                budget == null ? null : Math.max(0, budget - spent),
                // BR-LIFE-7: отчёт публикует действующий лидер в работе.
                working && leader,
                // BR-BUDGET-4: тратить может тот же лидер, но только если у
                // работы есть бюджет. У бесплатной работы кнопки траты нет.
                working && leader && budget != null);
    }

    private SubtaskReportResponse subtaskReportOf(Subtask subtask, User viewer) {
        List<Report> reports = reportRepository.findAllForSubtask(subtask);
        Map<UUID, List<Attachment>> filesByReport = filesOf(reports);

        List<ReportEntry> entries = new ArrayList<>();
        for (Report report : reports) {
            entries.add(entryOf(report, viewer, filesByReport));
        }

        Task task = subtask.getTask();
        return new SubtaskReportResponse(
                subtask.getId(),
                task.getId(),
                entries,
                task.getStage() == TaskStage.IN_WORK
                        && access.isLead(subtask, viewer,
                                access.leaderOf(task).orElse(null)),
                // BR-SUB-9: закрытая задача замораживает ветку целиком —
                // отчёты читаются, но комментарии и метки уже не принимаются.
                task.getStage() != TaskStage.IN_WORK);
    }

    /**
     * Файлы набора отчётов одним запросом — иначе по запросу на отчёт.
     */
    private Map<UUID, List<Attachment>> filesOf(List<Report> reports) {
        Map<UUID, List<Attachment>> byReport = new HashMap<>();
        if (reports.isEmpty()) {
            return byReport;
        }
        for (Attachment attachment : attachmentRepository.findAllForReports(reports)) {
            byReport
                    .computeIfAbsent(attachment.getReport().getId(), id -> new ArrayList<>())
                    .add(attachment);
        }
        return byReport;
    }

    private ReportEntry entryOf(Report report, User viewer,
                               Map<UUID, List<Attachment>> filesByReport) {
        List<AttachmentResponse> files = new ArrayList<>();
        for (Attachment attachment
                : filesByReport.getOrDefault(report.getId(), List.of())) {
            files.add(reportMapper.toResponse(attachment));
        }

        ReportReaction mine = report.reactionOf(viewer);
        return new ReportEntry(
                report.getId(),
                report.getAuthor().getId(),
                report.getAuthor().getDisplayName(),
                report.getAuthor().hasAvatar(),
                report.getBody(),
                report.getCreatedAt(),
                // BR-SUB-4: роль автора зафиксирована в момент публикации, а
                // не выводится из текущего мандата — иначе старый отчёт лидера
                // после обгона показывался бы отчётом исполнителя.
                report.getAuthorRole(),
                report.upCount(),
                report.downCount(),
                mine == null ? null : mine.getKind(),
                // BR-REL-1: свой отчёт оценивать нельзя, и кнопки должны быть
                // недоступны, а не отклонять нажатие после отправки.
                report.ownerTask().getStage() == TaskStage.IN_WORK
                        && !Objects.equals(report.getAuthor(), viewer),
                files,
                commentsOf(report, viewer));
    }

    /**
     * Комментарии отчёта: верхний уровень по значимости, ответ — одним уровнем
     * ниже ({@code BR-DISC-6}–{@code BR-DISC-8}).
     */
    private List<ReportCommentResponse> commentsOf(Report report, User viewer) {
        Instant now = clock.instant();
        Map<UUID, ReportComment> replies = new HashMap<>();
        List<ReportComment> roots = new ArrayList<>();
        for (ReportComment comment : report.getComments()) {
            if (comment.getParent() == null) {
                roots.add(comment);
            } else {
                // Ответ ровно один: если данные всё же содержат второй, он не
                // должен потеряться молча — но правило BR-DISC-8 не даёт его
                // создать, поэтому побеждает первый по времени.
                replies.putIfAbsent(comment.getParent().getId(), comment);
            }
        }
        roots.sort(commentOrder(now));
        return roots.stream()
                .map(root -> commentResponse(
                        root, viewer, now, replies.get(root.getId())))
                .toList();
    }

    private Comparator<ReportComment> commentOrder(Instant now) {
        Duration window = thresholds.relevanceWindow();
        return Comparator.comparing(
                (ReportComment comment) -> comment.relevance(now, window),
                ru.peerflow.relevance.domain.Relevance.ORDER);
    }

    private ReportCommentResponse commentResponse(ReportComment comment, User viewer,
                                                  Instant now) {
        return commentResponse(comment, viewer, now, null);
    }

    private ReportCommentResponse commentResponse(ReportComment comment, User viewer,
                                                  Instant now, ReportComment reply) {
        Duration window = thresholds.relevanceWindow();
        var relevance = comment.relevance(now, window);
        ReportCommentReaction mine = comment.reactionOf(viewer);
        return new ReportCommentResponse(
                comment.getId(),
                comment.getAuthor().getId(),
                comment.getAuthor().getDisplayName(),
                comment.getAuthor().hasAvatar(),
                comment.getBody(),
                comment.getCreatedAt(),
                comment.upCount(),
                comment.downCount(),
                relevance.score(),
                relevance.waitingForReview(),
                mine == null ? null : mine.getKind(),
                comment.getReport().ownerTask().getStage() == TaskStage.IN_WORK
                        && !Objects.equals(comment.getAuthor(), viewer),
                reply == null ? null : commentResponse(reply, viewer, now));
    }

    /**
     * Бюджет работы для отчёта и трат ({@code BR-BUDGET-2}, {@code BR-BUDGET-3},
     * {@code BR-BUDGET-10}, {@code BR-BUDGET-13}).
     *
     * <p>У разовой работы это цена действующего лидера, а пока его нет —
     * утверждённый потолок как ожидаемый бюджет: сообщество уже решило, на
     * какую сумму рассчитывает, и ноль выглядел бы так, будто работа ничего не
     * стоит. У постоянной работы — месячный бюджет, утверждённый автором.
     *
     * <p>{@code null} значит «денег нет» и уходит клиенту как отсутствие, а не
     * как ноль ({@code BR-BUDGET-12}).
     *
     * @param task задача
     * @return бюджет или {@code null}, если денег нет
     */
    private Long budgetOf(Task task) {
        if (task.isStanding()) {
            return task.monthlyBudget();
        }
        Long budget = task.getTaskBudget();
        return budget == null ? task.ceiling() : budget;
    }

    /**
     * Потрачено в текущем счёте ({@code BR-BUDGET-7}, {@code BR-BUDGET-14}).
     *
     * <p>У разовой работы — по действующему мандату: после смены лидера у
     * задачи новая цена и новая попытка. У постоянной — по всей работе за
     * календарный месяц, чей бы мандат ни записал трату: месячный бюджет
     * выделен работе, а не держателю.
     *
     * @param task    задача
     * @param mandate действующий мандат или {@code null}
     * @return потрачено; {@code 0}, если трат не было
     */
    private long spentOf(Task task, LeaderMandate mandate) {
        if (task.isStanding()) {
            Instant now = clock.instant();
            return expenseRepository.totalSpentInMonth(
                    task, BudgetMonth.startOf(now), BudgetMonth.nextStartOf(now));
        }
        return mandate == null ? 0L : expenseRepository.totalSpent(mandate);
    }

    /**
     * Проверяет, что действие делает действующий лидер задачи в работе
     * ({@code BR-LIFE-6}, {@code BR-LIFE-7}, {@code BR-BUDGET-4}).
     *
     * @return действующий мандат лидера — он нужен, чтобы записать трату к
     *         текущей попытке ({@code BR-BUDGET-7})
     */
    private LeaderMandate requireLeader(Task task, User member) {
        task.requireWorkOpen("отчёты и траты доступны только задаче в работе");
        LeaderMandate mandate = mandateRepository.findActive(task)
                .orElseThrow(() -> new NotLeaderException(task.getId()));
        if (!Objects.equals(mandate.getLeader().getId(), member.getId())) {
            throw new NotLeaderException(task.getId());
        }
        return mandate;
    }

    /**
     * Является ли человек действующим лидером задачи.
     *
     * @param task   задача
     * @param member член сообщества
     * @return {@code true}, если мандат его
     */
    private boolean isLeader(Task task, User member) {
        return mandateRepository.findActive(task)
                .map(mandate -> Objects.equals(mandate.getLeader().getId(), member.getId()))
                .orElse(false);
    }

    /**
     * Является ли человек ведущим отчёта ({@code design.md}, решение 3).
     *
     * <p>Под задачей ведущий — её действующий лидер; под подзадачей — исполнитель
     * или действующий лидер задачи. Эти два случая различаются владельцем, а не
     * отдельной проверкой в вызывающем коде.
     *
     * @param report отчёт
     * @param member член сообщества
     * @return {@code true}, если он вправе отвечать на комментарии
     */
    private boolean isLead(Report report, User member) {
        Task task = report.ownerTask();
        if (isLeader(task, member)) {
            return true;
        }
        Subtask subtask = report.getSubtask();
        return subtask != null
                && access.isExecutor(subtask, member,
                        mandateRepository.findActive(task).orElse(null));
    }

    private void requireContent(String text, MultipartFile file) {
        boolean hasText = text != null && !text.isBlank();
        boolean hasFile = file != null && !file.isEmpty();
        if (!hasText && !hasFile) {
            throw new IllegalArgumentException("отчёт не может быть пустым");
        }
    }

    private String textOrEmpty(String text) {
        return text == null || text.isBlank() ? "" : text;
    }

    /**
     * Сохраняет отчёт и его файл одной транзакцией.
     *
     * <p>Файл сохраняется до записи в базу: если диск недоступен, в базе не
     * останется вложения, которое нечем открыть.
     */
    private Report save(Report report, String text, MultipartFile file, User author)
            throws IOException {
        boolean hasFile = file != null && !file.isEmpty();
        String path = hasFile ? storage.store(file) : null;

        Report saved = reportRepository.save(report);
        if (hasFile) {
            attachmentRepository.save(Attachment.attach(
                    saved,
                    author,
                    path,
                    originalName(file),
                    file.getContentType(),
                    file.getSize(),
                    clock.instant()));
        }
        return saved;
    }

    private ReportComment loadParent(Report report, String parentId) {
        if (parentId == null || parentId.isBlank()) {
            return null;
        }
        UUID id;
        try {
            id = UUID.fromString(parentId.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "некорректный идентификатор комментария");
        }
        // Родитель обязан быть в этом же отчёте: иначе ветка уехала бы в чужой
        // отчёт (BR-DISC-8).
        return commentRepository.findByIdWithDetails(id)
                .filter(found -> Objects.equals(found.getReport(), report))
                .orElseThrow(() -> new CommentNotFoundException(id));
    }

    private String originalName(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank()) {
            return "отчёт";
        }
        // Имя от клиента — это данные, а не путь: отделяем от каталогов,
        // иначе строка вида «../../etc/passwd» попала бы в описание как есть.
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        return slash >= 0 ? name.substring(slash + 1) : name;
    }

    private Report loadReport(User member, UUID reportId) {
        Objects.requireNonNull(reportId, "отчёт обязателен");
        return reportRepository.findByIdWithDetails(reportId)
                .filter(report -> Objects.equals(
                        report.ownerTask().getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new ReportNotFoundException(reportId));
    }

    private ReportComment loadComment(User member, UUID reportId, UUID commentId) {
        Objects.requireNonNull(commentId, "комментарий обязателен");
        return commentRepository.findByIdWithDetails(commentId)
                // Комментарий обязан принадлежать отчёту из адреса: иначе
                // метка по чужому адресу меняла бы ветку другого отчёта
                // (BR-REPORT-2).
                .filter(comment -> Objects.equals(comment.getReport().getId(), reportId))
                .filter(comment -> Objects.equals(
                        comment.getReport().ownerTask().getCommunity(),
                        member.getCommunity()))
                .orElseThrow(() -> new CommentNotFoundException(commentId));
    }

    private Task loadTask(User member, UUID taskId) {
        Objects.requireNonNull(taskId, "задача обязательна");
        return taskRepository.findByIdWithProposal(taskId)
                .filter(task -> Objects.equals(task.getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new TaskNotFoundException(taskId));
    }

    private Subtask loadSubtask(Task task, UUID subtaskId) {
        Objects.requireNonNull(subtaskId, "подзадача обязательна");
        return subtaskRepository.findByIdWithTask(subtaskId)
                .filter(found -> Objects.equals(found.getTask().getId(), task.getId()))
                .orElseThrow(() -> new SubtaskNotFoundException(subtaskId));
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
     * Файл отчёта и его место на диске — для скачивания.
     *
     * @param attachment описание вложения
     * @param path       путь на диске
     */
    public record AttachmentFile(Attachment attachment, Path path) {
    }
}
