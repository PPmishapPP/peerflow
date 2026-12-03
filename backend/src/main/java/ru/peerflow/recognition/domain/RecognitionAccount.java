package ru.peerflow.recognition.domain;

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
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Запас признания: остаток на момент последнего пополнения
 * ({@code BR-RECOG-1}, {@code BR-RECOG-2}).
 *
 * <p>Хранится не «текущий запас», а пара «остаток + когда он посчитан».
 * Текущее значение — функция от этих двух чисел, нормы и потолка
 * ({@link RecognitionSupply}), и считается при чтении. Планировщика в MVP нет:
 * счётчик, который пополняет таймер, замерзал бы при отсутствии вызовов, и
 * человек, вернувшийся через месяц, получал бы ноль вместо потолка
 * ({@code design.md}, решение 1).
 *
 * <p>Строки может не быть: тогда запас равен потолку. Новый член и человек,
 * вернувшийся после долгого отсутствия, получают одинаковый максимум — норма
 * не копится выше потолка, и за отсутствие преимущества не дают
 * ({@code BR-RECOG-2}).
 */
@Entity
@Table(name = "recognition_account")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecognitionAccount extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false, updatable = false)
    private User member;

    /** Остаток на момент {@link #toppedUpAt}; не текущий запас. */
    @Column(name = "balance", nullable = false)
    private long balance;

    /** Когда остаток посчитан: от этой даты отсчитываются сутки пополнения. */
    @Column(name = "topped_up_at", nullable = false)
    private Instant toppedUpAt;

    private RecognitionAccount(User member, long balance, Instant toppedUpAt) {
        this.member = member;
        this.balance = balance;
        this.toppedUpAt = toppedUpAt;
    }

    /**
     * Заводит запас на момент первого чтения или первого жеста.
     *
     * @param member  член сообщества
     * @param balance остаток на этот момент; не отрицательный
     * @param now     момент, к которому относится остаток
     * @return новая строка запаса
     * @throws IllegalArgumentException если остаток отрицательный
     */
    public static RecognitionAccount open(User member, long balance, Instant now) {
        Objects.requireNonNull(member, "член сообщества обязателен");
        Objects.requireNonNull(now, "момент обязателен");
        if (balance < 0) {
            throw new IllegalArgumentException("остаток признания не может быть отрицательным");
        }
        return new RecognitionAccount(member, balance, now);
    }

    /**
     * Фиксирует запас и момент, к которому он относится.
     *
     * <p>Вызывается после расчёта пополнения при чтении и после жеста.
     * Отдельного «пополнить» нет: пополнение не событие, а следствие того, что
     * прошли сутки ({@code BR-RECOG-2}).
     *
     * @param balance остаток на момент {@code toppedUpAt}; не отрицательный
     * @param now     момент, к которому относится остаток
     * @throws IllegalArgumentException если остаток отрицательный
     */
    public void record(long balance, Instant now) {
        Objects.requireNonNull(now, "момент обязателен");
        if (balance < 0) {
            throw new IllegalArgumentException("остаток признания не может быть отрицательным");
        }
        this.balance = balance;
        this.toppedUpAt = now;
    }

    @Override
    public String toString() {
        return "RecognitionAccount{id=" + id + ", balance=" + balance + "}";
    }
}
