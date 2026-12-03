package ru.peerflow.recognition.web.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Запись витрины репутации: кто, за какую работу и сколько
 * ({@code BR-RECOG-4}, {@code BR-REP-2}).
 *
 * <p>Сумма остаётся сводкой, но не единственной формой показа: у надписи без
 * происхождения нет защиты, кроме собственной истории. Поэтому запись называет
 * дающего и работу, а не только число.
 *
 * <p>{@code reason} — основание начисления строкой: у исторических записей это
 * закрытие задачи, у новых — признание. Клиент показывает подпись и не выводит
 * её из остальных полей ({@code BR-WEB-5}).
 *
 * @param id        запись журнала
 * @param fromId    кто признал; {@code null} у исторических записей
 * @param fromName  имя дающего; {@code null} у исторических записей
 * @param fromHasAvatar есть ли фото у дающего ({@code BR-WEB-12})
 * @param subject   за какую работу; {@code null}, если работа не сохранилась
 * @param points    сколько единиц репутации начислено
 * @param reason    основание начисления подписью
 * @param createdAt когда начислено
 */
public record ReputationEntryResponse(
        UUID id,
        UUID fromId,
        String fromName,
        boolean fromHasAvatar,
        RecognitionSubjectResponse subject,
        long points,
        String reason,
        Instant createdAt
) {
}
