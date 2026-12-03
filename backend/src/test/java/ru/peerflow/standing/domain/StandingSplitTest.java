package ru.peerflow.standing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Деление ставки между подписчиками как чистая функция ({@code BR-WORK-3},
 * {@code BR-WORK-4}).
 *
 * <p>Правило здесь одно, и оно числовое: сумма долей за период ровно равна
 * ставке, а разница между подписчиками — не больше единицы. Проверять это в
 * сервисе значило бы каждый раз поднимать базу ради арифметики, поэтому
 * арифметика проверяется без неё.
 */
class StandingSplitTest {

    private static final long RATE = 100;

    @Test
    @DisplayName("Ставка делится ровно: 100 на 4 по 25 (BR-WORK-3)")
    void dividesEvenly() {
        StandingSplit split = StandingSplit.of(RATE, ids(4));

        assertThat(split.shares())
                .extracting(StandingShare::planned)
                .containsExactly(25L, 25L, 25L, 25L);
        assertThat(split.covered()).isEqualTo(RATE);
        assertThat(split.shortfall()).isZero();
    }

    @Test
    @DisplayName("Двенадцать подписчиков при ставке 100: сумма долей 100 (BR-WORK-3)")
    void twelveSubscribersCoverRate() {
        StandingSplit split = StandingSplit.of(RATE, ids(12));

        assertThat(split.covered()).isEqualTo(RATE);
        assertThat(split.shortfall()).isZero();
        // 100 = 8 * 12 + 4: четверо платят 9, остальные 8. Разница — единица.
        assertThat(split.shares())
                .extracting(StandingShare::planned)
                .containsExactly(
                        9L, 9L, 9L, 9L,
                        8L, 8L, 8L, 8L,
                        8L, 8L, 8L, 8L);
    }

    @Test
    @DisplayName("Тринадцать подписчиков при ставке 100: недобора нет (BR-WORK-3)")
    void thirteenSubscribersHaveNoShortfall() {
        StandingSplit split = StandingSplit.of(RATE, ids(13));

        assertThat(split.shares()).hasSize(13);
        assertThat(split.covered()).isEqualTo(RATE);
        assertThat(split.shortfall()).isZero();
        // 100 = 7 * 13 + 9: девять платят 8, четверо — 7.
        assertThat(split.shares().get(0).planned()).isEqualTo(8L);
        assertThat(split.shares().get(12).planned()).isEqualTo(7L);
    }

    @Test
    @DisplayName("Разница между долями не больше единицы (BR-WORK-3)")
    void sharesDifferByAtMostOne() {
        StandingSplit split = StandingSplit.of(97, ids(11));

        long min = split.shares().stream().mapToLong(StandingShare::planned).min().orElseThrow();
        long max = split.shares().stream().mapToLong(StandingShare::planned).max().orElseThrow();
        assertThat(max - min).isLessThanOrEqualTo(1);
        assertThat(split.covered()).isEqualTo(97);
    }

    @Test
    @DisplayName("Подписчиков нет — недобор равен ставке (BR-WORK-4)")
    void noSubscribersMeansFullShortfall() {
        StandingSplit split = StandingSplit.of(RATE, List.of());

        assertThat(split.shares()).isEmpty();
        assertThat(split.covered()).isZero();
        assertThat(split.shortfall()).isEqualTo(RATE);
    }

    @Test
    @DisplayName("Остаток нормы сокращает платёж, но подписку не снимает (BR-WORK-3)")
    void limitCutsPaymentNotSubscription() {
        UUID member = UUID.randomUUID();
        StandingShare share = new StandingShare(member, 50, 50);

        StandingShare limited = share.limitedTo(10);

        assertThat(limited.memberId()).isEqualTo(member);
        assertThat(limited.planned()).isEqualTo(50L);
        assertThat(limited.paid()).isEqualTo(10L);
        assertThat(limited.shortfall()).isEqualTo(40L);
    }

    @Test
    @DisplayName("Предел больше доли не увеличивает платёж (BR-WORK-3)")
    void limitAboveShareDoesNothing() {
        StandingShare share = new StandingShare(UUID.randomUUID(), 30, 30);

        assertThat(share.limitedTo(100).paid()).isEqualTo(30L);
    }

    @Test
    @DisplayName("Доля одного человека находится по id (BR-WORK-3)")
    void findsShareOfMember() {
        List<UUID> members = ids(3);
        StandingSplit split = StandingSplit.of(RATE, members);

        assertThat(split.shareOf(members.get(0)).planned()).isEqualTo(34L);
        assertThat(split.shareOf(members.get(2)).planned()).isEqualTo(33L);
        assertThat(split.shareOf(UUID.randomUUID())).isNull();
    }

    @Test
    @DisplayName("Неположительная ставка — ошибка, а не нулевой недобор (BR-WORK-2)")
    void nonPositiveRateIsRejected() {
        assertThatThrownBy(() -> StandingSplit.of(0, ids(2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ставка");

        assertThatThrownBy(() -> StandingSplit.of(-5, ids(2)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Один подписчик получает всю ставку (BR-WORK-3)")
    void singleSubscriberTakesAll() {
        StandingSplit split = StandingSplit.of(RATE, ids(1));

        assertThat(split.shares()).hasSize(1);
        assertThat(split.shares().get(0).planned()).isEqualTo(RATE);
        assertThat(split.shortfall()).isZero();
    }

    @Test
    @DisplayName("Дважды один и тот же подписчик — ошибка, а не две доли (BR-WORK-3)")
    void duplicateSubscriberIsRejected() {
        UUID member = UUID.randomUUID();

        assertThatThrownBy(() -> StandingSplit.of(RATE, List.of(member, member)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("дважды");
    }

    @Test
    @DisplayName("Оплаченная доля не больше рассчитанной (BR-WORK-3)")
    void paidCannotExceedPlanned() {
        assertThatThrownBy(() -> new StandingShare(UUID.randomUUID(), 10, 11))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StandingShare(UUID.randomUUID(), 10, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static List<UUID> ids(int count) {
        List<UUID> members = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            members.add(UUID.randomUUID());
        }
        return members;
    }
}
