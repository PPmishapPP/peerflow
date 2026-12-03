package ru.peerflow.recognition.repo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.recognition.domain.RecognitionAccount;

/**
 * Запас признания ({@code BR-RECOG-1}, {@code BR-RECOG-2}).
 *
 * <p>Строка одна на человека: у запаса нет истории, потому что пополнение —
 * не событие, а следствие даты
 * ({@link ru.peerflow.recognition.domain.RecognitionSupply}). История трат
 * живёт в журнале жестов — {@link RecognitionGiftRepository}.
 */
public interface RecognitionAccountRepository extends JpaRepository<RecognitionAccount, UUID> {

    /**
     * Запас одного человека.
     *
     * @param memberId член сообщества
     * @return строка запаса, если признание уже трогали
     */
    @Query("""
            select account
            from RecognitionAccount account
            where account.member.id = :memberId
            """)
    Optional<RecognitionAccount> findByMemberId(UUID memberId);

    /**
     * Запасы набора людей — одним запросом.
     *
     * @param memberIds члены сообщества
     * @return строки запаса для тех, кто его трогал
     */
    @Query("""
            select account
            from RecognitionAccount account
            where account.member.id in :memberIds
            """)
    List<RecognitionAccount> findAllForMembers(Collection<UUID> memberIds);
}
