package ru.peerflow.standing.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.standing.domain.StandingPeriod;
import ru.peerflow.task.domain.Task;

/**
 * Подтверждённые периоды постоянной работы ({@code BR-WORK-4},
 * {@code BR-WORK-5}).
 *
 * <p>Уникальность {@code (task_id, period_start)} делает подтверждение
 * идемпотентным; чтение периода нужно, чтобы не создавать вторую отметку и не
 * платить за сутки дважды.
 */
public interface StandingPeriodRepository extends JpaRepository<StandingPeriod, UUID> {

    /**
     * Периоды работы в порядке времени.
     *
     * @param task работа
     * @return подтверждённые периоды
     */
    @Query("""
            select period
            from StandingPeriod period
            join fetch period.holder
            where period.task = :task
            order by period.periodStart
            """)
    List<StandingPeriod> findAllForTask(Task task);

    /**
     * Период работы по началу суток.
     *
     * @param task        работа
     * @param periodStart полночь UTC
     * @return период, если он уже подтверждён
     */
    Optional<StandingPeriod> findByTaskAndPeriodStart(Task task, java.time.Instant periodStart);

    /**
     * Когда держатель последний раз подтверждал продолжение.
     *
     * @param task работа
     * @return последний период, если он был
     */
    @Query("""
            select period
            from StandingPeriod period
            where period.task = :task
            order by period.periodStart desc
            """)
    List<StandingPeriod> findRecentForTask(Task task);
}
