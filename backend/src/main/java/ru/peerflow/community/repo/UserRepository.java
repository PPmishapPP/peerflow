package ru.peerflow.community.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.domain.UserStatus;

/**
 * Доступ к аккаунтам.
 *
 * <p>Логин уникален ({@link #findByLogin(String)}), а подсчёт членов сообщества
 * нужен порогу приёма: «за» должно быть не меньше 30% принятых членов
 * ({@code BR-JOIN-5}, {@code BR-LIMIT-3}). Список действующих членов —
 * содержание раздела «Члены» ({@code BR-JOIN-8}).
 */
public interface UserRepository extends JpaRepository<User, UUID> {

    /**
     * Ищет аккаунт по логину — основа входа ({@code BR-JOIN-1}).
     *
     * @param login логин
     * @return аккаунт, если такой логин зарегистрирован
     */
    Optional<User> findByLogin(String login);

    /**
     * Проверяет, занят ли логин.
     *
     * @param login логин
     * @return {@code true}, если логин уже зарегистрирован
     */
    boolean existsByLogin(String login);

    /**
     * Считает действующих членов сообщества.
     *
     * <p>Удалённые аккаунты не считаются ({@code BR-PRIV-2}) — они больше не
     * голосуют, поэтому не должны раздувать базу для порога приёма.
     *
     * @param community сообщество
     * @return количество активных членов
     */
    long countByCommunityAndStatus(Community community, UserStatus status);

    /**
     * Действующие члены сообщества — для раздела «Члены» ({@code BR-JOIN-8}).
     *
     * <p>Одна выборка на весь список: строка показывает фото, имя, описание и
     * репутацию, и «ленивая» подгрузка каждого профиля дала бы N+1 на самом
     * простом экране. Репутации здесь нет — она живёт в своём журнале и
     * читается владельцем правила ({@code BR-REP-2}).
     *
     * <p>Условие по статусу, а не фильтрация в памяти: удалённый аккаунт
     * остаётся строкой в базе ({@code BR-PRIV-2}), но в составе сообщества его
     * быть не должно ({@code BR-JOIN-8}).
     *
     * @param community сообщество
     * @param status    интересующее состояние аккаунта
     * @return аккаунты в устойчивом порядке по имени
     */
    @Query("""
            select member
            from User member
            where member.community = :community and member.status = :status
            order by member.displayName, member.id
            """)
    List<User> findAllForCommunity(Community community, UserStatus status);
}
