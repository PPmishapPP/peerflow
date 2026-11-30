package ru.peerflow.report.service;

import java.util.UUID;

/**
 * Комментарий к отчёту не найден: его нет или он в другом сообществе
 * ({@code BR-PRIV-1}).
 *
 * <p>Оба случая неотличимы осознанно — как и с отчётами.
 */
public class CommentNotFoundException extends RuntimeException {

    public CommentNotFoundException(UUID commentId) {
        super("комментарий не найден: " + commentId);
    }
}
