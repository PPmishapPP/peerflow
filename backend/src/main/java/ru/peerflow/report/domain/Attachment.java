package ru.peerflow.report.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Файл, приложенный к отчёту ({@code BR-LIFE-7}).
 *
 * <p>Файл принадлежит отчёту, а не задаче: файл без отчёта — это файл
 * «непонятно к чему», и текст отчёта не смог бы его описать. Поэтому
 * {@code report_id} обязателен, а отдельного «файла задачи» нет.
 *
 * <p>В БД хранится только путь внутри каталога вложений: каталог можно
 * перенести, не меняя схему. Имя файла — то, что дал человек; оно нужно для
 * скачивания и не является путём.
 */
@Entity
@Table(name = "attachment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Attachment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id", nullable = false, updatable = false)
    private Report report;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false, updatable = false)
    private User author;

    /** Относительный путь внутри каталога вложений. */
    @NotBlank
    @Size(max = 255)
    @Column(name = "path", nullable = false, length = 255)
    private String path;

    /** Имя, которое файлу дал человек. */
    @NotBlank
    @Size(max = 255)
    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @NotBlank
    @Size(max = 100)
    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    private Attachment(Report report, User author, String path, String fileName,
                       String contentType, long sizeBytes, Instant now) {
        this.report = report;
        this.author = author;
        this.path = path;
        this.fileName = fileName;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.createdAt = now;
    }

    /**
     * Прикладывает файл к отчёту ({@code BR-LIFE-7}).
     *
     * @param report      отчёт
     * @param author      автор файла
     * @param path        путь, возвращённый хранилищем
     * @param fileName    имя, которое дал человек
     * @param contentType тип содержимого
     * @param sizeBytes   размер в байтах; должен быть больше нуля
     * @param now         момент загрузки
     * @return описание вложения
     * @throws IllegalArgumentException если файл пуст или путь пустой
     */
    public static Attachment attach(Report report, User author, String path,
                                    String fileName, String contentType,
                                    long sizeBytes, Instant now) {
        Objects.requireNonNull(report, "отчёт обязателен");
        Objects.requireNonNull(author, "автор обязателен");
        Objects.requireNonNull(now, "момент загрузки обязателен");
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("путь файла обязателен");
        }
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("имя файла обязательно");
        }
        if (sizeBytes <= 0) {
            throw new IllegalArgumentException("пустой файл приложить нельзя");
        }
        return new Attachment(
                report,
                author,
                path,
                fileName.length() > 255 ? fileName.substring(fileName.length() - 255) : fileName,
                contentType == null || contentType.isBlank()
                        ? "application/octet-stream"
                        : contentType,
                sizeBytes,
                now);
    }

    @Override
    public String toString() {
        return "Attachment{id=" + id + ", fileName=" + fileName + ", sizeBytes=" + sizeBytes + "}";
    }
}
