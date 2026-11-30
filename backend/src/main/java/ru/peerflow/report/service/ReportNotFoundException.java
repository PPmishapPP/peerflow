package ru.peerflow.report.service;

import java.util.UUID;

/**
 * Отчёт не найден: его нет или он в другом сообществе ({@code BR-PRIV-1}).
 *
 * <p>Оба случая неотличимы осознанно: иначе по коду ответа можно было бы
 * выяснить, какие отчёты существуют в чужом сообществе.
 */
public class ReportNotFoundException extends RuntimeException {

    public ReportNotFoundException(UUID reportId) {
        super("отчёт не найден: " + reportId);
    }
}
