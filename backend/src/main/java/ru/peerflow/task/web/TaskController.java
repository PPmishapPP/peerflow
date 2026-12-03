package ru.peerflow.task.web;

import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ru.peerflow.standing.service.StandingSubscriptionService;
import ru.peerflow.standing.service.StandingWorkService;
import ru.peerflow.standing.web.dto.ComplaintVoteRequest;
import ru.peerflow.task.service.TaskService;
import ru.peerflow.task.service.TaskSort;
import ru.peerflow.task.web.dto.TaskResponse;

/**
 * Задача сообщества ({@code BR-TASK-2}, {@code BR-TASK-3}, {@code BR-TASK-5},
 * {@code BR-WORK-3}–{@code BR-WORK-6}).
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
 *
 * <p>Действия постоянной работы — подтверждение, подписка и претензия — живут
 * по адресу задачи, а не в отдельном разделе: это одна и та же работа, и
 * клиенту не нужно помнить второй адрес ({@code BR-WORK-3}, {@code BR-WORK-5},
 * {@code BR-WORK-6}).
 */
@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService taskService;
    private final StandingSubscriptionService subscriptionService;
    private final StandingWorkService standingWorkService;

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

    /**
     * Подписка на постоянную работу ({@code BR-WORK-3}).
     *
     * <p>Повторный {@code POST} — тот же факт: подписка одна, второй доли не
     * появляется. Это позволяет клиенту не различать «подписаться» и
     * «переподписаться» после перезагрузки.
     *
     * @param taskId         работа
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return карточка работы с обновлёнными подписками
     */
    @PostMapping(path = "/{taskId}/subscription",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public TaskResponse subscribe(@PathVariable UUID taskId, Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        subscriptionService.subscribe(memberId, taskId);
        return taskService.get(memberId, taskId);
    }

    /**
     * Отказ от подписки ({@code BR-WORK-3}).
     *
     * <p>Работа продолжается: подписка — жест признания, а не голос за то,
     * нужна ли она ({@code BR-WORK-3}).
     *
     * @param taskId         работа
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return карточка работы с обновлёнными подписками
     */
    @DeleteMapping(path = "/{taskId}/subscription",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public TaskResponse unsubscribe(@PathVariable UUID taskId, Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        subscriptionService.unsubscribe(memberId, taskId);
        return taskService.get(memberId, taskId);
    }

    /**
     * Подтверждение продолжения на текущие сутки ({@code BR-WORK-5}).
     *
     * <p>Доступно только действующему держателю и идемпотентно: повторное
     * нажатие в те же сутки — тот же факт.
     *
     * @param taskId         работа
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return карточка работы с подтверждённым периодом
     */
    @PostMapping(path = "/{taskId}/confirm", produces = MediaType.APPLICATION_JSON_VALUE)
    public TaskResponse confirm(@PathVariable UUID taskId, Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        standingWorkService.confirm(memberId, taskId);
        return taskService.get(memberId, taskId);
    }

    /**
     * Претензия к постоянной работе ({@code BR-WORK-6}, {@code BR-VOTE-17}).
     *
     * <p>Претензия останавливает оплату и открывает голосование «продолжать /
     * прекратить». Вторая претензия присоединяется к уже открытой.
     *
     * @param taskId         работа
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return карточка работы с открытой претензией
     */
    @PostMapping(path = "/{taskId}/complaints", produces = MediaType.APPLICATION_JSON_VALUE)
    public TaskResponse complain(@PathVariable UUID taskId, Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        standingWorkService.fileComplaint(memberId, taskId);
        return taskService.get(memberId, taskId);
    }

    /**
     * Голос по открытой претензии ({@code BR-VOTE-17}).
     *
     * <p>Повторный голос — смена мнения, а не второй голос: человек голосует
     * один раз, как и в любом другом голосовании сообщества.
     *
     * @param taskId         работа
     * @param request        «прекратить» или «продолжать»
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return карточка работы после голоса
     */
    @PostMapping(path = "/{taskId}/complaints/votes",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public TaskResponse voteOnComplaint(@PathVariable UUID taskId,
                                        @RequestBody ComplaintVoteRequest request,
                                        Authentication authentication) {
        UUID memberId = UUID.fromString(authentication.getName());
        standingWorkService.voteOnComplaint(memberId, taskId, request.terminate());
        return taskService.get(memberId, taskId);
    }
}
