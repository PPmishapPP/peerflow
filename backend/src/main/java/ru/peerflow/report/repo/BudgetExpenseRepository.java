package ru.peerflow.report.repo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.report.domain.BudgetExpense;
import ru.peerflow.task.domain.Task;

/**
 * Журнал трат бюджета задачи ({@code BR-BUDGET-4}, {@code BR-BUDGET-7}).
 *
 * <p>Остаток бюджета считается суммой по действующему мандату: держать
 * отдельный счётчик значило бы согласовывать два источника правды, а сумма
 * всегда объяснима. Журнал читается по задаче — прошлые попытки остаются
 * видимыми как история.
 */
public interface BudgetExpenseRepository extends JpaRepository<BudgetExpense, UUID> {

    /**
     * Траты задачи, свежие сверху.
     *
     * @param task задача
     * @return записи, возможно пустой список
     */
    @Query("""
            select expense
            from BudgetExpense expense
            join fetch expense.member
            join fetch expense.mandate
            where expense.task = :task
            order by expense.createdAt desc, expense.id desc
            """)
    List<BudgetExpense> findAllForTask(Task task);

    /**
     * Сумма, потраченная в рамках одного мандата ({@code BR-BUDGET-7}).
     *
     * <p>Именно по мандату, а не по задаче: после смены лидера у задачи новая
     * цена и новая попытка, и остаток считается заново. Траты прошлого лидера
     * остаются в журнале как история.
     *
     * @param mandate мандат
     * @return потрачено; {@code 0}, если трат не было
     */
    @Query("""
            select coalesce(sum(expense.amount), 0)
            from BudgetExpense expense
            where expense.mandate = :mandate
            """)
    long totalSpent(LeaderMandate mandate);

    /**
     * Сумма трат работы за календарный месяц ({@code BR-BUDGET-13},
     * {@code BR-BUDGET-14}).
     *
     * <p>Считается по задаче и периоду, а не по мандату: месячный бюджет
     * выделен работе, а не держателю, и после смены держателя посреди месяца
     * новый видит остаток, а не полную сумму заново.
     *
     * @param task  работа
     * @param from  начало месяца включительно
     * @param until начало следующего месяца не включительно
     * @return потрачено за месяц; {@code 0}, если трат не было
     */
    @Query("""
            select coalesce(sum(expense.amount), 0)
            from BudgetExpense expense
            where expense.task = :task
              and expense.createdAt >= :from
              and expense.createdAt < :until
            """)
    long totalSpentInMonth(Task task, Instant from, Instant until);
}
