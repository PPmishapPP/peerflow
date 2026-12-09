package ru.peerflow.proposal.domain;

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

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Изображение внутри описания предложения ({@code BR-FORMAT-3}).
 *
 * <p>Файл попадает на диск раньше, чем существует предложение: автор загружает
 * картинку, получает её идентификатор и вставляет в текст якорь
 * {@code [[image:<id>]]} ({@code design.md}, решение 3). Поэтому
 * {@code proposal} допускает {@code null} — «загружено, но ещё не привязано».
 *
 * <p>Привязанное изображение — часть агрегата предложения: оно умирает вместе с
 * ним ({@code cascade = ALL}, {@code orphanRemoval}). Отдельного удаления
 * картинки из описания в MVP нет: правки предложения тоже нет
 * ({@code design.md}, Non-Goals).
 *
 * <p>В базе хранится только относительный путь внутри каталога вложений: сам
 * файл лежит на диске, и перенос каталога не требует переписывать строки.
 */
@Entity
@Table(name = "proposal_image")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProposalImage extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /**
     * Предложение, в описание которого вставлена картинка.
     *
     * <p>{@code null}, пока файл загружен, но предложение ещё не внесено:
     * автор сначала получает {@code id}, потом вставляет якорь в текст.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposal_id")
    private Proposal proposal;

    /** Кто загрузил файл: при внесении сервер проверяет, что это автор. */
    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by", nullable = false, updatable = false)
    private User uploadedBy;

    /** Путь относительно корня вложений, например {@code proposals/<uuid>.png}. */
    @NotBlank
    @Column(name = "path", nullable = false, length = 255, updatable = false)
    private String path;

    /** Тип содержимого, определённый по расширению при загрузке. */
    @NotBlank
    @Column(name = "content_type", nullable = false, length = 128, updatable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    private ProposalImage(User uploadedBy, String path, String contentType,
                          long sizeBytes, Instant now) {
        this.uploadedBy = uploadedBy;
        this.path = path;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.createdAt = now;
    }

    /**
     * Запоминает загруженный файл до внесения предложения.
     *
     * @param uploadedBy  автор, загрузивший файл
     * @param path        относительный путь внутри каталога вложений
     * @param contentType тип содержимого
     * @param sizeBytes   размер в байтах
     * @param now         момент загрузки
     * @return непривязанное изображение
     */
    public static ProposalImage uploaded(User uploadedBy, String path, String contentType,
                                         long sizeBytes, Instant now) {
        Objects.requireNonNull(uploadedBy, "автор загрузки обязателен");
        Objects.requireNonNull(path, "путь файла обязателен");
        Objects.requireNonNull(contentType, "тип файла обязателен");
        Objects.requireNonNull(now, "момент загрузки обязателен");
        if (sizeBytes <= 0) {
            throw new IllegalArgumentException("файл изображения пуст");
        }
        return new ProposalImage(uploadedBy, path, contentType, sizeBytes, now);
    }

    /**
     * Привязывает изображение к предложению при его внесении
     * ({@code BR-FORMAT-3}).
     *
     * @param target предложение
     * @throws IllegalStateException если изображение уже принадлежит другому
     *                               предложению
     */
    void attachTo(Proposal target) {
        Objects.requireNonNull(target, "предложение обязательно");
        if (proposal != null && !Objects.equals(proposal, target)) {
            throw new IllegalStateException("изображение уже принадлежит другому предложению");
        }
        this.proposal = target;
    }

    /**
     * Загружено ли изображение этим человеком.
     *
     * @param candidate аккаунт
     * @return {@code true}, если файл загрузил он
     */
    public boolean isUploadedBy(User candidate) {
        return Objects.equals(uploadedBy, candidate);
    }

    @Override
    public String toString() {
        return "ProposalImage{id=" + id + ", path=" + path + "}";
    }
}
