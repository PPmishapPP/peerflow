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
 * Метка «по делу» на отчёте ({@code BR-REL-1}, {@code BR-REL-4}).
 *
 * <p>Отдельная таблица, а не общая с предложениями и сообщениями: метка отчёта
 * — только счётчик мнений и не участвует в порядке ({@code BR-REL-4}). Общая
 * таблица потребовала бы ветки «этот вид не сортировать» внутри правила
 * значимости, то есть исключения ради исключения.
 */
@Entity
@Table(name = "report_reaction")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReportReaction extends BaseEntity {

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

    ReportReaction(Report report, User member, RelevanceMark kind) {
        this.report = Objects.requireNonNull(report, "отчёт обязателен");
        this.member = Objects.requireNonNull(member, "оценивающий обязателен");
        this.kind = Objects.requireNonNull(kind, "вид метки обязателен");
    }

    /**
     * Меняет вид метки.
     *
     * <p>Проверку «своё оценивать нельзя» делает {@link Report}: метка не
     * должна уметь менять себя в обход агрегата.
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
        return "ReportReaction{id=" + id + ", kind=" + kind + "}";
    }
}
