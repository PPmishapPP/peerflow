package ru.peerflow.subtask.web.dto;

import java.util.List;

/**
 * Подзадачи задачи плоским списком с глубиной ({@code BR-SUB-8}).
 *
 * <p>Порядок — обход дерева: родитель раньше ребёнка, внутри уровня — по
 * времени создания. Клиент рисует присланное и не пересобирает дерево
 * ({@code BR-WEB-5}).
 *
 * <p>{@code canDecompose} отвечает на вопрос «может ли текущий человек создать
 * ещё одну подзадачу в этой задаче», чтобы кнопка не появлялась у того, кому
 * сервер откажет.
 *
 * @param taskId       задача
 * @param subtasks     подзадачи в порядке обхода
 * @param canDecompose может ли текущий человек создавать подзадачи
 */
public record SubtaskTreeResponse(
        java.util.UUID taskId,
        List<SubtaskResponse> subtasks,
        boolean canDecompose
) {
}
