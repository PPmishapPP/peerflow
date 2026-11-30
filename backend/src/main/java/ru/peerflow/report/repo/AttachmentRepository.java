package ru.peerflow.report.repo;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.report.domain.Attachment;
import ru.peerflow.report.domain.Report;

/**
 * Вложения отчётов ({@code BR-LIFE-7}).
 *
 * <p>Файлы читаются одним запросом вместе с автором: экран показывает и файл,
 * и кто его приложил, а «ленивая» подгрузка на каждую строку дала бы N+1.
 */
public interface AttachmentRepository extends JpaRepository<Attachment, UUID> {

    /**
     * Файлы отчёта, свежие сверху.
     *
     * @param report отчёт
     * @return вложения, возможно пустой список
     */
    @Query("""
            select attachment
            from Attachment attachment
            join fetch attachment.author
            where attachment.report = :report
            order by attachment.createdAt desc, attachment.id desc
            """)
    List<Attachment> findAllForReport(Report report);

    /**
     * Файлы набора отчётов — одним запросом.
     *
     * @param reports отчёты
     * @return вложения всех отчётов
     */
    @Query("""
            select attachment
            from Attachment attachment
            join fetch attachment.author
            where attachment.report in :reports
            order by attachment.createdAt desc, attachment.id desc
            """)
    List<Attachment> findAllForReports(List<Report> reports);

    /**
     * Сколько файлов у отчёта.
     *
     * @param report отчёт
     * @return число вложений
     */
    long countByReport(Report report);
}
