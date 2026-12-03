package ru.peerflow.standing.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.standing.domain.StandingComplaint;
import ru.peerflow.standing.domain.StandingComplaintVote;

/**
 * Голоса по претензии ({@code BR-VOTE-17}).
 *
 * <p>Один голос на человека — уникальность в базе; чтение нужно, чтобы
 * повторный голос менял прежний, а не добавлял второй.
 */
public interface StandingComplaintVoteRepository
        extends JpaRepository<StandingComplaintVote, UUID> {

    /**
     * Все голоса по претензии.
     *
     * @param complaint претензия
     * @return голоса
     */
    @Query("""
            select vote
            from StandingComplaintVote vote
            where vote.complaint = :complaint
            """)
    List<StandingComplaintVote> findAllForComplaint(StandingComplaint complaint);

    /**
     * Голос конкретного человека по претензии.
     *
     * @param complaint претензия
     * @param memberId  аккаунт
     * @return голос, если он уже подан
     */
    @Query("""
            select vote
            from StandingComplaintVote vote
            where vote.complaint = :complaint
              and vote.member.id = :memberId
            """)
    Optional<StandingComplaintVote> findFor(StandingComplaint complaint, UUID memberId);
}
