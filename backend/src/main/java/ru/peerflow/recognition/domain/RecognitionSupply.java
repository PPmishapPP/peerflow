package ru.peerflow.recognition.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Запас признания на текущий момент ({@code BR-RECOG-2}).
 *
 * <p>Чистая функция от четырёх чисел: когда запас пополняли, сколько осталось
 * на тот момент, норма за сутки и потолок. Ничего не читает и не пишет — и
 * поэтому одинаково отвечает и в сервисе, и в тесте, и не может «забыть»
 * пополнить запас: пополнение не событие, а следствие того, что сутки прошли.
 *
 * <p>Сутки считаются календарными по UTC, а не как 24-часовое окно от жеста
 * ({@code design.md}, решение 1). Иначе пополнение привязывалось бы к моменту
 * последней благодарности, и запас вёл бы себя необъяснимо: человек, сказавший
 * спасибо в 23:59, ждал бы пополнения до следующих 23:59.
 *
 * <p>Норма копится, но не выше потолка: за отсутствие в сообществе преимущества
 * не дают, и тридцать дней молчания не превращаются в тридцать норм
 * ({@code BR-RECOG-2}).
 *
 * @param balance сколько единиц можно потратить сейчас
 * @param norm    норма пополнения за сутки — для показа рядом с остатком
 * @param cap     потолок запаса
 */
public record RecognitionSupply(long balance, long norm, long cap) {

    /**
     * Проверяет, что значения запаса неотрицательны.
     *
     * <p>{@code BR-WORK-8}: если вся норма занята подписками, свободного
     * пополнения нет, и запас пуст. Иначе член с подпиской на всю норму мог бы
     * сделать разовый жест из накопленного — а спека требует обратного: пока
     * норма не освободилась, жеста нет.
     *
     * @throws IllegalArgumentException если остаток, норма или потолок отрицательны
     */
    public RecognitionSupply {
        if (balance < 0) {
            throw new IllegalArgumentException("остаток признания не может быть отрицательным");
        }
        if (norm < 0) {
            throw new IllegalArgumentException("норма признания не может быть отрицательной");
        }
        if (cap < 0) {
            throw new IllegalArgumentException("потолок признания не может быть отрицательным");
        }
        if (norm == 0) {
            balance = 0;
        }
    }

    /**
     * Считает запас на момент {@code now}.
     *
     * <p>{@code toppedUpAt} и {@code balance} — сохранённые «остаток и дата его
     * расчёта». {@code null} вместо даты значит «строки ещё нет»: тогда человек
     * получает потолок, сколько бы времени он ни отсутствовал.
     *
     * @param toppedUpAt когда остаток считали в прошлый раз; {@code null} — запаса ещё нет
     * @param balance    остаток на тот момент
     * @param norm       норма пополнения за сутки
     * @param cap        потолок запаса
     * @param now        текущий момент
     * @return запас на текущий момент
     * @throws IllegalArgumentException если сохранённый остаток отрицательный
     */
    public static RecognitionSupply of(Instant toppedUpAt, long balance,
                                       long norm, long cap, Instant now) {
        Objects.requireNonNull(now, "текущий момент обязателен");
        if (balance < 0) {
            throw new IllegalArgumentException("остаток признания не может быть отрицательным");
        }
        if (toppedUpAt == null) {
            return new RecognitionSupply(cap, norm, cap);
        }
        long days = ChronoUnit.DAYS.between(dayOf(toppedUpAt), dayOf(now));
        if (days <= 0) {
            return new RecognitionSupply(Math.min(balance, cap), norm, cap);
        }
        // Потолок не даёт «норма × дни» расти без предела: за отсутствие
        // преимущества не дают (BR-RECOG-2).
        long topped = Math.min(cap, balance + Math.multiplyExact(norm, days));
        return new RecognitionSupply(topped, norm, cap);
    }

    /**
     * Хватает ли запаса на жест.
     *
     * @param points сколько единиц хотят передать
     * @return {@code true}, если остаток не меньше запрошенного
     */
    public boolean covers(long points) {
        return points > 0 && balance >= points;
    }

    /**
     * Остаток после жеста.
     *
     * @param points сколько единиц передают
     * @return остаток; не отрицательный
     * @throws IllegalArgumentException если запаса не хватает
     */
    public long afterSpending(long points) {
        if (!covers(points)) {
            throw new IllegalArgumentException(
                    "не хватает признания: остаток " + balance + ", нужно " + points);
        }
        return balance - points;
    }

    /**
     * Начало календарных суток, к которым относится остаток.
     *
     * <p>Запас хранится «на начало суток», а не «на момент жеста». Иначе
     * пополнение уезжало бы за жестом: человек, сказавший спасибо в 23:00,
     * ждал бы норму до следующих 23:00, а не до новых суток
     * ({@code design.md}, решение 1).
     *
     * @param now текущий момент
     * @return полночь UTC этого дня
     */
    public static Instant dayStart(Instant now) {
        Objects.requireNonNull(now, "момент обязателен");
        return dayOf(now).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private static LocalDate dayOf(Instant instant) {
        return LocalDate.ofInstant(instant, ZoneOffset.UTC);
    }
}
