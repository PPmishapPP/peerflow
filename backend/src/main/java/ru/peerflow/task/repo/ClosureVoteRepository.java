package ru.peerflow.task.repo;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.task.domain.ClosureVote;
import ru.peerflow.task.domain.Task;

/**
 * Голоса «выполнено / не выполнено» по задаче ({@code BR-VOTE-5},
 * {@code BR-OVER-9}, {@code BR-LIFE-9}).
 *
 * <p>Голосующих подгружаем сразу: сводка и «мой голос» читаются на каждом
 * показе карточки закрытия, и «ленивая» подгрузка на голос дала бы N+1.
 */
public interface ClosureVoteRepository extends JpaRepository<ClosureVote, UUID> {

    /**
     * Все голоса задачи.
     *
     * @param task задача
     * @return голоса в порядке подачи
     */
    @Query("""
            select vote
            from ClosureVote vote
            join fetch vote.voter
            where vote.task = :task
            order by vote.createdAt, vote.id
            """)
    List<ClosureVote> findAllForTask(Task task);

    /**
     * Голоса задач — одним запросом.
     *
     * <p>Нужно списку задач: считать «сколько выполнено» отдельным запросом на
     * каждую строку — это N+1 на самом частом экране.
     *
     * @param tasks задачи
     * @return голоса всех задач
     */
    @Query("""
            select vote
            from ClosureVote vote
            join fetch vote.voter
            where vote.task in :tasks
            """)
    List<ClosureVote> findAllForTasks(Collection<Task> tasks);
}
