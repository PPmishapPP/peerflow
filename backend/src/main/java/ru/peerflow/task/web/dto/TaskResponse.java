package ru.peerflow.task.web.dto;

import java.time.Instant;
import java.util.UUID;

import ru.peerflow.proposal.domain.WorkKind;
import ru.peerflow.task.domain.TaskEndReason;
import ru.peerflow.task.domain.TaskStage;

/**
 * Задача в том виде, в каком её видит клиент ({@code BR-TASK-2},
 * {@code BR-TASK-3}, {@code BR-RANK-4}, {@code BR-SUB-8}).
 *
 * <p>Карточка задачи и строка списка — одна форма: и там, и там нужны тема,
 * потолок, цена действующего лидера и стадия. Отдельная «короткая» форма
 * заставила бы клиент поддерживать два соответствия одному правилу.
 *
 * <p>Отчёты, комментарии, легитимность и состояние закрытия приходят своими
 * запросами. Собирать их здесь значило бы тянуть файлы и голоса на каждую
 * строку списка — тот самый N+1, от которого уходим. Прогресс ветки —
 * исключение: это два числа, и они считаются одним агрегатным запросом на
 * весь список ({@code design.md}, решение 9).
 *
 * <p>Что считает сервер, а что клиент: {@code leader} — это ответ на вопрос
 * «я ли лидер этой задачи», и клиент по нему показывает кнопки отчёта и
 * закрытия. {@code canDecompose} — тот же вопрос про подзадачи.
 * Выводить их из {@code leaderId} на клиенте нельзя: там нет идентификатора
 * текущего человека, и правило «кто вправе» разъехалось бы между экранами
 * ({@code BR-WEB-5}).
 *
 * @param id          задача
 * @param proposalId  предложение, из которого она создана ({@code BR-TASK-2})
 * @param title       тема предложения — по ней задачу узнают в списке
 * @param description описание работы
 * @param kind        вид работы: разовая или постоянная ({@code BR-TASK-6})
 * @param endReason   почему задача закончилась ({@code BR-TASK-7});
 *                    {@code null} — ещё в работе
 * @param ceiling     утверждённый потолок бюджета разовой работы
 *                    ({@code BR-BUDGET-2}); {@code null} — денег нет или
 *                    работа постоянная ({@code BR-BUDGET-11})
 * @param taskBudget  цена действующего лидера ({@code BR-BUDGET-3});
 *                    {@code null}, пока лидера нет, и при бесплатной работе
 * @param stage       стадия задачи ({@code BR-TASK-5})
 * @param leaderId    действующий лидер; {@code null} — лидера нет
 *                    ({@code BR-TASK-4})
 * @param leaderName  имя лидера для человека; {@code null} — лидера нет
 * @param leaderHasAvatar есть ли у лидера фото ({@code BR-WEB-12})
 * @param createdAt   когда сообщество сказало «делаем»
 * @param decidedAt   когда задачу закрыли; {@code null} — ещё в работе
 * @param closureOpen идёт ли голосование «выполнено / не выполнено»
 *                    ({@code BR-LIFE-8}); у постоянной работы всегда {@code false}
 * @param leader      является ли текущий человек действующим лидером —
 *                    по этому признаку клиент показывает кнопки
 * @param openSubtasks сколько подзадач открыто ({@code BR-SUB-8})
 * @param closedSubtasks сколько подзадач закрыто ({@code BR-SUB-8})
 * @param canDecompose может ли текущий человек создать подзадачу
 *                    ({@code BR-SUB-1})
 * @param standing    ставка, подписки, недобор и подтверждение; {@code null} —
 *                    работа разовая ({@code BR-WORK-4}, {@code BR-WORK-5})
 * @param images      изображения описания предложения ({@code BR-FORMAT-4})
 * @param polls       совещательные опросы описания ({@code BR-POLL-4},
 *                    {@code BR-POLL-6}) — лидер читает итоги здесь же
 */
public record TaskResponse(
        UUID id,
        UUID proposalId,
        String title,
        String description,
        WorkKind kind,
        TaskEndReason endReason,
        Long ceiling,
        Long taskBudget,
        TaskStage stage,
        UUID leaderId,
        String leaderName,
        boolean leaderHasAvatar,
        Instant createdAt,
        Instant decidedAt,
        boolean closureOpen,
        boolean leader,
        long openSubtasks,
        long closedSubtasks,
        boolean canDecompose,
        StandingStateResponse standing,
        java.util.List<ru.peerflow.proposal.web.dto.ProposalImageResponse> images,
        java.util.List<ru.peerflow.proposal.web.dto.PollResponse> polls
) {

    /**
     * Задача без данных оформления описания — для строки списка.
     *
     * <p>Список описание не рисует: изображения и опросы нужны только карточке.
     */
    public TaskResponse(UUID id, UUID proposalId, String title, String description,
                        WorkKind kind, TaskEndReason endReason, Long ceiling,
                        Long taskBudget, TaskStage stage, UUID leaderId, String leaderName,
                        boolean leaderHasAvatar, Instant createdAt, Instant decidedAt,
                        boolean closureOpen, boolean leader, long openSubtasks,
                        long closedSubtasks, boolean canDecompose,
                        StandingStateResponse standing) {
        this(id, proposalId, title, description, kind, endReason, ceiling, taskBudget, stage,
                leaderId, leaderName, leaderHasAvatar, createdAt, decidedAt, closureOpen,
                leader, openSubtasks, closedSubtasks, canDecompose, standing,
                java.util.List.of(), java.util.List.of());
    }
}
