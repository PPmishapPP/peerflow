package ru.peerflow.task.web;

import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ru.peerflow.task.service.TaskService;
import ru.peerflow.task.service.TaskSort;
import ru.peerflow.task.web.dto.TaskResponse;

/**
 * Задача сообщества ({@code BR-TASK-2}, {@code BR-TASK-3}, {@code BR-TASK-5}).
 *
 * <p>Карточка закрыта токеном и членством ({@code BR-PRIV-1}): задача — контент
 * сообщества. Отдельный путь от предложения осознанно: «делаем ли» и «как идёт
 * работа» — разные вопросы, и смешивать их в одном адресе значило бы
 * возвращать клиенту то одну, то другую сущность по одному идентификатору.
 *
 * <p>Раздел «Задачи» — отдельная страница со своей сортировкой
 * ({@code BR-RANK-5}, {@code design.md}, решение 8). Поэтому список живёт здесь,
 * а не в ответе предложений: у разделов разные адреса и независимое состояние.
 *
 * <p>Закрытая задача по прямому адресу читается ({@code BR-TASK-5}) — из раздела
 * она уходит ({@code BR-RANK-5}), но прямая ссылка продолжает работать.
 */
@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService taskService;

    /**
     * Задачи в работе ({@code BR-RANK-4}, {@code BR-RANK-5}).
     *
     * @param sort           сортировка задач: {@code PRICE} или {@code NEW};
     *                       по умолчанию «по цене»
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return задачи в порядке, посчитанном сервером
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public List<TaskResponse> list(
            @RequestParam(name = "sort", required = false) String sort,
            Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        return taskService.list(memberId, TaskSort.parse(sort));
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
