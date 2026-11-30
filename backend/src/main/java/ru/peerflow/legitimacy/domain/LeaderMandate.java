package ru.peerflow.legitimacy.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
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

import org.hibernate.proxy.HibernateProxy;

import ru.peerflow.community.domain.User;
import ru.peerflow.task.domain.Task;

/**
 * Исполнительный мандат лидера по задаче ({@code BR-LEGIT-4},
 * {@code BR-LEADER-3}, {@code BR-LEADER-9}, {@code BR-LIFE-6},
 * {@code BR-OVER-5}, {@code BR-OVER-6}).
 *
 * <p>Мандат, а не поле «лидер» в задаче: лидеров у задачи может быть несколько
 * подряд, и каждый раз важно, с какой поддержкой он начал и почему закончил.
 * Без этой истории вопрос «почему у задачи больше нет лидера» остался бы без
 * ответа ({@code BR-LEADER-6}).
 *
 * <p>Мандат принадлежит задаче: работа начинается только после решения
 * «делаем» ({@code BR-TASK-1}), и лидер без задачи невозможен.
 */
@Entity
@Table(name = "leader_mandate")
public class LeaderMandate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false, updatable = false)
    private Task task;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "leader_id", nullable = false, updatable = false)
    private User leader;

    /** Сколько легитимности лидер получил на выборах ({@code BR-LEADER-3}). */
    @Column(name = "initial_support", nullable = false, updatable = false)
    private long initialSupport;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt = Instant.now();

    /** Когда мандат закончился; {@code null} — мандат действует. */
    @Column(name = "ended_at")
    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", length = 32)
    private MandateEndReason endReason;

    protected LeaderMandate() {
    }

    private LeaderMandate(Task task, User leader, long initialSupport, Instant now) {
        this.task = task;
        this.leader = leader;
        this.initialSupport = initialSupport;
        this.startedAt = now;
    }

    /**
     * Выдаёт мандат победителю выборов ({@code BR-LEGIT-4}).
     *
     * @param task           задача
     * @param leader         кандидат с наибольшей поддержкой
     * @param initialSupport сколько легитимности он собрал
     * @param now            момент выборов
     * @return действующий мандат
     * @throws IllegalArgumentException если поддержка отрицательна
     */
    public static LeaderMandate grant(Task task, User leader, long initialSupport, Instant now) {
        Objects.requireNonNull(task, "задача обязательна");
        Objects.requireNonNull(leader, "лидер обязателен");
        Objects.requireNonNull(now, "момент выборов обязателен");
        if (initialSupport < 0) {
            throw new IllegalArgumentException("поддержка не может быть отрицательной");
        }
        return new LeaderMandate(task, leader, initialSupport, now);
    }

    /**
     * Действует ли мандат.
     *
     * @return {@code true}, пока мандат не завершён
     */
    public boolean isActive() {
        return endedAt == null;
    }

    /**
     * Завершает мандат ({@code BR-LEADER-9}, {@code BR-LEADER-10},
     * {@code BR-LIFE-9}).
     *
     * @param reason почему мандат закончился
     * @param now    момент завершения
     * @throws IllegalStateException если мандат уже завершён
     */
    public void end(MandateEndReason reason, Instant now) {
        Objects.requireNonNull(reason, "причина завершения обязательна");
        Objects.requireNonNull(now, "момент завершения обязателен");
        if (!isActive()) {
            throw new IllegalStateException("мандат уже завершён: " + endReason);
        }
        this.endedAt = now;
        this.endReason = reason;
    }

    /**
     * Причина завершения мандата.
     *
     * @return причина; {@code null} — мандат ещё действует
     */
    public Optional<MandateEndReason> endedReason() {
        return Optional.ofNullable(endReason);
    }

    public UUID getId() {
        return id;
    }

    public Task getTask() {
        return task;
    }

    public User getLeader() {
        return leader;
    }

    public long getInitialSupport() {
        return initialSupport;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public MandateEndReason getEndReason() {
        return endReason;
    }

    @Override
    public final boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null) {
            return false;
        }
        Class<?> objectEffectiveClass = o instanceof HibernateProxy proxy
                ? proxy.getHibernateLazyInitializer().getPersistentClass()
                : o.getClass();
        Class<?> thisEffectiveClass = this instanceof HibernateProxy proxy
                ? proxy.getHibernateLazyInitializer().getPersistentClass()
                : this.getClass();
        if (thisEffectiveClass != objectEffectiveClass) {
            return false;
        }
        LeaderMandate other = (LeaderMandate) o;
        return getId() != null && Objects.equals(getId(), other.getId());
    }

    @Override
    public final int hashCode() {
        return this instanceof HibernateProxy proxy
                ? proxy.getHibernateLazyInitializer().getPersistentClass().hashCode()
                : getClass().hashCode();
    }

    @Override
    public String toString() {
        return "LeaderMandate{id=" + id + ", initialSupport=" + initialSupport
                + ", endReason=" + endReason + "}";
    }
}
