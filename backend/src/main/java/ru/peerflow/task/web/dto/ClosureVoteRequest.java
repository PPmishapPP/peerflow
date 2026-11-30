package ru.peerflow.task.web.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Голос «выполнено / не выполнено» ({@code BR-VOTE-5}, {@code BR-OVER-9}).
 *
 * <p>{@code Boolean}, а не {@code boolean}: голос без значения — ошибка
 * клиента, а не молчаливое «не выполнено».
 *
 * @param completed {@code true} — работа выполнена
 */
public record ClosureVoteRequest(

        @NotNull(message = "ответьте, выполнена ли задача")
        Boolean completed
) {
}
