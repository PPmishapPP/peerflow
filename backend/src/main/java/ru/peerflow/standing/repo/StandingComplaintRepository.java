package ru.peerflow.standing.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.standing.domain.StandingComplaint;
import ru.peerflow.task.domain.Task;

/**
 * Претензии к постоянной работе ({@code BR-WORK-6}, {@code BR-VOTE-17}).
 *
 * <p>Открытая претензия у работы одна — это гарантирует частичный уникальный
 * индекс в базе. История претензий читается отдельно: она объясняет, почему
 * оплата за какие-то периоды не начислена.
 */
public interface StandingComplaintRepository extends JpaRepository<StandingComplaint, UUID> {

    /**
     * Открытая претензия работы, если она есть.
     *
     * @param task работа
     * @return претензия без решения
     */
    @Query("""
            select complaint
            from StandingComplaint complaint
            where complaint.task = :task
              and complaint.resolvedAt is null
            """)
    Optional<StandingComplaint> findOpen(Task task);

    /**
     * Все претензии работы в порядке подачи.
     *
     * @param task работа
     * @return претензии
     */
    @Query("""
            select complaint
            from StandingComplaint complaint
            where complaint.task = :task
            order by complaint.openedAt
            """)
    List<StandingComplaint> findAllForTask(Task task);
}
