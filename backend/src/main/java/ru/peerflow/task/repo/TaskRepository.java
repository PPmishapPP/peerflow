package ru.peerflow.task.repo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.community.domain.Community;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;

/**
 * Доступ к задачам ({@code BR-TASK-1}–{@code BR-TASK-5}).
 *
 * <p>Задача всегда читается вместе с предложением: список и карточка
 * показывают и потолок бюджета, и переход к обсуждению
 * ({@code BR-TASK-2}), а «ленивая» подгрузка на каждую строку списка дала бы
 * N+1.
 */
public interface TaskRepository extends JpaRepository<Task, UUID> {

    /**
     * Задачи сообщества в заданных стадиях.
     *
     * @param community сообщество
     * @param stages    интересующие стадии
     * @return задачи, возможно пустой список
     */
    @Query("""
            select task
            from Task task
            join fetch task.proposal
            where task.community = :community and task.stage in :stages
            """)
    List<Task> findAllForCommunity(Community community, Collection<TaskStage> stages);

    /**
     * Задача по предложению ({@code BR-TASK-1}).
     *
     * <p>Предложение читается сразу: задача без потолка бесполезна, а
     * «ленивая» подгрузка рвала бы связь за пределами транзакции.
     *
     * @param proposalId предложение
     * @return задача, если решение уже принято
     */
    @Query("""
            select task
            from Task task
            join fetch task.proposal
            where task.proposal.id = :proposalId
            """)
    Optional<Task> findByProposalId(UUID proposalId);

    /**
     * Задача с предложением — для карточки и правил мандата.
     *
     * @param id задача
     * @return задача, если она есть
     */
    @Query("""
            select task
            from Task task
            join fetch task.proposal
            where task.id = :id
            """)
    Optional<Task> findByIdWithProposal(UUID id);

    /**
     * Заголовки задач для витрины репутации ({@code BR-RECOG-4}).
     *
     * <p>Только два поля, а не сущности: витрине нужен заголовок работы, а
     * тянуть ради него задачи с предложениями и сообществами — лишняя работа
     * на каждой строке профиля.
     *
     * @param ids задачи
     * @return пары «идентификатор задачи — тема предложения»
     */
    @Query("""
            select task.id as id, task.proposal.title as title
            from Task task
            where task.id in :ids
            """)
    List<Object[]> titlesOf(Collection<UUID> ids);
}
