package ru.peerflow.proposal.repo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.proposal.domain.ProposalPoll;
import ru.peerflow.proposal.domain.ProposalPollVote;

/**
 * Доступ к совещательным опросам описания ({@code BR-POLL-1}–{@code BR-POLL-4}).
 *
 * <p>Опросы в список предложений не тянутся: строке списка они не нужны
 * ({@code design.md}, решение 6). Читаются они только для карточки, и тогда —
 * двумя запросами: варианты и ответы отдельно. Один запрос с двумя коллекциями
 * дал бы декартово произведение «вариант × ответ», а {@code join fetch} двух
 * {@code List} Hibernate вообще запрещает.
 */
public interface ProposalPollRepository extends JpaRepository<ProposalPoll, UUID> {

    /**
     * Опросы предложения вместе с вариантами, в порядке создания.
     *
     * @param proposalId предложение
     * @return опросы с загруженными вариантами
     */
    @Query("""
            select distinct poll
            from ProposalPoll poll
            left join fetch poll.options
            where poll.proposal.id = :proposalId
            order by poll.createdAt asc
            """)
    List<ProposalPoll> findAllForProposal(UUID proposalId);

    /**
     * Опрос предложения по ключу из якоря.
     *
     * @param proposalId предложение
     * @param pollKey    ключ
     * @return опрос, если он есть
     */
    @Query("""
            select poll
            from ProposalPoll poll
            left join fetch poll.options
            where poll.proposal.id = :proposalId and poll.pollKey = :pollKey
            """)
    Optional<ProposalPoll> findByProposalAndKey(UUID proposalId, String pollKey);

    /**
     * Ответы на опросы — одним запросом.
     *
     * @param pollIds опросы предложения
     * @return ответы с загруженными вариантами
     */
    @Query("""
            select vote
            from ProposalPollVote vote
            join fetch vote.option
            where vote.poll.id in :pollIds
            """)
    List<ProposalPollVote> votesOf(Collection<UUID> pollIds);
}
