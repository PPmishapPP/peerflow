package ru.peerflow.task.service;

import java.util.Comparator;
import java.util.Locale;

import ru.peerflow.task.domain.Task;

/**
 * Варианты сортировки списка задач ({@code BR-RANK-4}).
 *
 * <p>У задач своя шкала, отличная от предложений: место задачи определяет цена
 * действующего лидера и новизна, а метки предложения на порядок не переносятся
 * ({@code BR-RANK-6}). Поэтому и вариант сортировки — отдельный тип, а не
 * переиспользованный {@link ru.peerflow.proposal.service.ProposalSort}.
 *
 * <p>Порядок живёт здесь, а не в сервисе списка: задач теперь два входа —
 * раздел «Задачи» и профиль, — и правило «как упорядочены задачи» не должно
 * существовать в двух копиях.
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

    /**
     * Порядок задач для этого варианта ({@code BR-RANK-4}).
     *
     * <p>Метки предложения сюда не приходят вовсе ({@code BR-RANK-6}): у задачи
     * своя метрика — цена действующего лидера. Задачи без лидера при сортировке
     * по цене идут последними: у них цены нет, и ставить их выше дешёвых
     * значило бы выдавать отсутствие лидера за преимущество.
     *
     * <p>При равенстве метрики порядок добивается по времени создания: иначе
     * две одинаковые задачи «прыгали» бы между запросами.
     *
     * @return компаратор задач
     */
    public Comparator<Task> comparator() {
        Comparator<Task> byNewest =
                Comparator.comparing(Task::getCreatedAt).reversed();
        return switch (this) {
            case PRICE -> Comparator
                    .comparing(Task::getTaskBudget,
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(byNewest);
            case NEW -> byNewest;
        };
    }
}
