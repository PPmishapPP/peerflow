package ru.peerflow.task.service;

import java.util.Locale;

/**
 * Варианты сортировки списка задач ({@code BR-RANK-4}).
 *
 * <p>У задач своя шкала, отличная от предложений: место задачи определяет цена
 * действующего лидера и новизна, а метки предложения на порядок не переносятся
 * ({@code BR-RANK-6}). Поэтому и вариант сортировки — отдельный тип, а не
 * переиспользованный {@link ru.peerflow.proposal.service.ProposalSort}.
 */
public enum TaskSort {

    /**
     * По цене действующего лидера, от большей к меньшей
     * ({@code BR-RANK-4}).
     */
    PRICE,

    /** По новизне: свежее сверху ({@code BR-RANK-4}). */
    NEW;

    /**
     * Разбирает значение из запроса.
     *
     * <p>Неизвестное значение — ошибка клиента ({@code 400}), а не молчаливый
     * переход к «по цене»: иначе человек выбрал бы один порядок, а увидел
     * другой ({@code BR-RANK-4}).
     *
     * @param value значение параметра {@code taskSort}; может быть {@code null}
     * @return вариант сортировки; по умолчанию «по цене»
     * @throws IllegalArgumentException если значение неизвестно
     */
    public static TaskSort parse(String value) {
        if (value == null || value.isBlank()) {
            return PRICE;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "неизвестная сортировка задач: " + value + ", допустимы PRICE, NEW");
        }
    }
}
