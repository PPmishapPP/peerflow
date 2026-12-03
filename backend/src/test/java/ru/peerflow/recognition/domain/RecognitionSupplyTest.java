package ru.peerflow.recognition.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Расчёт запаса признания как чистая функция ({@code BR-RECOG-2}).
 *
 * <p>Пополнение не событие, а следствие даты, поэтому проверять его проще
 * всего именно здесь: без базы, без часов и без транзакции. Тест сервиса
 * проверяет, что сохранённые числа подставлены верно, а этот — что само правило
 * «норма за сутки, не выше потолка» не меняется от того, кто его вызвал.
 *
 * <p>Сутки календарные, а не 24-часовое окно: жест в 23:50 не откладывает
 * пополнение до следующих 23:50, иначе запас вёл бы себя необъяснимо.
 */
class RecognitionSupplyTest {

    private static final long NORM = 100;

    private static final long CAP = 1000;

    private final Instant yesterday = Instant.parse("2026-11-30T12:00:00Z");

    private final Instant today = Instant.parse("2026-12-01T09:00:00Z");

    @Test
    @DisplayName("Прошли сутки: запас пополняется на норму (BR-RECOG-2)")
    void topsUpAfterADay() {
        RecognitionSupply supply = RecognitionSupply.of(yesterday, 40, NORM, CAP, today);

        assertThat(supply.balance()).isEqualTo(140);
        assertThat(supply.norm()).isEqualTo(NORM);
        assertThat(supply.cap()).isEqualTo(CAP);
    }

    @Test
    @DisplayName("Сутки не прошли: запас не меняется (BR-RECOG-2)")
    void doesNotTopUpWithinTheSameDay() {
        Instant morning = Instant.parse("2026-12-01T08:00:00Z");
        Instant evening = Instant.parse("2026-12-01T23:00:00Z");

        assertThat(RecognitionSupply.of(morning, 40, NORM, CAP, evening).balance())
                .isEqualTo(40);
    }

    @Test
    @DisplayName("Месяц отсутствия не превращается в тридцать норм (BR-RECOG-2)")
    void monthOfAbsenceStopsAtCap() {
        Instant monthAgo = Instant.parse("2026-11-01T12:00:00Z");

        RecognitionSupply supply = RecognitionSupply.of(monthAgo, 0, NORM, CAP, today);

        assertThat(supply.balance())
                .as("норма копится, но не выше потолка")
                .isEqualTo(CAP);
    }

    @Test
    @DisplayName("Запас на потолке: пополнение сгорает (BR-RECOG-2)")
    void topUpBurnsAboveCap() {
        RecognitionSupply supply = RecognitionSupply.of(yesterday, CAP, NORM, CAP, today);

        assertThat(supply.balance()).isEqualTo(CAP);
    }

    @Test
    @DisplayName("Нулевой остаток после жеста пополняется нормой (BR-RECOG-2)")
    void zeroBalanceIsToppedUp() {
        assertThat(RecognitionSupply.of(yesterday, 0, NORM, CAP, today).balance())
                .isEqualTo(NORM);
    }

    @Test
    @DisplayName("Без записанного запаса человек получает потолок (BR-RECOG-2)")
    void missingAccountMeansCap() {
        RecognitionSupply supply = RecognitionSupply.of(null, 0, NORM, CAP, today);

        assertThat(supply.balance())
                .as("новый член и вернувшийся после долгого отсутствия равны")
                .isEqualTo(CAP);
    }

    @Test
    @DisplayName("Запас покрывает жест только при достаточном остатке (BR-RECOG-3)")
    void coversOnlyPositiveWithinBalance() {
        RecognitionSupply supply = new RecognitionSupply(5, NORM, CAP);

        assertThat(supply.covers(5)).isTrue();
        assertThat(supply.covers(6)).isFalse();
        assertThat(supply.covers(0))
                .as("жест на ноль единиц не проходит: это не жест")
                .isFalse();
        assertThat(supply.afterSpending(5)).isZero();
        assertThatThrownBy(() -> supply.afterSpending(6))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("не хватает");
    }

    @Test
    @DisplayName("Занятая подписками норма не оставляет запаса (BR-WORK-8)")
    void occupiedNormLeavesNoBalance() {
        assertThat(new RecognitionSupply(CAP, 0, CAP).balance())
                .as("норма занята подписками — разовый жест недоступен")
                .isZero();
        assertThat(new RecognitionSupply(0, 0, CAP).balance()).isZero();
    }

    @Test
    @DisplayName("Отрицательный остаток не создаётся (BR-RECOG-2)")
    void rejectsNegativeBalance() {
        assertThatThrownBy(() -> new RecognitionSupply(-1, NORM, CAP))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("остаток");
    }

    @Test
    @DisplayName("Начало суток — полночь UTC, а не момент жеста (BR-RECOG-2)")
    void dayStartIsUtcMidnight() {
        assertThat(RecognitionSupply.dayStart(Instant.parse("2026-12-01T23:50:00Z")))
                .as("жест вечером не откладывает пополнение до завтрашнего вечера")
                .isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
    }
}
