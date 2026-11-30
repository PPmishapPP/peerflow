package ru.peerflow.legitimacy.web;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.legitimacy.web.dto.LegitimacyBoardResponse;
import ru.peerflow.legitimacy.web.dto.NominateRequest;

/**
 * Легитимность и кандидаты по задаче ({@code BR-LEGIT-2}, {@code BR-LEGIT-3},
 * {@code BR-LEADER-1}, {@code BR-LEADER-2}, {@code BR-LEADER-9},
 * {@code BR-LEADER-10}).
 *
 * <p>Всё закрыто токеном и членством ({@code BR-PRIV-1}): кто кого
 * поддерживает — это контент сообщества, а не публичные данные.
 *
 * <p>Адрес идёт от задачи, а не от предложения: после решения «делаем» доверие
 * действует по задаче ({@code BR-LEGIT-2}), и лидера выбирает именно она.
 * Доверие по предложению остаётся по своему адресу — оно живёт, пока идёт
 * обсуждение ({@link LegitimacyController}).
 *
 * <p>Почему ответ всегда один и тот же тип: экран показывает кандидатов,
 * лидера и «кому я передал доверие» одновременно. Если бы каждое действие
 * возвращало свою форму, клиент собирал бы состояние из трёх источников и
 * показывал бы лидера, которого уже нет.
 */
@RestController
@RequestMapping("/api/tasks/{taskId}/legitimacy")
public class TaskLegitimacyController {

    private final LegitimacyService legitimacyService;

    public TaskLegitimacyController(LegitimacyService legitimacyService) {
        this.legitimacyService = legitimacyService;
    }

    /**
     * Кандидаты, лидер и текущая передача доверия по задаче.
     *
     * @param taskId         задача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return состояние легитимности задачи глазами клиента
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public LegitimacyBoardResponse board(@PathVariable UUID taskId,
                                         Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return legitimacyService.boardForTask(memberId, taskId);
    }

    /**
     * Передаёт свою легитимность кандидату по задаче ({@code BR-LEGIT-2}).
     *
     * @param taskId         задача
     * @param candidateId    кандидат
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return состояние легитимности задачи после передачи
     */
    @PostMapping(
            path = "/{candidateId}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public LegitimacyBoardResponse delegate(
            @PathVariable UUID taskId,
            @PathVariable UUID candidateId,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return legitimacyService.delegateToTask(memberId, taskId, candidateId);
    }

    /**
     * Забирает свою легитимность себе ({@code BR-LEGIT-5}).
     *
     * <p>DELETE без тела: отзывается ровно то, что моё, и указывать, у кого
     * именно, не нужно. Иначе клиенту пришлось бы запоминать, кому он передал
     * доверие, и промах по устаревшим данным отзывал бы не то.
     *
     * @param taskId         задача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return состояние легитимности задачи после отзыва
     */
    @DeleteMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public LegitimacyBoardResponse revoke(@PathVariable UUID taskId,
                                          Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return legitimacyService.revokeFromTask(memberId, taskId);
    }

    /**
     * Выдвигает себя кандидатом с ценой по задаче ({@code BR-LEADER-1},
     * {@code BR-BUDGET-8}).
     *
     * @param taskId         задача
     * @param request        цена, за которую человек выполнит задачу
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return состояние легитимности задачи после выдвижения
     */
    @PostMapping(
            path = "/candidates",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LegitimacyBoardResponse> nominate(
            @PathVariable UUID taskId,
            @Valid @RequestBody NominateRequest request,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(legitimacyService.nominateForTask(memberId, taskId, request.price()));
    }
}
