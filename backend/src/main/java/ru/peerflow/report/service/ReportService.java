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
import ru.peerflow.report.domain.Report;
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
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Отчёты лидера, комментарии к ним и траты бюджета задачи
 * ({@code BR-LIFE-7}, {@code BR-REPORT-1}, {@code BR-REPORT-2},
 * {@code BR-BUDGET-4}).
 *
 * <p>Отчёт — самостоятельная запись под задачей, а не сообщение обсуждения
 * ({@code BR-LIFE-7}): только так сообщество отличает исполнителя от
 * комментатора. Текст и файлы одного отчёта сохраняются одной транзакцией:
 * человек отправляет отчёт один раз, а не «сначала текст, потом файл».
 *
 * <p>Публикует отчёты лидер задачи: это его исполнительный мандат
 * ({@code BR-LEGIT-4}, {@code BR-LIFE-6}). Проверка обязательна, иначе отчёт
 * «от лица лидера» мог бы написать любой член. Читать отчёты может любой член
 * сообщества — они и нужны сообществу для решения «выполнено / нет»
 * ({@code BR-LIFE-9}).
 *
 * <p>Комментировать отчёт может любой член, а отвечать на комментарий — только
 * лидер и ровно одним уровнем ({@code BR-DISC-8}). Это правило живёт в
 * {@link ReportComment}, а сервис только сообщает ему, лидер ли автор.
 *
 * <p>Траты бюджета пишет лидер ({@code BR-BUDGET-4}). Сумма всех трат
 * действующего мандата не может превысить бюджет: в MVP деньги виртуальны
 * ({@code BR-BUDGET-1}), но учёт обязан сходиться, иначе «остаток» перестал бы
 * быть числом.
 *
 * <p>Закрытая задача только читается ({@code BR-TASK-5}): новые отчёты,
 * комментарии, метки и траты в неё не принимаются.
 */
@Service
public class ReportService {

    private final ReportRepository reportRepository;
    private final ReportCommentRepository commentRepository;
    private final AttachmentRepository attachmentRepository;
    private final BudgetExpenseRepository expenseRepository;
    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final LeaderMandateRepository mandateRepository;
    private final ReportStorage storage;
    private final EventPublisher events;
    private final PeerflowThresholds thresholds;
    private final Clock clock;

    public ReportService(ReportRepository reportRepository,
                         ReportCommentRepository commentRepository,
                         AttachmentRepository attachmentRepository,
                         BudgetExpenseRepository expenseRepository,
                         TaskRepository taskRepository,
                         UserRepository userRepository,
                         LeaderMandateRepository mandateRepository,
                         ReportStorage storage,
                         EventPublisher events,
                         PeerflowThresholds thresholds,
                         Clock clock) {
        this.reportRepository = reportRepository;
        this.commentRepository = commentRepository;
        this.attachmentRepository = attachmentRepository;
        this.expenseRepository = expenseRepository;
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
        this.mandateRepository = mandateRepository;
        this.storage = storage;
        this.events = events;
        this.thresholds = thresholds;
        this.clock = clock;
    }

    /**
     * Публикует отчёт: текст, файл или оба ({@code BR-LIFE-7}).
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

        boolean hasText = text != null && !text.isBlank();
        boolean hasFile = file != null && !file.isEmpty();
        if (!hasText && !hasFile) {
            throw new IllegalArgumentException("отчёт не может быть пустым");
        }

        // Файл сохраняем до записи в базу: если диск недоступен, в базе не
        // останется вложения, которое нечем открыть.
        String path = hasFile ? storage.store(file) : null;

        Report report = reportRepository.save(
                Report.create(task, member, hasText ? text : "", clock.instant()));
        if (hasFile) {
            attachmentRepository.save(Attachment.attach(
                    report,
                    member,
                    path,
                    originalName(file),
                    file.getContentType(),
                    file.getSize(),
                    clock.instant()));
        }

        // BR-LIFE-7: новый отчёт — «горячая» поверхность задачи. Одно событие
        // на публикацию, даже если пришли и текст, и файл: для клиента это
        // один новый отчёт, а не два повода перерисовать экран.
        events.publishTaskAfterCommit(
                task.getCommunity(), EventType.REPORT_POSTED, task.getId());

        return reportOf(task, member);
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
     * Записывает трату бюджета ({@code BR-BUDGET-4}).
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
     *                                     больше остатка
     */
    @Transactional
    public ReportResponse spend(UUID memberId, UUID taskId, long amount, String note) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        LeaderMandate mandate = requireLeader(task, member);

