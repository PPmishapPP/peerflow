package ru.peerflow.subtask.service;

import java.util.UUID;

/**
 * Подзадача не найдена: её нет, она в другой задаче или в другом сообществе
 * ({@code BR-PRIV-1}).
 *
 * <p>Все случаи неразличимы осознанно — как и с задачами: иначе по коду ответа
 * можно было бы узнать, какие подзадачи существуют в чужом сообществе.
 */
public class SubtaskNotFoundException extends RuntimeException {

    /**
     * Создаёт исключение для подзадачи, которой нет по этому адресу.
     *
     * @param id идентификатор, по которому искали
     */
    public SubtaskNotFoundException(UUID id) {
        super("подзадача не найдена: " + id);
    }
}
