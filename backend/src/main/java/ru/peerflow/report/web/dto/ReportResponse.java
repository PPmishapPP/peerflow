package ru.peerflow.report.web.dto;

import java.util.List;
import java.util.UUID;

/**
 * Отчёт задачи: отчёты, журнал трат и остаток бюджета ({@code BR-LIFE-7},
 * {@code BR-BUDGET-4}, {@code BR-BUDGET-5}).
 *
 * <p>Отчётного формата у трат нет ({@code BR-BUDGET-5}): ответ собирает то, что
 * уже есть — записи о тратах рядом с отчётами. Текст и файлы отчёта теперь
 * принадлежат отчёту, а не обсуждению предложения, поэтому они и есть отчёт о
 * тратах.
 *
 * <p>Остаток бюджета считает сервер: формула «бюджет минус траты действующего
 * лидера» — правило, и повторять её на клиенте значило бы однажды получить
 * разные остатки на двух экранах ({@code BR-WEB-5}).
 *
 * @param taskId     задача
 * @param reports    отчёты в порядке создания ({@code BR-REPORT-1})
 * @param expenses   журнал трат, свежие сверху
 * @param budget     бюджет задачи — цена действующего лидера
 *                   ({@code BR-BUDGET-3}), а пока лидера нет — утверждённый
 *                   потолок ({@code BR-BUDGET-2})
 * @param spent      сколько уже потрачено действующим лидером
 *                   ({@code BR-BUDGET-7})
 * @param remaining  остаток бюджета задачи; не бывает отрицательным
 * @param canReport  может ли текущий человек публиковать отчёт — то есть
 *                   является действующим лидером задачи в работе
 */
public record ReportResponse(
        UUID taskId,
        List<ReportEntry> reports,
        List<BudgetExpenseResponse> expenses,
        long budget,
        long spent,
        long remaining,
        boolean canReport
) {
}
