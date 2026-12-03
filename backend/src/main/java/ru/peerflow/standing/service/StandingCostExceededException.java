package ru.peerflow.standing.service;

/**
 * Сумма подписок члена превысила его дневную норму признания
 * ({@code BR-WORK-3}).
 *
 * <p>Это не ошибка ввода данных, а отказ по правилу сообщества: человек уже
 * подписан на столько работ, что ещё одна доля не помещается в норму. Поэтому
 * {@code 409}, а не {@code 400}: данные верны, состояние не позволяет.
 */
public class StandingCostExceededException extends RuntimeException {

    private final long norm;
    private final long required;

    /**
     * @param norm     дневная норма признания
     * @param required сколько заняла бы норма вместе с новой подпиской
     */
    public StandingCostExceededException(long norm, long required) {
        super("подписки не помещаются в норму признания: нужно " + required
                + " в сутки, норма " + norm);
        this.norm = norm;
        this.required = required;
    }

    /**
     * Дневная норма признания.
     *
     * @return норма в единицах
     */
    public long norm() {
        return norm;
    }

    /**
     * Сколько нужно было бы в сутки.
     *
     * @return требуемая сумма подписок
     */
    public long required() {
        return required;
    }
}
