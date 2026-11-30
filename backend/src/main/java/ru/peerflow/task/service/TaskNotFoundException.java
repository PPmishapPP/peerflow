package ru.peerflow.task.service;

import java.util.UUID;

/**
 * Задача не найдена: её нет или она в другом сообществе ({@code BR-PRIV-1}).
 *
 * <p>Оба случая неразличимы осознанно — как и с предложениями: иначе по коду
 * ответа можно было бы узнать, какие задачи существуют в чужом сообществе.
 */
public class TaskNotFoundException extends RuntimeException {

    /**
     * Создаёт исключение для задачи, которой нет в сообществе.
     *
     * @param id идентификатор, по которому искали
     */
    public TaskNotFoundException(UUID id) {
        super("задача не найдена: " + id);
    }
}
