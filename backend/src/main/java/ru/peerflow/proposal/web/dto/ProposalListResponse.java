package ru.peerflow.proposal.web.dto;

import java.util.List;

import ru.peerflow.task.web.dto.TaskResponse;

/**
 * Главный список двумя разделами ({@code BR-RANK-5}).
 *
 * <p>Разделы отдаём явно, а не плоским списком: «Задачи» и «Предложения» — это
 * правило сообщества, а не оформление экрана. Задачи идут первыми
 * ({@code BR-RANK-5}), у каждого раздела своя сортировка ({@code BR-RANK-4}).
 *
 * <p>Один ответ, а не два запроса: экран показывает оба раздела сразу, и два
 * запроса дали бы два момента времени, в которых принятое предложение могло
 * оказаться в обоих списках или ни в одном.
 *
 * @param tasks       задачи в работе, в порядке, посчитанном сервером
 * @param proposals   предложения без решения
 */
public record ProposalListResponse(
        List<TaskResponse> tasks,
        List<ProposalResponse> proposals
) {
}