        long budget = budgetOf(task);
        long spent = expenseRepository.totalSpent(mandate);
        long remaining = budget - spent;
        if (amount > remaining) {
            // BR-BUDGET-4: бюджет задачи — не бесконечный счёт. Трата сверх
            // остатка сделала бы «остаток» отрицательным и бессмысленным.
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
     *                                     лидер
     * @throws IllegalArgumentException    если текст пуст или ответ глубже
     *                                     одного уровня
     */
    @Transactional
    public List<ReportCommentResponse> comment(UUID memberId, UUID reportId,
                                               CommentRequest request) {
        User member = loadActiveMember(memberId);
        Report report = loadReport(member, reportId);
        Task task = report.getTask();
        task.requireWorkOpen("комментировать отчёт можно только в задаче в работе");

        ReportComment parent = loadParent(report, request.parentId());
        ReportComment comment = ReportComment.create(
                report, member, parent, request.body(), isLeader(task, member),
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
        Task task = report.getTask();
        task.requireWorkOpen("оценивать отчёт можно только в задаче в работе");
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
        Task task = comment.getReport().getTask();
        task.requireWorkOpen("оценивать комментарий можно только в задаче в работе");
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
                        found.getReport().getTask().getCommunity(),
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
            expenses.add(new BudgetExpenseResponse(
                    expense.getId(),
                    expense.getMember().getId(),
                    expense.getMember().getDisplayName(),
                    expense.getAmount(),
                    expense.getNote(),
                    expense.getCreatedAt()));
        }

        long spent = spentOf(task);
        long budget = budgetOf(task);
        return new ReportResponse(
                task.getId(),
                entries,
                expenses,
                budget,
                spent,
                // BR-BUDGET-4: остаток не бывает отрицательным, даже если
                // исторические данные противоречат этому правилу.
                Math.max(0, budget - spent),
                task.getStage() == TaskStage.IN_WORK
                        && isLeader(task, viewer));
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
            files.add(new AttachmentResponse(
                    attachment.getId(),
                    attachment.getFileName(),
                    attachment.getContentType(),
                    attachment.getSizeBytes(),
                    attachment.getAuthor().getId(),
                    attachment.getAuthor().getDisplayName(),
                    attachment.getCreatedAt(),
                    "/api/attachments/" + attachment.getId()));
        }

        ReportReaction mine = report.reactionOf(viewer);
        return new ReportEntry(
                report.getId(),
                report.getAuthor().getId(),
                report.getAuthor().getDisplayName(),
                report.getBody(),
                report.getCreatedAt(),
                report.upCount(),
                report.downCount(),
                mine == null ? null : mine.getKind(),
                // BR-REL-1: свой отчёт оценивать нельзя, и кнопки должны быть
                // недоступны, а не отклонять нажатие после отправки.
                report.getTask().getStage() == TaskStage.IN_WORK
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
                comment.getBody(),
                comment.getCreatedAt(),
                comment.upCount(),
                comment.downCount(),
                relevance.score(),
                relevance.waitingForReview(),
                mine == null ? null : mine.getKind(),
                comment.getReport().getTask().getStage() == TaskStage.IN_WORK
                        && !Objects.equals(comment.getAuthor(), viewer),
                reply == null ? null : commentResponse(reply, viewer, now));
    }

    /**
     * Бюджет задачи: цена действующего лидера, а пока его нет — потолок
     * ({@code BR-LIFE-6}, {@code BR-BUDGET-2}, {@code BR-BUDGET-10}).
     *
     * <p>Пока лидера нет, показываем потолок как ожидаемый бюджет: сообщество
     * уже утвердило, на какую сумму рассчитывает, и ноль выглядел бы так, будто
     * задача ничего не стоит. Тратить при этом некому — {@code requireLeader}
     * не пропустит трату, — но человек видит, ради какой суммы ищется
     * исполнитель.
     *
     * @param task задача
     * @return бюджет задачи или утверждённый потолок
     */
    private long budgetOf(Task task) {
        Long budget = task.getTaskBudget();
        return budget == null ? task.getCeiling() : budget;
    }

    /**
     * Потрачено в рамках действующего мандата ({@code BR-BUDGET-7}).
     *
     * @param task задача
     * @return потрачено; {@code 0}, если лидера нет или он ещё не тратил
     */
    private long spentOf(Task task) {
        return mandateRepository.findActive(task)
                .map(expenseRepository::totalSpent)
                .orElse(0L);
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
                        report.getTask().getCommunity(), member.getCommunity()))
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
                        comment.getReport().getTask().getCommunity(),
                        member.getCommunity()))
                .orElseThrow(() -> new CommentNotFoundException(commentId));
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
     * Файл отчёта и его место на диске — для скачивания.
     *
     * @param attachment описание вложения
     * @param path       путь на диске
     */
    public record AttachmentFile(Attachment attachment, Path path) {
    }
}
