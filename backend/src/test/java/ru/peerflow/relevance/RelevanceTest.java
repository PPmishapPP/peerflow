package ru.peerflow.relevance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.peerflow.relevance.domain.Relevance;

/**
 * Правило значимости и порядок очереди на внимание ({@code BR-REL-2},
 * {@code BR-REL-3}, {@code BR-LIMIT-7}).
 *
 * <p>Юнит-тесты, без Spring и базы: порядок — чистая функция от числа меток,
 * момента создания и момента чтения, и проверять её через сервис значило бы
 * зависеть от чужих слоёв.
 *
 * <p>Момент чтения здесь — параметр, а не {@code Instant.now()}: иначе границу
 * окна нельзя было бы проверить точно, и тест «ровно на пяти часах» зависел бы
 * от скорости прогона.
 */
class RelevanceTest {

    private static final Duration WINDOW = Duration.ofHours(5);
    private static final Instant CREATED = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant FRESH = CREATED.plus(Duration.ofMinutes(1));

    @Test
    @DisplayName("Значимость — «вверх» минус «вниз» (BR-REL-2)")
    void scoreIsUpMinusDown() {
        assertThat(Relevance.of(3, 1, CREATED, FRESH, WINDOW).score()).isEqualTo(2);
        assertThat(Relevance.of(0, 2, CREATED, FRESH, WINDOW).score()).isEqualTo(-2);
        assertThat(Relevance.of(0, 0, CREATED, FRESH, WINDOW).score()).isZero();
    }

    @Test
    @DisplayName("Ноль меток — это ожидание оценки (BR-REL-3)")
    void noMarksMeansWaiting() {
        assertThat(Relevance.of(0, 0, CREATED, FRESH, WINDOW).waitingForReview()).isTrue();
    }

    @Test
    @DisplayName("Любая метка выводит из блока ожидания (BR-REL-3)")
    void anyMarkLeavesWaiting() {
        assertThat(Relevance.of(1, 0, CREATED, FRESH, WINDOW).waitingForReview()).isFalse();
        assertThat(Relevance.of(0, 1, CREATED, FRESH, WINDOW).waitingForReview()).isFalse();
    }

    @Test
    @DisplayName("Спорное +2/−2 оценено, хотя перевес ноль (BR-REL-2)")
    void zeroScoreIsNotWaiting() {
        Relevance neutral = Relevance.of(2, 2, CREATED, FRESH, WINDOW);

        assertThat(neutral.score()).isZero();
        assertThat(neutral.waitingForReview())
                .as("ноль меток и нулевой перевес — разные состояния")
                .isFalse();
    }

    @Test
    @DisplayName("Ровно на пяти часах окно уже закрыто (BR-REL-3)")
    void windowBoundaryIsExclusive() {
        Instant exactlyFive = CREATED.plus(WINDOW);
        Instant almostFive = exactlyFive.minusMillis(1);

        assertThat(Relevance.of(0, 0, CREATED, almostFive, WINDOW).waitingForReview())
                .as("4:59:59.999 — ещё в блоке ожидания")
                .isTrue();
        assertThat(Relevance.of(0, 0, CREATED, exactlyFive, WINDOW).waitingForReview())
                .as("граница принадлежит общему порядку: решение не зависит от микросекунд")
                .isFalse();
    }

    @Test
    @DisplayName("Окно берётся из конфигурации, а не из кода (BR-LIMIT-7)")
    void windowIsConfigurable() {
        Instant twoHoursLater = CREATED.plus(Duration.ofHours(2));

        assertThat(Relevance.of(0, 0, CREATED, twoHoursLater, Duration.ofHours(5))
                .waitingForReview()).isTrue();
        assertThat(Relevance.of(0, 0, CREATED, twoHoursLater, Duration.ofMinutes(90))
                .waitingForReview()).isFalse();
    }

    @Test
    @DisplayName("Отрицательное число меток — ошибка, а не тихая арифметика")
    void rejectsNegativeCounts() {
        assertThatThrownBy(() -> Relevance.of(-1, 0, CREATED, FRESH, WINDOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Relevance.of(0, -1, CREATED, FRESH, WINDOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Блок ожидания выше оценённых, внутри — раньше созданное выше (BR-REL-3)")
    void waitingBlockGoesFirstOldestFirst() {
        Relevance rated = Relevance.of(5, 0, CREATED, FRESH, WINDOW);
        Relevance older = Relevance.of(0, 0, CREATED, FRESH, WINDOW);
        Relevance newer = Relevance.of(0, 0, CREATED.plusSeconds(60), FRESH, WINDOW);

        assertThat(sorted(List.of(rated, newer, older)))
                .as("очередь внимания выше витрины, внутри — по дате создания")
                .containsExactly(older, newer, rated);
    }

    @Test
    @DisplayName("У оценённых выше большая значимость, включая отрицательную (BR-REL-2)")
    void ratedSortedByScoreDescending() {
        Relevance best = Relevance.of(3, 0, CREATED, FRESH, WINDOW);
        Relevance neutral = Relevance.of(1, 1, CREATED, FRESH, WINDOW);
        Relevance worst = Relevance.of(0, 2, CREATED, FRESH, WINDOW);

        assertThat(sorted(List.of(worst, neutral, best)))
                .containsExactly(best, neutral, worst);
    }

    @Test
    @DisplayName("При равной значимости выше более раннее (BR-REL-3)")
    void equalScoreBreaksByEarlierDate() {
        Relevance earlier = Relevance.of(1, 0, CREATED, FRESH, WINDOW);
        Relevance later = Relevance.of(1, 0, CREATED.plusSeconds(60), FRESH, WINDOW);

        assertThat(sorted(List.of(later, earlier)))
                .as("довод, проверенный временем, выше свежего")
                .containsExactly(earlier, later);
    }

    @Test
    @DisplayName("Порядок детерминирован: тот же набор даёт тот же порядок")
    void orderIsDeterministic() {
        List<Relevance> input = List.of(
                Relevance.of(0, 0, CREATED.plusSeconds(2), FRESH, WINDOW),
                Relevance.of(2, 0, CREATED, FRESH, WINDOW),
                Relevance.of(0, 0, CREATED, FRESH, WINDOW));

        assertThat(sorted(input)).isEqualTo(sorted(input));
    }

    @Test
    @DisplayName("Истёкшее окно ставит неоценённое в общий порядок со значимостью 0 (BR-REL-3)")
    void expiredUnratedJoinsRatedOrder() {
        Instant sixHours = CREATED.plus(Duration.ofHours(6));
        Relevance expired = Relevance.of(0, 0, CREATED, sixHours, WINDOW);
        Relevance supported = Relevance.of(1, 0, CREATED, sixHours, WINDOW);

        assertThat(expired.waitingForReview()).isFalse();
        assertThat(expired.score()).isZero();
        assertThat(sorted(List.of(expired, supported)))
                .as("второго шанса всплыть без меток нет")
                .containsExactly(supported, expired);
    }

    private List<Relevance> sorted(List<Relevance> values) {
        List<Relevance> copy = new ArrayList<>(values);
        copy.sort(Relevance.ORDER);
        return copy;
    }
}
