package ru.peerflow.legitimacy.repo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.task.domain.Task;

/**
 * Доступ к мандатам лидеров ({@code BR-LEGIT-4}, {@code BR-LEADER-9},
 * {@code BR-LEADER-10}).
 *
 * <p>Действующий мандат у задачи один — это гарантирует частичный уникальный
 * индекс в базе. История мандатов читается отдельно: она объясняет, почему
 * лидер сменился ({@code BR-LEADER-6}).
 */
public interface LeaderMandateRepository extends JpaRepository<LeaderMandate, UUID> {

    /**
     * Действующий мандат задачи.
     *
     * @param task задача
     * @return мандат, если задача кому-то поручена
     */
    @Query("""
            select mandate
            from LeaderMandate mandate
            join fetch mandate.leader
            where mandate.task = :task
              and mandate.endedAt is null
            """)
    Optional<LeaderMandate> findActive(Task task);

    /**
     * Действующие мандаты набора задач — одним запросом.
     *
     * @param tasks задачи
     * @return мандаты, у которых ещё нет даты завершения
     */
    @Query("""
            select mandate
            from LeaderMandate mandate
            join fetch mandate.leader
            join fetch mandate.task
            where mandate.task in :tasks
              and mandate.endedAt is null
            """)
    List<LeaderMandate> findActiveFor(Collection<Task> tasks);

    /**
     * Вся история мандатов задачи.
     *
     * @param task задача
     * @return мандаты в порядке выдачи
     */
    @Query("""
            select mandate
            from LeaderMandate mandate
            join fetch mandate.leader
            where mandate.task = :task
            order by mandate.startedAt, mandate.id
            """)
    List<LeaderMandate> findAllForTask(Task task);
}
