package ru.peerflow.report.domain;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Календарный месяц денежного бюджета постоянной работы
 * ({@code BR-BUDGET-14}).
 *
 * <p>Месяц — правило, а не свойство конкретного запроса: остаток, проверка
 * траты и карточка должны считать границу одинаково. Поэтому она живёт в одном
 * месте, а не повторяется в каждом сервисе.
 *
 * <p>Месяц календарный по UTC и не делится по дням: работа, принятая 20-го
 * числа, получает полную сумму месяца, а непотраченный остаток сгорает на
 * границе следующего месяца, а не переносится.
 */
public final class BudgetMonth {

    private BudgetMonth() {
    }

    /**
     * Начало календарного месяца, к которому относится момент.
     *
     * @param now момент
     * @return полночь первого числа месяца по UTC
     */
    public static Instant startOf(Instant now) {
        Objects.requireNonNull(now, "момент обязателен");
        return now.atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1)
                .atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    /**
     * Начало следующего календарного месяца — граница, на которой остаток
     * сгорает.
     *
     * @param now момент
     * @return полночь первого числа следующего месяца по UTC
     */
    public static Instant nextStartOf(Instant now) {
        return startOf(now).atZone(ZoneOffset.UTC).toLocalDate().plusMonths(1)
                .atStartOfDay(ZoneOffset.UTC).toInstant();
    }
}
