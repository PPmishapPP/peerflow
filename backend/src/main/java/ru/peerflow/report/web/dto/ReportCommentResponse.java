package ru.peerflow.report.web.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import ru.peerflow.relevance.domain.RelevanceMark;

/**
 * Комментарий под отчётом глазами клиента ({@code BR-REPORT-2},
 * {@code BR-DISC-6}–{@code BR-DISC-8}).
 *
 * <p>Порядок комментариев внутри уровня задан сервером по правилам значимости
 * ({@code BR-DISC-6}, {@code BR-DISC-7}): клиент показывает присланное и не
 * пересортировывает ({@code BR-WEB-5}).
 *
 * <p>{@code replies} есть только у комментария верхнего уровня — ответ
 * лидера ровно один уровень ({@code BR-DISC-8}). Поэтому вложенность — это
 * ровно два уровня, а не произвольное дерево.
 *
 * @param id         комментарий
 * @param authorId   автор
 * @param authorName имя автора
 * @param authorHasAvatar есть ли у автора фото ({@code BR-WEB-12})
 * @param body       текст; не пустой
 * @param createdAt  когда написан
 * @param up         сколько меток «вверх» ({@code BR-REL-2})
 * @param down       сколько меток «вниз»
 * @param relevance  значимость — ключ порядка ({@code BR-REL-2})
 * @param waitingForReview ждёт ли оценки ({@code BR-REL-3})
 * @param myMark     метка текущего пользователя; {@code null} — не оценивал
 * @param canMark    может ли текущий пользователь поставить метку
 * @param reply      ответ лидера; {@code null} — комментарий без ответа
 */
public record ReportCommentResponse(
        UUID id,
        UUID authorId,
        String authorName,
        boolean authorHasAvatar,
        String body,
        Instant createdAt,
        long up,
        long down,
        long relevance,
        boolean waitingForReview,
        RelevanceMark myMark,
        boolean canMark,
        ReportCommentResponse reply
) {
    /**
     * Комментарий без вложенного ответа.
     */
    public ReportCommentResponse {
    }

    /**
     * Список ответов ровно из одного элемента или пустой — для клиента,
     * который ждёт массив ответов.
     *
     * @return ответ лидера, если он есть
     */
    public List<ReportCommentResponse> replies() {
        return reply == null ? List.of() : List.of(reply);
    }
}
