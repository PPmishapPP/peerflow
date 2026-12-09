package ru.peerflow.proposal.repo;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.proposal.domain.ProposalImage;

/**
 * Доступ к изображениям описания ({@code BR-FORMAT-3}).
 *
 * <p>Файл загружается до внесения предложения и привязывается к нему при
 * создании ({@code design.md}, решение 3). Поэтому ищутся и непривязанные
 * записи — по автору загрузки.
 */
public interface ProposalImageRepository extends JpaRepository<ProposalImage, UUID> {

    /**
     * Изображения предложения в порядке загрузки.
     *
     * @param proposalId предложение
     * @return изображения, возможно пустой список
     */
    List<ProposalImage> findByProposalIdOrderByCreatedAtAsc(UUID proposalId);

    /**
     * Загруженные автором картинки по их идентификаторам.
     *
     * <p>Одна выборка на внесение предложения: иначе каждая картинка читалась
     * бы отдельным запросом.
     *
     * @param ids идентификаторы из якорей описания
     * @return найденные изображения
     */
    @Query("select image from ProposalImage image where image.id in :ids")
    List<ProposalImage> findAllByIdIn(Collection<UUID> ids);
}
