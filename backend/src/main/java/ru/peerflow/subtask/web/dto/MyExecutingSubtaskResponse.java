package ru.peerflow.subtask.web.dto;

import java.util.UUID;

/**
 * Подзадача, которую человек исполняет, — строка профиля ({@code BR-SUB-11}).
 *
 * <p>Рядом с задачей видно, к какой задаче относится подзадача и в какой она
 * стадии: это и есть ответ на «где я сейчас участвую». Стадия приходит
 * подписью ({@code BR-WEB-5}), клиент не сводит перечисления сам.
 *
 * @param subtaskId  подзадача
 * @param taskId     корневая задача
 * @param taskTitle  название задачи
 * @param title      заголовок подзадачи
 * @param stage      подпись стадии
 */
public record MyExecutingSubtaskResponse(
        UUID subtaskId,
        UUID taskId,
        String taskTitle,
        String title,
        String stage
) {
}
