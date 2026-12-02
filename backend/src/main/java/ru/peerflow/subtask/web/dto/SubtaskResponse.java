package ru.peerflow.subtask.web.dto;

import java.time.Instant;
import java.util.UUID;

import ru.peerflow.subtask.domain.SubtaskStage;

/**
 * Подзадача глазами клиента ({@code BR-SUB-1} – {@code BR-SUB-11}).
 *
 * <p>{@code depth} и порядок задаёт сервер ({@code BR-SUB-8}): дерево приходит
 * плоским списком в порядке обхода, и клиент только рисует отступ. Вложенные
 * {@code children} заставили бы его обходить дерево самому.
 *
 * <p>Кнопки тоже решает сервер ({@code BR-WEB-5}): {@code canClaim} —
 * исполнитель заявляет готовность, {@code canConfirm} и {@code canReturn} —
 * лидер закрывает или возвращает, {@code canAssignExecutor} и
 * {@code canDecompose} — лидер распоряжается веткой. У клиента нет мандата, и
 * правило «кто вправе» разъехалось бы между экранами.
 *
 * <p>{@code executorId} — конкретный человек, а не «пусто значит лидер»
 * ({@code BR-SUB-3}): ответ на «кто исполняет» складывает сервер.
 * {@code executorAssigned} говорит, назначен ли он явно; без него клиент не
 * отличил бы «исполняет лидер» от «исполнитель — тот же лидер».
 *
 * @param id                подзадача
 * @param taskId            корневая задача
 * @param parentId          родительская подзадача; {@code null} — верхний уровень
 * @param depth             глубина в дереве; {@code 0} — верхний уровень
 * @param title             заголовок
 * @param description       описание работы
 * @param stage             стадия подзадачи ({@code BR-SUB-5})
 * @param stageLabel        подпись стадии для человека
 * @param executorId        кто исполняет сейчас; {@code null} — некому
 * @param executorName      имя исполнителя
 * @param executorHasAvatar есть ли у исполнителя фото ({@code BR-WEB-12})
 * @param executorAssigned  назначен ли исполнитель явно ({@code BR-SUB-2})
 * @param leaderId          действующий лидер задачи
 * @param leaderName        имя лидера задачи
 * @param leaderHasAvatar   есть ли у лидера фото ({@code BR-WEB-12})
 * @param createdAt         когда подзадача создана
 * @param claimedAt         когда заявлена готовность ({@code BR-SUB-5})
 * @param closedAt          когда лидер подтвердил закрытие
 * @param canReport         может ли текущий человек публиковать отчёт
 *                          ({@code BR-SUB-4})
 * @param canClaim          может ли текущий человек заявить готовность
 * @param canConfirm        может ли текущий человек подтвердить закрытие
 * @param canReturn         может ли текущий человек вернуть в работу
 * @param canAssignExecutor может ли текущий человек назначить исполнителя
 * @param canDecompose      может ли текущий человек создать дочернюю подзадачу
 * @param frozen            заморожена ли ветка: задача закрыта, действия и
 *                          комментарии недоступны ({@code BR-SUB-9})
 */
public record SubtaskResponse(
        UUID id,
        UUID taskId,
        UUID parentId,
        int depth,
        String title,
        String description,
        SubtaskStage stage,
        String stageLabel,
        UUID executorId,
        String executorName,
        boolean executorHasAvatar,
        boolean executorAssigned,
        UUID leaderId,
        String leaderName,
        boolean leaderHasAvatar,
        Instant createdAt,
        Instant claimedAt,
        Instant closedAt,
        boolean canReport,
        boolean canClaim,
        boolean canConfirm,
        boolean canReturn,
        boolean canAssignExecutor,
        boolean canDecompose,
        boolean frozen
) {
}
