package ru.peerflow.standing.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.community.domain.User;
import ru.peerflow.standing.domain.StandingSubscription;
import ru.peerflow.task.domain.Task;

/**
 * Подписки на постоянную работу ({@code BR-WORK-3}, {@code BR-WORK-4}).
 *
 * <p>Читаются в устойчивом порядке создания: порядок задаёт, кому из
 * подписчиков достанутся доли на единицу больше при делении остатка
 * ({@link ru.peerflow.standing.domain.StandingSplit}).
 */
public interface StandingSubscriptionRepository
        extends JpaRepository<StandingSubscription, UUID> {

    /**
     * Подписки работы в устойчивом порядке.
     *
     * @param task работа
     * @return подписчики в порядке подписки
     */
    @Query("""
            select subscription
            from StandingSubscription subscription
            join fetch subscription.member
            where subscription.task = :task
            order by subscription.createdAt, subscription.id
            """)
    List<StandingSubscription> findAllForTask(Task task);

    /**
     * Подписки работы — только строки, без подписчиков.
     *
     * @param task работа
     * @return подписки
     */
    List<StandingSubscription> findByTask(Task task);

    /**
     * Подписка конкретного человека на работу.
     *
     * @param task   работа
     * @param member подписчик
     * @return подписка, если она есть
     */
    Optional<StandingSubscription> findByTaskAndMember(Task task, User member);

    /**
     * Все подписки человека — для проверки, что сумма не выше нормы
     * ({@code BR-WORK-3}).
     *
     * <p>Берутся только работы в работе: подписка на закончившуюся работу
     * ничего не стоит и не должна занимать норму.
     *
     * @param memberId подписчик
     * @return подписки человека
     */
    @Query("""
            select subscription
            from StandingSubscription subscription
            join fetch subscription.task task1
            join fetch task1.proposal
            where subscription.member.id = :memberId
            """)
    List<StandingSubscription> findAllForMember(UUID memberId);

    /**
     * Число подписчиков работы.
     *
     * @param task работа
     * @return сколько человек подписано
     */
    long countByTask(Task task);
}
