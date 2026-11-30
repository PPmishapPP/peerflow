package ru.peerflow.report.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Комментарий к отчёту ({@code BR-REPORT-2}, {@code BR-DISC-8}).
 *
 * <p>Пустой комментарий не создаётся ({@code BR-REPORT-2}), поэтому текст
 * проверяется здесь, а не доменом: домен всё равно проверяет ещё раз — у него
 * есть свои причины не пускать пустое, — но клиент получает понятную ошибку
 * до обращения к базе.
 *
 * @param body     текст; не пустой
 * @param parentId комментарий, на который отвечает лидер; {@code null} — новый
 *                 комментарий верхнего уровня
 */
public record CommentRequest(

        @NotBlank(message = "комментарий не может быть пустым")
        @Size(max = 2000, message = "комментарий не длиннее 2000 символов")
        String body,

        String parentId
) {
}
