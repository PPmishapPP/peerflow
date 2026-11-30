package ru.peerflow.task.web;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.peerflow.task.service.TaskService;
import ru.peerflow.task.web.dto.TaskResponse;

/**
 * Задача сообщества ({@code BR-TASK-2}, {@code BR-TASK-3}, {@code BR-TASK-5}).
 *
 * <p>Карточка закрыта токеном и членством ({@code BR-PRIV-1}): задача — контент
 * сообщества. Отдельный путь от предложения осознанно: «делаем ли» и «как идёт
 * работа» — разные вопросы, и смешивать их в одном адресе значило бы
 * возвращать клиенту то одну, то другую сущность по одному идентификатору.
 *
 * <p>Закрытая задача по этому адресу читается ({@code BR-TASK-5}) — из раздела
 * она уходит ({@code BR-RANK-5}), но прямая ссылка продолжает работать.
 */
@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final TaskService taskService;

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    /**
     * Карточка задачи: тема, потолок, цена лидера, стадия и его мандат
     * ({@code BR-TASK-3}).
     *
     * @param taskId         задача
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return карточка задачи глазами клиента
     */
    @GetMapping(path = "/{taskId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public TaskResponse get(@PathVariable UUID taskId, Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return taskService.get(memberId, taskId);
    }
}
