package ru.peerflow.standing.domain;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Доля одного подписчика в ставке за период ({@code BR-WORK-3}).
 *
 * <p>Доля бывает двух чисел, и это важно:
 * <ul>
 *   <li>{@code planned} — сколько человек должен заплатить по делению ставки
 *       между подписчиками;</li>
 *   <li>{@code paid} — сколько он платит на самом деле, упёршись в остаток
 *       своей нормы признания.</li>
 * </ul>
 * Разница — недобор, и он показывается, а не снимается молча: подписка
 * остаётся, человек просто платит столько, сколько помещается
 * ({@code BR-WORK-3}).
 *
 * @param memberId подписчик
 * @param planned  доля по делению ставки; положительна
 * @param paid     сколько помещается в норму; от {@code 0} до {@code planned}
 */
public record StandingShare(UUID memberId, long planned, long paid) {

    public StandingShare {
        Objects.requireNonNull(memberId, "подписчик обязателен");
        if (planned < 0) {
            throw new IllegalArgumentException("доля подписки не может быть отрицательной");
        }
        if (paid < 0 || paid > planned) {
            throw new IllegalArgumentException(
                    "оплаченная доля — от нуля до рассчитанной: " + paid + " из " + planned);
        }
    }

    /**
     * Ограничивает платёж остатком нормы признания ({@code BR-WORK-3}).
     *
     * <p>Подписка не снимается: человек продолжает быть подписчиком, и когда
     * норма освободится, доля снова будет покрыта. Ограничение — состояние
     * периода, а не приговор подписке.
     *
     * @param limit сколько помещается в остаток нормы; не отрицательно
     * @return доля с уточнённым платежом
     * @throws IllegalArgumentException если предел отрицателен
     */
    public StandingShare limitedTo(long limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("остаток нормы не может быть отрицательным");
        }
        return new StandingShare(memberId, planned, Math.min(planned, limit));
    }

    /**
     * Сколько не хватает этому подписчику до рассчитанной доли.
     *
     * @return недобор; {@code 0}, если доля покрыта
     */
    public long shortfall() {
        return planned - paid;
    }
}
