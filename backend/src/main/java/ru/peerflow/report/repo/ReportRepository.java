package ru.peerflow.report.repo;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.report.domain.Report;
import ru.peerflow.task.domain.Task;

/**
 * Доступ к отчётам лидера ({@code BR-LIFE-7}, {@code BR-REPORT-1}).
 *
 * <p>Отчёты читаются сразу с автором, метками и комментариями: страница задачи
 * показывает их вместе, и «ленивая» подгрузка на каждый отчёт дала бы N+1.
 *
 * <p>Порядок — по дате создания и только он: {@code BR-REPORT-1} требует, чтобы
 * метки и комментарии место отчёта не меняли, поэтому сортировать по значимости
 * здесь нельзя даже случайно.
 */
public interface ReportRepository extends JpaRepository<Report, UUID> {

    /**
     * Отчёты задачи в порядке создания ({@code BR-REPORT-1}).
     *
     * @param task задача
     * @return отчёты от ранних к поздним
     */
    @Query("""
            select distinct report
            from Report report
            join fetch report.author
            left join fetch report.reactions reaction
            left join fetch reaction.member
            left join fetch report.comments comment
            left join fetch comment.author
            where report.task = :task
            order by report.createdAt asc, report.id asc
            """)
    List<Report> findAllForTask(Task task);

    /**
     * Один отчёт с автором, метками и комментариями.
     *
     * @param id отчёт
     * @return отчёт, если он есть
     */
    @Query("""
            select distinct report
            from Report report
            join fetch report.author
            left join fetch report.reactions reaction
            left join fetch reaction.member
            left join fetch report.comments comment
            left join fetch comment.author
            where report.id = :id
            """)
    java.util.Optional<Report> findByIdWithDetails(UUID id);
}
