package ru.peerflow.subtask.repo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.subtask.domain.Subtask;
import ru.peerflow.subtask.domain.SubtaskStage;
import ru.peerflow.task.domain.Task;

/**
 * Доступ к подзадачам ({@code BR-SUB-1} – {@code BR-SUB-11}).
 *
 * <p>Дерево читается одним запросом и собирается в порядке обхода в
 * {@link ru.peerflow.subtask.domain.SubtaskTree}: обход в базе потребовал бы
 * рекурсивного запроса на каждую глубину, а подзадач у задачи немного.
 *
 * <p>Прогресс ветки считается отдельным {@code group by} на весь список задач
 * ({@code BR-SUB-8}): подзапрос в JPQL на каждую строку дал бы N+1, ровно тот,
 * от которого уходим.
 */
public interface SubtaskRepository extends JpaRepository<Subtask, UUID> {

    /**
     * Все подзадачи задачи в порядке создания ({@code BR-SUB-8}).
     *
     * <p>Порядок обхода «родитель раньше ребёнка» задаёт
     * {@link ru.peerflow.subtask.domain.SubtaskTree}: база отдаёт строки
     * ровно в порядке появления.
     *
     * @param task задача
     * @return подзадачи, возможно пустой список
     */
    @Query("""
            select subtask
            from Subtask subtask
            left join fetch subtask.executor
            where subtask.task = :task
            order by subtask.createdAt asc, subtask.id asc
            """)
    List<Subtask> findAllForTask(Task task);

    /**
     * Одна подзадача с задачей и исполнителем.
     *
     * @param id подзадача
     * @return подзадача, если она есть
     */
    @Query("""
            select subtask
            from Subtask subtask
            join fetch subtask.task
            left join fetch subtask.executor
            where subtask.id = :id
            """)
    Optional<Subtask> findByIdWithTask(UUID id);

    /**
     * Сколько подзадач в каждой стадии по набору задач ({@code BR-SUB-8}).
     *
     * @param taskIds задачи списка
     * @return строки «задача — стадия — число»
     */
    @Query("""
            select subtask.task.id as taskId,
                   subtask.stage as stage,
                   count(subtask) as total
            from Subtask subtask
            where subtask.task.id in :taskIds
            group by subtask.task.id, subtask.stage
            """)
    List<SubtaskStageCount> countByStage(Collection<UUID> taskIds);

    /**
     * Подзадачи, которые человек исполняет ({@code BR-SUB-11}).
     *
     * <p>Пустой {@code executor_id} значит «исполняет действующий лидер
     * задачи» ({@code BR-SUB-3}), поэтому сюда попадают и подзадачи без явного
     * исполнителя, если человек сейчас ведёт их задачу. Иначе профиль не
     * показывал бы работу, которую человек на самом деле делает.
     *
     * @param memberId человек
     * @return подзадачи, сначала открытые и свежие
     */
    @Query("""
            select subtask
            from Subtask subtask
            join fetch subtask.task task
            join fetch task.proposal
            left join fetch subtask.executor
            where subtask.executor.id = :memberId
               or (subtask.executor is null and exists (
                    select mandate
                    from LeaderMandate mandate
                    where mandate.task = task
                      and mandate.leader.id = :memberId
                      and mandate.endedAt is null))
            order by subtask.stage asc, subtask.createdAt desc, subtask.id desc
            """)
    List<Subtask> findExecutedBy(UUID memberId);

    /**
     * Заголовки подзадач для витрины репутации ({@code BR-RECOG-4}).
     *
     * <p>Три поля, а не сущности: витрине нужен заголовок работы и задача, в
     * которой эта работа живёт, — по записи человек переходит к подзадаче, а
     * её адрес начинается с задачи ({@code BR-WEB-8}). Тянуть ради этого
     * дерево с исполнителем и отчётами незачем.
     *
     * @param ids подзадачи
     * @return тройки «идентификатор подзадачи — заголовок — задача»
     */
    @Query("""
            select subtask.id as id, subtask.title as title, subtask.task.id as taskId
            from Subtask subtask
            where subtask.id in :ids
            """)
    List<Object[]> titlesOf(Collection<UUID> ids);

    /**
     * Строка подсчёта прогресса ветки: сколько подзадач задачи в стадии.
     *
     * @param taskId задача
     * @param stage  стадия
     * @param total  число подзадач
     */
    interface SubtaskStageCount {

        UUID getTaskId();

        SubtaskStage getStage();

        long getTotal();
    }
}
