package ru.peerflow.subtask.web;

import java.util.UUID;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.peerflow.subtask.service.SubtaskService;
import ru.peerflow.subtask.web.dto.AssignExecutorRequest;
import ru.peerflow.subtask.web.dto.CreateSubtaskRequest;
import ru.peerflow.subtask.web.dto.SubtaskResponse;
import ru.peerflow.subtask.web.dto.SubtaskTreeResponse;

/**
 * Подзадачи задачи ({@code BR-SUB-1} – {@code BR-SUB-11}).
 *
 * <p>Адреса идут от задачи: подзадача не существует без неё, и путь «задача →
 * подзадача» повторяет структуру дерева. Отдельного адреса «подзадача без
 * задачи» нет осознанно — он позволил бы читать ветку, не зная, чья она.
 *
 * <p>Действия разделены по смыслу: заявление о готовности делает исполнитель,
 * подтверждение и возврат — лидер. Сервер решает это сам
 * ({@code BR-WEB-5}); клиент не выводит права из полей ответа.
 *
 * <p>Адреса «удалить» здесь нет намеренно ({@code BR-SUB-10}): отменённая
 * работа остаётся историей дерева, а закрытие и возврат идут переходами стадий
 * ({@code BR-SUB-5}).
 */
@RestController
@RequestMapping("/api/tasks/{taskId}/subtasks")
@RequiredArgsConstructor
public class SubtaskController {

    private final SubtaskService subtaskService;

    /**
     * Дерево подзадач плоским списком с глубиной ({@code BR-SUB-8}).
     *
     * @param taskId         задача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return подзадачи в порядке обхода и признак «можно декомпозировать»
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public SubtaskTreeResponse tree(@PathVariable UUID taskId, Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return subtaskService.tree(memberId, taskId);
    }

    /**
     * Карточка подзадачи ({@code BR-SUB-3}, {@code BR-SUB-5}).
     *
     * @param taskId         задача
     * @param subtaskId      подзадача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return подзадача глазами клиента
     */
    @GetMapping(path = "/{subtaskId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public SubtaskResponse get(@PathVariable UUID taskId,
                               @PathVariable UUID subtaskId,
                               Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return subtaskService.card(memberId, taskId, subtaskId);
    }

    /**
     * Создаёт подзадачу ({@code BR-SUB-1}, {@code BR-SUB-2}).
     *
     * @param taskId         задача
     * @param request        заголовок, описание, родитель и исполнитель
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return {@code 201 Created} с созданной подзадачей
     */
    @PostMapping(
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SubtaskResponse> create(
            @PathVariable UUID taskId,
            @Valid @RequestBody CreateSubtaskRequest request,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(subtaskService.create(memberId, taskId, request));
    }

    /**
     * Назначает или снимает исполнителя ({@code BR-SUB-2}).
     *
     * @param taskId         задача
     * @param subtaskId      подзадача
     * @param request        новый исполнитель; пусто — снять назначение
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return подзадача после изменения
     */
    @PutMapping(
            path = "/{subtaskId}/executor",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public SubtaskResponse assignExecutor(
            @PathVariable UUID taskId,
            @PathVariable UUID subtaskId,
            @RequestBody AssignExecutorRequest request,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        String executorId = request.normalizedExecutorId();
        return subtaskService.assignExecutor(
                memberId, taskId, subtaskId,
                executorId == null ? null : UUID.fromString(executorId));
    }

    /**
     * Исполнитель заявляет готовность ({@code BR-SUB-5}).
     *
     * @param taskId         задача
     * @param subtaskId      подзадача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return подзадача в стадии «на проверке»
     */
    @PostMapping(path = "/{subtaskId}/claim", produces = MediaType.APPLICATION_JSON_VALUE)
    public SubtaskResponse claim(@PathVariable UUID taskId,
                                 @PathVariable UUID subtaskId,
                                 Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return subtaskService.claim(memberId, taskId, subtaskId);
    }

    /**
     * Лидер подтверждает закрытие ({@code BR-SUB-5}).
     *
     * @param taskId         задача
     * @param subtaskId      подзадача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return подзадача в стадии «закрыта»
     */
    @PostMapping(path = "/{subtaskId}/close", produces = MediaType.APPLICATION_JSON_VALUE)
    public SubtaskResponse close(@PathVariable UUID taskId,
                                 @PathVariable UUID subtaskId,
                                 Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return subtaskService.close(memberId, taskId, subtaskId);
    }

    /**
     * Лидер возвращает подзадачу в работу ({@code BR-SUB-5}).
     *
     * @param taskId         задача
     * @param subtaskId      подзадача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return подзадача снова в работе
     */
    @PostMapping(path = "/{subtaskId}/reopen", produces = MediaType.APPLICATION_JSON_VALUE)
    public SubtaskResponse reopen(@PathVariable UUID taskId,
                                  @PathVariable UUID subtaskId,
                                  Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return subtaskService.reopen(memberId, taskId, subtaskId);
    }
}
