package ru.peerflow.recognition.web.dto;

/**
 * Запас признания глазами клиента ({@code BR-RECOG-2}).
 *
 * <p>Остаток и норма приходят вместе: человеку нужно видеть не только «сколько
 * у меня есть», но и «сколько вернётся за сутки». Оба числа считает сервер —
 * клиент не выводит их из дат и жестов ({@code BR-WEB-5}).
 *
 * @param balance сколько единиц можно потратить сейчас
 * @param dailyNorm сколько возвращается за сутки
 * @param cap       потолок запаса; сверх него норма сгорает
 */
public record RecognitionSupplyResponse(
        long balance,
        long dailyNorm,
        long cap
) {
}
