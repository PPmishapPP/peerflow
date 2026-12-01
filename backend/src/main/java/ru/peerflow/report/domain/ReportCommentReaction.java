package ru.peerflow.report.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Метка «по делу» на комментарии к отчёту ({@code BR-REL-1},
 * {@code BR-REL-3}).
 *
 * <p>Порядок комментариев задаётся их метками и блоком ожидания оценки — так
 * же, как у сообщений обсуждения. Отдельная таблица нужна потому, что
 * комментарий — не сообщение и не отчёт: у него свой владелец и свои правила
 * ответа ({@code BR-DISC-8}).
 */
@Entity
@Table(name = "report_comment_reaction")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReportCommentReaction extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "comment_id", nullable = false, updatable = false)
    private ReportComment comment;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false, updatable = false)
    private User member;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 8)
    private RelevanceMark kind;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    ReportCommentReaction(ReportComment comment, User member, RelevanceMark kind) {
        this.comment = Objects.requireNonNull(comment, "комментарий обязателен");
        this.member = Objects.requireNonNull(member, "оценивающий обязателен");
        this.kind = Objects.requireNonNull(kind, "вид метки обязателен");
    }

    /**
     * Меняет вид метки.
     *
     * @param kind новый вид
     */
    void changeTo(RelevanceMark kind) {
        if (this.kind != kind) {
            this.kind = kind;
            this.updatedAt = Instant.now();
        }
    }

    /**
     * Проверяет, что метка поставлена этим человеком.
     *
     * @param candidate член сообщества
     * @return {@code true}, если метка его
     */
    public boolean isMadeBy(User candidate) {
        return member.equals(candidate);
    }

    @Override
    public String toString() {
        return "ReportCommentReaction{id=" + id + ", kind=" + kind + "}";
    }
}
