package ru.peerflow.subtask.web.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Новая подзадача ({@code BR-SUB-1}, {@code BR-SUB-2}).
 *
 * <p>{@code parentId} — родительская подзадача; {@code null} — верхний уровень
 * дерева. {@code executorId} — назначенный исполнитель; {@code null} значит
 * «исполняет действующий лидер задачи» ({@code BR-SUB-3}), а не «исполнителя
 * нет».
 *
 * @param parentId      родительская подзадача; может отсутствовать
 * @param title         заголовок; не пустой
 * @param description   описание работы; не пустое
 * @param executorId    назначенный исполнитель; может отсутствовать
 */
public record CreateSubtaskRequest(
        String parentId,
        @NotBlank String title,
        @NotBlank String description,
        String executorId
) {
}
