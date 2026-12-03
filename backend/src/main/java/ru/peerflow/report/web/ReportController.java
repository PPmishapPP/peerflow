package ru.peerflow.report.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import ru.peerflow.proposal.web.dto.ProposalMarkRequest;
import ru.peerflow.report.service.AttachmentNotFoundException;
import ru.peerflow.report.service.ReportService;
import ru.peerflow.report.web.dto.CommentRequest;
import ru.peerflow.report.web.dto.ReportCommentResponse;
import ru.peerflow.report.web.dto.ReportEntry;
import ru.peerflow.report.web.dto.ReportResponse;
import ru.peerflow.report.web.dto.SpendRequest;
import ru.peerflow.report.web.dto.SubtaskReportResponse;
import ru.peerflow.shared.storage.StorageFailureException;

/**
 * Отчёты лидера, комментарии, файлы и траты бюджета ({@code BR-LIFE-7},
 * {@code BR-REPORT-1}, {@code BR-REPORT-2}, {@code BR-BUDGET-4}).
 *
 * <p>Всё закрыто токеном и членством ({@code BR-PRIV-1}): отчёты — контент
 * сообщества. Публиковать отчёт и тратить бюджет может только лидер задачи;
 * читать — любой действующий член ({@code BR-LIFE-9}).
 *
 * <p>Адреса идут от задачи, а не от предложения ({@code BR-TASK-1}): отчёт,
 * трата и закрытие принадлежат задаче, и после разделения сущностей прежний
 * путь предложения показывал бы чужой объект по знакомому адресу.
 *
 * <p>Отчёт принимается как {@code multipart/form-data}: текст и файл приходят
 * одним запросом, чтобы «отчёт с текстом и файлом» не распадался на два
 * вызова, где второй может не дойти ({@code BR-LIFE-7}).
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    /**
     * Состояние отчётов задачи: отчёты, комментарии, траты и остаток бюджета.
     *
     * @param taskId         задача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return отчёты задачи глазами клиента
     */
    @GetMapping(
            path = "/tasks/{taskId}/report",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ReportResponse report(@PathVariable UUID taskId, Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return reportService.report(memberId, taskId);
    }

    /**
     * Публикует отчёт лидера ({@code BR-LIFE-7}).
     *
     * @param taskId         задача
     * @param text           текст отчёта; может не прилагаться, если есть файл
     * @param file           файл отчёта; может не прилагаться, если есть текст
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return {@code 201 Created} с состоянием отчётов задачи
     * @throws StorageFailureException если файл не удалось сохранить
     */
    @PostMapping(
            path = "/tasks/{taskId}/reports",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ReportResponse> post(
            @PathVariable UUID taskId,
            // Текст читаем как обычное поле формы, а не как часть с типом:
            // клиенты отправляют его без content-type, и разбор через
            // конвертер давал бы «нет подходящего конвертера» вместо отчёта.
            @RequestParam(value = "text", required = false) String text,
            @RequestPart(value = "file", required = false) MultipartFile file,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reportService.post(memberId, taskId, text, file));
    }

    /**
     * Публикует отчёт под подзадачей ({@code BR-SUB-4}).
     *
     * <p>Адрес повторяет отчёт задачи: {@code /report} — чтение состояния,
     * {@code /reports} — публикация. Одинаковые правила должны и называться
     * одинаково, иначе клиент держал бы два соответствия одной механике.
     *
     * @param taskId         задача
     * @param subtaskId      подзадача
     * @param text           текст отчёта; может не прилагаться, если есть файл
     * @param file           файл отчёта; может не прилагаться, если есть текст
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return {@code 201 Created} с отчётами подзадачи
     * @throws StorageFailureException если файл не удалось сохранить
     */
    @PostMapping(
            path = "/tasks/{taskId}/subtasks/{subtaskId}/reports",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SubtaskReportResponse> postToSubtask(
            @PathVariable UUID taskId,
            @PathVariable UUID subtaskId,
            @RequestParam(value = "text", required = false) String text,
            @RequestPart(value = "file", required = false) MultipartFile file,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reportService.postToSubtask(
                        memberId, taskId, subtaskId, text, file));
    }

    /**
     * Отчёты подзадачи ({@code BR-SUB-4}).
     *
     * @param taskId         задача
     * @param subtaskId      подзадача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return отчёты подзадачи глазами клиента
     */
    @GetMapping(
            path = "/tasks/{taskId}/subtasks/{subtaskId}/report",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public SubtaskReportResponse subtaskReport(
            @PathVariable UUID taskId,
            @PathVariable UUID subtaskId,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return reportService.subtaskReport(memberId, taskId, subtaskId);
    }

    /**
     * Записывает трату бюджета задачи ({@code BR-BUDGET-4}).
     *
     * @param taskId         задача
     * @param request        сумма и заметка
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return {@code 201 Created} с состоянием отчётов задачи
     */
    @PostMapping(
            path = "/tasks/{taskId}/expenses",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ReportResponse> spend(
            @PathVariable UUID taskId,
            @Valid @RequestBody SpendRequest request,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reportService.spend(memberId, taskId, request.amount(), request.note()));
    }

    /**
     * Комментирует отчёт или отвечает на комментарий ({@code BR-REPORT-2}).
     *
     * @param reportId       отчёт
     * @param request        текст и, возможно, комментарий, на который отвечают
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return {@code 201 Created} с комментариями отчёта
     */
    @PostMapping(
            path = "/reports/{reportId}/comments",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ReportCommentResponse>> comment(
            @PathVariable UUID reportId,
            @Valid @RequestBody CommentRequest request,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reportService.comment(memberId, reportId, request));
    }

    /**
     * Ставит или меняет метку «по делу» на отчёте ({@code BR-REL-1},
     * {@code BR-REL-4}).
     *
     * @param reportId       отчёт
     * @param request        вид метки
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return отчёт после метки
     */
    @PostMapping(
            path = "/reports/{reportId}/marks",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ReportEntry markReport(@PathVariable UUID reportId,
                                  @Valid @RequestBody ProposalMarkRequest request,
                                  Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return reportService.markReport(memberId, reportId, request.kind());
    }

    /**
     * Ставит или меняет метку «по делу» на комментарии ({@code BR-REL-1},
     * {@code BR-REL-3}).
     *
     * @param reportId       отчёт
     * @param commentId      комментарий
     * @param request        вид метки
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return комментарий после метки
     */
    @PostMapping(
            path = "/reports/{reportId}/comments/{commentId}/marks",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ReportCommentResponse markComment(@PathVariable UUID reportId,
                                             @PathVariable UUID commentId,
                                             @Valid @RequestBody ProposalMarkRequest request,
                                             Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return reportService.markComment(memberId, reportId, commentId, request.kind());
    }

    /**
     * Скачивает файл отчёта ({@code BR-LIFE-7}).
     *
     * <p>Отдаём как {@code attachment}: браузер не должен открывать файл на
     * месте, иначе загруженный {@code .html} исполнялся бы в контексте сайта.
     *
     * @param attachmentId   вложение
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return файл с именем, которое дал человек
     */
    @GetMapping(path = "/attachments/{attachmentId}")
    public ResponseEntity<Resource> download(@PathVariable UUID attachmentId,
                                             Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        ReportService.AttachmentFile found = reportService.file(memberId, attachmentId);
        Resource resource = new FileSystemResource(found.path());
        if (!resource.exists()) {
            // Файл могли убрать с диска при переносе каталога: описание в базе
            // ещё есть, а скачать нечего. Для клиента это «не найдено».
            throw new AttachmentNotFoundException(attachmentId);
        }
        long size;
        try {
            size = Files.size(found.path());
        } catch (IOException e) {
            // Файл исчез между проверкой и чтением размера — для клиента это
            // то же самое, что его нет.
            throw new AttachmentNotFoundException(attachmentId);
        }
        // BR-PRIV-1: файл отчёта — не публичный ресурс, кэшировать его нельзя.
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(found.attachment().getContentType()))
                .contentLength(size)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(found.attachment().getFileName(), StandardCharsets.UTF_8)
                        .build()
                        .toString())
                .body(resource);
    }
}
