package ru.peerflow.report.repo;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.report.domain.ReportComment;

/**
 * Доступ к комментариям отчётов ({@code BR-REPORT-2}, {@code BR-DISC-8}).
 *
 * <p>Комментарий читается с автором, родителем и метками: ветка показывает и
 * ответ лидера, и счётчики, и «мою» метку. Порядок при этом задаёт домен —
 * правило значимости должно жить в одном месте ({@code BR-REL-3}).
 */
public interface ReportCommentRepository extends JpaRepository<ReportComment, UUID> {

    /**
     * Один комментарий с автором, родителем и метками.
     *
     * @param id комментарий
     * @return комментарий, если он есть
     */
    @Query("""
            select distinct comment
            from ReportComment comment
            join fetch comment.author
            left join fetch comment.parent
            left join fetch comment.reactions reaction
            left join fetch reaction.member
            where comment.id = :id
            """)
    Optional<ReportComment> findByIdWithDetails(UUID id);
}
