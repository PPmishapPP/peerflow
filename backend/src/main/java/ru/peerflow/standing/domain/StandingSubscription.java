package ru.peerflow.standing.domain;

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
import ru.peerflow.task.domain.Task;

/**
 * Подписка члена на постоянную работу ({@code BR-WORK-3}).
 *
 * <p>Подписка — обязательство платить свою долю ставки за каждый период, пока
 * работа идёт. Она не даёт власти над работой и её держателем: это платёж, а не
 * право распоряжаться ({@code BR-WORK-3}).
 *
 * <p>Одна на человека по работе ({@code UNIQUE (task_id, member_id)}):
 * повторное нажатие — тот же факт, а не второй платёж. Поэтому строка не имеет
 * ни счётчика, ни истории — только факт «подписан с такого-то момента».
 */
@Entity
@Table(name = "standing_subscription")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StandingSubscription extends BaseEntity {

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
    @JoinColumn(name = "member_id", nullable = false, updatable = false)
    private User member;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    private StandingSubscription(Task task, User member, Instant now) {
        this.task = task;
        this.member = member;
        this.createdAt = now;
    }

    /**
     * Подписывает члена на постоянную работу ({@code BR-WORK-3}).
     *
     * <p>Проверяет только то, что относится к записи: постоянная ли это работа
     * и не держатель ли сам подписчик. Норму признания считает сервис — она
     * зависит от всех остальных подписок человека, а не от одной строки.
     *
     * @param task   постоянная работа
     * @param member действующий член сообщества работы
     * @param holder действующий держатель; {@code null} — держателя нет
     * @param now    момент подписки
     * @return новая подписка
     * @throws IllegalArgumentException если работа не постоянная
     * @throws IllegalStateException    если подписывается сам держатель или
     *                                  человек не член этого сообщества
     */
    public static StandingSubscription subscribe(Task task, User member, User holder, Instant now) {
        Objects.requireNonNull(task, "работа обязательна");
        Objects.requireNonNull(member, "подписчик обязателен");
        Objects.requireNonNull(now, "момент подписки обязателен");
        if (!task.isStanding()) {
            throw new IllegalArgumentException(
                    "подписаться можно только на постоянную работу");
        }
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(), task.getCommunity())) {
            throw new IllegalStateException(
                    "подписаться может только член сообщества работы");
        }
        if (holder != null && Objects.equals(holder.getId(), member.getId())) {
            // BR-WORK-3: держатель не платит сам себе — иначе доход
            // превращался бы в перекладывание из одного кармана в другой.
            throw new IllegalStateException(
                    "нельзя подписаться на работу, которую держишь");
        }
        task.requireWorkOpen("подписаться можно только на работу в работе");
        return new StandingSubscription(task, member, now);
    }

    @Override
    public String toString() {
        return "StandingSubscription{id=" + id + ", task=" + task.getId() + "}";
    }
}
