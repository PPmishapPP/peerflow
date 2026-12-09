package ru.peerflow.proposal.repo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.community.domain.Community;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.domain.ProposalStage;

/**
 * Доступ к предложениям ({@code BR-OVER-2}, {@code BR-LIFE-1}).
 *
 * <p>Читаем сразу с автором, голосами и метками «по делу»: список и карточка
 * всегда показывают и автора, и счётчики ({@code BR-RANK-6}), а «ленивая»
 * подгрузка на каждую строку списка дала бы N+1 запрос. Голосующих внутри
 * голосов тоже подгружаем — без них нельзя посчитать уникальных участников.
 *
 * <p>Сортировка по значимости в SQL не выражается честно: значимость — функция
 * от меток и времени создания, и её формула должна жить в одном месте — в
 * правиле значимости ({@link Proposal#relevance(java.time.Instant,
 * java.time.Duration)}). Поэтому из базы приходят все нужные предложения, а
 * порядок задаёт сервис.
 *
 * <p>Изображения и опросы в этот запрос намеренно не входят: строке списка они
 * не нужны, а {@code join fetch} на две коллекции сразу дал бы декартово
 * произведение и тот самый N+1 по объёму. Их читает отдельный запрос карточки
 * ({@link #findByIdWithFormat(java.util.UUID)}).
 */
public interface ProposalRepository extends JpaRepository<Proposal, UUID> {

    /**
     * Предложения сообщества в заданных стадиях.
     *
     * <p>Стадии передаются параметром, а не перечислением в тексте запроса:
     * так список стадий меняется в одном месте — в сервисе.
     *
     * @param community сообщество
     * @param stages    интересующие стадии
     * @return предложения, возможно пустой список
     */
    @Query("""
            select distinct proposal
            from Proposal proposal
            join fetch proposal.author
            left join fetch proposal.votes vote
            left join fetch vote.voter
            left join fetch proposal.reactions reaction
            left join fetch reaction.member
            where proposal.community = :community and proposal.stage in :stages
            """)
    List<Proposal> findAllForCommunity(Community community, Collection<ProposalStage> stages);

    /**
     * Одно предложение с автором, голосами и метками.
     *
     * @param id идентификатор предложения
     * @return предложение, если оно есть
     */
    @Query("""
            select distinct proposal
            from Proposal proposal
            join fetch proposal.author
            left join fetch proposal.votes vote
            left join fetch vote.voter
            left join fetch proposal.reactions reaction
            left join fetch reaction.member
            where proposal.id = :id
            """)
    Optional<Proposal> findByIdWithVotes(UUID id);
}
