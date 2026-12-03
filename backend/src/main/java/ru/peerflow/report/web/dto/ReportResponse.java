package ru.peerflow.report.web.dto;

import java.util.List;
import java.util.UUID;

/**
 * Отчёт задачи: отчёты, журнал трат и остаток бюджета ({@code BR-LIFE-7},
 * {@code BR-BUDGET-4}, {@code BR-BUDGET-5}, {@code BR-BUDGET-13}).
 *
 * <p>Отчётного формата у трат нет ({@code BR-BUDGET-5}): ответ собирает то, что
 * уже есть — записи о тратах рядом с отчётами. Текст и файлы отчёта теперь
 * принадлежат отчёту, а не обсуждению предложения, поэтому они и есть отчёт о
 * тратах.
 *
 * <p>Остаток бюджета считает сервер: формула «бюджет минус траты» — правило, и
 * повторять её на клиенте значило бы однажды получить разные остатки на двух
 * экранах ({@code BR-WEB-5}). У разовой работы это цена лидера в рамках
 * мандата, у постоянной — месячный бюджет за вычетом трат месяца
 * ({@code BR-BUDGET-14}).
 *
 * <p>{@code budget} и {@code remaining} — {@code Long}, а не {@code long}:
 * работа без денег не показывает «0 ₽», она не показывает бюджет вовсе
 * ({@code BR-BUDGET-12}, {@code BR-WEB-15}). Ноль — это осознанно бесплатная
 * работа, а не отсутствие суммы.
 *
 * @param taskId     задача
 * @param reports    отчёты в порядке создания ({@code BR-REPORT-1})
 * @param expenses   журнал трат, свежие сверху
 * @param budget     бюджет работы или {@code null}, если денег нет: цена
 *                   действующего лидера ({@code BR-BUDGET-3}), а пока лидера
 *                   нет — утверждённый потолок ({@code BR-BUDGET-2}), у
 *                   постоянной — месячный бюджет ({@code BR-BUDGET-13})
 * @param spent      сколько уже потрачено в текущем счёте
 *                   ({@code BR-BUDGET-7}, {@code BR-BUDGET-14})
 * @param remaining  остаток бюджета; при {@code null}-бюджете тоже {@code null}
 * @param canReport  может ли текущий человек публиковать отчёт — то есть
 *                   является действующим лидером задачи в работе
 * @param canSpend   может ли текущий человек тратить: лидер задачи в работе и
 *                   у работы есть бюджет ({@code BR-BUDGET-4})
 */
public record ReportResponse(
        UUID taskId,
        List<ReportEntry> reports,
        List<BudgetExpenseResponse> expenses,
        Long budget,
        long spent,
        Long remaining,
        boolean canReport,
        boolean canSpend
) {
}
