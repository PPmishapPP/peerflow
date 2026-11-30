package ru.peerflow.task.web.dto;

import java.time.Instant;
import java.util.UUID;

import ru.peerflow.task.domain.TaskStage;

/**
 * Состояние закрытия задачи ({@code BR-LIFE-8}, {@code BR-LIFE-9},
 * {@code BR-OVER-9}).
 *
 * <p>Почему всё одним ответом: экран закрытия показывает и голоса, и свой
 * ответ, и итог. Разные запросы дали бы разные моменты времени, и человек
 * увидел бы голосование, которого уже нет.
 *
 * @param taskId              задача
 * @param proposalId          предложение, из которого создана задача
 * @param stage               стадия задачи
 * @param open                идёт ли голосование «выполнено / не выполнено»
 * @param leaderId            действующий лидер; {@code null} — лидера нет
 * @param votesFor            сколько голосов «выполнено»
 * @param votesAgainst        сколько голосов «не выполнено»
 * @param myVote              ответ текущего пользователя; {@code null} — не голосовал
 * @param deadline            когда голосование закроется по сроку
 * @param status              что происходит — текст для человека
 * @param reputationAwarded   сколько репутации начислено при закрытии
 */
public record ClosureStateResponse(
        UUID taskId,
        UUID proposalId,
        TaskStage stage,
        boolean open,
        UUID leaderId,
        long votesFor,
        long votesAgainst,
        MyClosureVote myVote,
        Instant deadline,
        String status,
        long reputationAwarded
) {
}
