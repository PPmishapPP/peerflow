package ru.peerflow.task.domain;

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
import jakarta.validation.constraints.NotNull;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Голос члена сообщества «выполнено / не выполнено» по задаче
 * ({@code BR-VOTE-5}, {@code BR-OVER-9}, {@code BR-LIFE-9}).
 *
 * <p>Отдельный тип от {@link ru.peerflow.proposal.domain.DecisionVote}, потому
 * что вопрос другой: там «делать ли», здесь «сделано ли». Один и тот же
 * человек вправе сказать «за» до работы и «не выполнено» после — это не
 * противоречие, а разные решения.
 *
 * <p>Голос принадлежит задаче, а не предложению: закрытие — вопрос работы, и
 * предложение после решения в нём не участвует ({@code BR-TASK-1}).
 *
 * <p>Голос можно поменять, пока голосование не закрыто: человек может
 * посмотреть новый отчёт лидера и передумать. Один человек — один голос
 * ({@code BR-VOTE-2}), поэтому менять можно только направление.
 */
@Entity
@Table(name = "closure_vote")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ClosureVote extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false)
    private Task task;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "voter_id", nullable = false)
    private User voter;

    /** {@code true} — «выполнено», {@code false} — «не выполнено». */
    @Column(name = "completed", nullable = false)
    private boolean completed;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    ClosureVote(Task task, User voter, boolean completed) {
        this.task = Objects.requireNonNull(task, "задача обязательна");
        this.voter = Objects.requireNonNull(voter, "голосующий обязателен");
        this.completed = completed;
    }

    /**
     * Меняет ответ, пока голосование не закрыто.
     *
     * <p>Проверку «голосование ещё идёт» делает {@link Task}: голос не
     * должен уметь менять себя в обход задачи.
     *
     * @param completed {@code true} — «выполнено»
     */
    void changeTo(boolean completed) {
        if (this.completed != completed) {
            this.completed = completed;
            this.updatedAt = Instant.now();
        }
    }

    /**
     * Проверяет, что голос подан этим человеком.
     *
     * @param candidate проверяемый аккаунт
     * @return {@code true}, если голос принадлежит ему
     */
    public boolean isCastBy(User candidate) {
        return voter.equals(candidate);
    }

    @Override
    public String toString() {
        return "ClosureVote{id=" + id + ", completed=" + completed + "}";
    }
}
