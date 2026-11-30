package ru.peerflow.legitimacy.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.legitimacy.domain.Candidacy;
import ru.peerflow.proposal.domain.Proposal;

/**
 * Доступ к кандидатурам по предложению ({@code BR-LEADER-1},
 * {@code BR-LEADER-2}).
 *
 * <p>Читаем сразу с аккаунтами: имена кандидатов нужны в каждом ответе, и
 * «ленивая» подгрузка на кандидата дала бы N+1.
 */
public interface CandidacyRepository extends JpaRepository<Candidacy, UUID> {

    /**
     * Все кандидатуры предложения.
     *
     * @param proposal предложение
     * @return кандидаты в порядке выдвижения
     */
    @Query("""
            select candidacy
            from Candidacy candidacy
            join fetch candidacy.member
            where candidacy.proposal = :proposal
            order by candidacy.createdAt, candidacy.id
            """)
    List<Candidacy> findAllForProposal(Proposal proposal);

    /**
     * Кандидатура конкретного члена по предложению.
     *
     * @param proposal предложение
     * @param memberId член сообщества
     * @return кандидатура, если человек выдвигался
     */
    @Query("""
            select candidacy
            from Candidacy candidacy
            where candidacy.proposal = :proposal
              and candidacy.member.id = :memberId
            """)
    Optional<Candidacy> findForProposalAndMember(Proposal proposal, UUID memberId);
}
