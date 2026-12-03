package ru.peerflow.standing.domain;

import java.time.Duration;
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
import ru.peerflow.recognition.domain.RecognitionSupply;
import ru.peerflow.shared.domain.BaseEntity;
import ru.peerflow.task.domain.Task;

/**
 * Подтверждённые держателем сутки постоянной работы ({@code BR-WORK-4},
 * {@code BR-WORK-5}).
 *
 * <p>Период — календарные сутки UTC, а не «24 часа от нажатия»: оплата не
 * должна уезжать за моментом подтверждения ({@code BR-RECOG-2}). Поэтому
 * {@code period_start} всегда полночь, а {@code period_end} — следующие сутки,
 * и это же проверено схемой.
 *
 * <p>Отдельная строка, а не поле в задаче: периодов много, каждый
 * подтверждается отдельно, и история подтверждений — единственный ответ на
 * вопрос «за что начислено за прошедшие сутки». Уникальность
 * {@code (task_id, period_start)} делает подтверждение идемпотентным: два
 * одновременных нажатия не оплатят сутки дважды.
 *
 * <p>Держатель фиксируется в момент подтверждения: если он потом сменится,
 * оплата за подтверждённые им сутки всё равно идёт ему — он их и вёл.
 */
@Entity
@Table(name = "standing_period")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StandingPeriod extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false, updatable = false)
    private Task task;

    @Column(name = "period_start", nullable = false, updatable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private Instant periodEnd;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "holder_id", nullable = false, updatable = false)
    private User holder;

    @Column(name = "confirmed_at", nullable = false, updatable = false)
    private Instant confirmedAt;

    private StandingPeriod(Task task, User holder, Instant periodStart, Instant now) {
        this.task = task;
        this.holder = holder;
        this.periodStart = periodStart;
        this.periodEnd = periodStart.plus(Duration.ofDays(1));
        this.confirmedAt = now;
    }

    /**
     * Подтверждает продолжение работы в текущих сутках ({@code BR-WORK-5}).
     *
     * @param task   постоянная работа
     * @param holder действующий держатель
     * @param now    момент подтверждения; сутки считаются от него
     * @return подтверждённый период
     * @throws IllegalArgumentException если работа не постоянная
     */
    public static StandingPeriod confirm(Task task, User holder, Instant now) {
        Objects.requireNonNull(task, "работа обязательна");
        Objects.requireNonNull(holder, "держатель обязателен");
        Objects.requireNonNull(now, "момент подтверждения обязателен");
        if (!task.isStanding()) {
            throw new IllegalArgumentException(
                    "подтверждать продолжение можно только у постоянной работы");
        }
        return new StandingPeriod(task, holder, RecognitionSupply.dayStart(now), now);
    }

    /**
     * Прошли ли эти сутки.
     *
     * @param now текущий момент
     * @return {@code true}, если период уже закончился
     */
    public boolean isOver(Instant now) {
        return !now.isBefore(periodEnd);
    }

    @Override
    public String toString() {
        return "StandingPeriod{id=" + id + ", periodStart=" + periodStart + "}";
    }
}
