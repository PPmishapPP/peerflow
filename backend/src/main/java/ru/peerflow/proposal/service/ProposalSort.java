package ru.peerflow.proposal.service;

/**
 * Варианты сортировки списка предложений ({@code BR-RANK-4}).
 *
 * <p>Сортировку выбирает человек на экране, но сам порядок считает сервер:
 * правило «по делу» одно на всех ({@code BR-REL-2}), и дублировать его
 * на клиенте нельзя.
 */
public enum ProposalSort {

    /**
     * «По делу»: сверху ждущие оценки, затем по значимости меток
     * ({@code BR-RANK-6}).
     */
    RELEVANT,

    /** По размеру бюджета, от большего к меньшему ({@code BR-RANK-4}). */
    BUDGET,

    /** По новизне: свежее сверху ({@code BR-RANK-4}), свежее не тонет. */
    NEW;

    /**
     * Разбирает значение из запроса.
     *
     * <p>Неизвестное значение — ошибка клиента ({@code 400}), а не молчаливый
     * переход к «По делу»: иначе человек выбрал бы один порядок, а увидел
     * другой.
     *
     * @param value значение параметра {@code sort}; может быть {@code null}
     * @return вариант сортировки; по умолчанию «По делу»
     * @throws IllegalArgumentException если значение неизвестно
     */
    public static ProposalSort parse(String value) {
        if (value == null || value.isBlank()) {
            return RELEVANT;
        }
        try {
            return valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "неизвестная сортировка: " + value + ", допустимы RELEVANT, BUDGET, NEW");
        }
    }
}
