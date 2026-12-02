package ru.peerflow.report.web.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.report.domain.ReportAuthorRole;

/**
 * Отчёт лидера или исполнителя глазами клиента ({@code BR-LIFE-7},
 * {@code BR-SUB-4}, {@code BR-REPORT-1}, {@code BR-REPORT-2}).
 *
 * <p>Отчёт, его файлы и его комментарии приходят вместе: страница задачи
 * показывает их одним блоком, и отдельные запросы дали бы файлы от одного
 * момента, а комментарии — от другого.
 *
 * <p>{@code up}, {@code down} и {@code myMark} — метки «по делу». Они счётчики
 * мнений и порядок отчётов не меняют ({@code BR-REL-4}, {@code BR-REPORT-1}):
 * {@code canMark} отвечает только на вопрос «можно ли нажать», а не на «куда
 * встанет отчёт».
 *
 * <p>{@code authorRole} — кем автор был в момент публикации
 * ({@code BR-SUB-4}). Клиент по нему отличает отчёт исполнителя от отчёта
 * лидера и не выводит это из текущего мандата: к моменту чтения мандат мог
 * смениться.
 *
 * @param id         отчёт
 * @param authorId   кто опубликовал
 * @param authorName имя автора
 * @param authorHasAvatar есть ли у автора фото ({@code BR-WEB-12})
 * @param body       текст; пустая строка, если отчёт состоит из файлов
 * @param createdAt  когда опубликован — по этому полю задан порядок
 *                   ({@code BR-REPORT-1})
 * @param authorRole кем был автор в момент публикации ({@code BR-SUB-4})
 * @param up         сколько меток «вверх»
 * @param down       сколько меток «вниз»
 * @param myMark     метка текущего пользователя; {@code null} — не оценивал
 * @param canMark    может ли текущий пользователь поставить метку: свой отчёт
 *                   оценивать нельзя ({@code BR-REL-1})
 * @param files      приложенные файлы, свежие сверху
 * @param comments   комментарии верхнего уровня в порядке значимости
 */
public record ReportEntry(
        UUID id,
        UUID authorId,
        String authorName,
        boolean authorHasAvatar,
        String body,
        Instant createdAt,
        ReportAuthorRole authorRole,
        long up,
        long down,
        RelevanceMark myMark,
        boolean canMark,
        List<AttachmentResponse> files,
        List<ReportCommentResponse> comments
) {
}
