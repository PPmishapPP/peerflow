package ru.peerflow.reputation.repo;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.reputation.domain.ReputationEntry;

/**
 * Доступ к журналу репутации ({@code BR-REP-1}, {@code BR-REP-2}).
 *
 * <p>Сумма считается в базе: она нужна и в списке членов, и рядом с аватаром,
 * и тащить все записи в память, чтобы сложить их, — тот же N+1, только по
 * объёму.
 *
 * <p>Записи читаются отдельно и только там, где нужен провенанс
 * ({@code BR-REP-2}, {@code BR-RECOG-4}): в профиле, а не в списках.
 */
public interface ReputationEntryRepository extends JpaRepository<ReputationEntry, UUID> {

    /**
     * Сумма репутации человека.
     *
     * @param memberId аккаунт
     * @return очки; {@code 0}, если начислений не было
     */
    @Query("""
            select coalesce(sum(entry.points), 0)
            from ReputationEntry entry
            where entry.member.id = :memberId
            """)
    long sumForMember(UUID memberId);

    /**
     * Суммы репутации для набора людей — одним запросом.
     *
     * @param memberIds аккаунты
     * @return пары «аккаунт + сумма»
     */
    @Query("""
            select entry.member.id, sum(entry.points)
            from ReputationEntry entry
            where entry.member.id in :memberIds
            group by entry.member.id
            """)
    List<Object[]> sumForMembers(Collection<UUID> memberIds);

    /**
     * Записи репутации человека — сначала свежие ({@code BR-REP-2}).
     *
     * <p>Дающий и задача читаются сразу: витрина показывает «кто и за какую
     * работу», и ленивая подгрузка на каждую строку дала бы N+1.
     *
     * @param memberId аккаунт
     * @return записи в обратном порядке времени
     */
    @Query("""
            select entry
            from ReputationEntry entry
            left join fetch entry.gift gift
            left join fetch gift.from
            left join fetch gift.to
            left join fetch entry.task
            where entry.member.id = :memberId
            order by entry.createdAt desc, entry.id desc
            """)
    List<ReputationEntry> findAllForMember(UUID memberId);
}
