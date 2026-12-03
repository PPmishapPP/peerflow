package ru.peerflow.reputation.domain;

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
import ru.peerflow.recognition.domain.RecognitionGift;
import ru.peerflow.recognition.domain.RecognitionSubject;
import ru.peerflow.recognition.domain.RecognitionSubjectKind;
import ru.peerflow.shared.domain.BaseEntity;
import ru.peerflow.task.domain.Task;

/**
 * Запись о начислении репутации ({@code BR-REP-1}, {@code BR-REP-2}).
 *
 * <p>Репутация — журнал, а не счётчик: её назначение — витрина достижений, и
 * человек вправе видеть, кто и за какую работу её дал. Счётчик пришлось бы
 * пересчитывать, и объяснить число было бы нечем.
 *
 * <p>Запись неизменяема: отозвать репутацию нельзя, иначе витрина достижений
 * стала бы предметом торга ({@code BR-RECOG-4}).
 *
 * <p>Оснований два:
 * <ul>
 *   <li>{@code TASK_CLOSED} — исторические строки прежней модели, когда
 *       остаток поддержки лидера превращался в репутацию. Новых таких строк не
 *       появляется: источник репутации — только признание ({@code BR-REP-1});</li>
 *   <li>{@code RECOGNITION} — жест признания. Такая строка всегда ссылается на
 *       жест, и один жест даёт ровно одну запись.</li>
 * </ul>
 *
 * <p>Работа, за которую начислено, берётся у жеста: у старых строк она —
 * задача ({@code task}), у новых — предмет жеста, задача или подзадача
 * ({@code BR-RECOG-3}).
 */
@Entity
@Table(name = "reputation_ledger")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReputationEntry extends BaseEntity {

    /** За что начислена репутация. */
    public enum Reason {

        /**
         * Задача закрыта сообществом — историческое основание
         * ({@code BR-REP-1} до признания).
         */
        TASK_CLOSED,

        /** Признание, переданное членом сообщества ({@code BR-RECOG-3}). */
        RECOGNITION
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false, updatable = false)
    private User member;

    /**
     * Задача, за которую начислено; заполнена у исторических строк.
     *
     * <p>Новые записи признания ссылаются на жест ({@link #gift}), а работа
     * берётся из него: она может быть подзадачей.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_id", updatable = false)
    private Task task;

    /** Жест признания, которым начислено; {@code null} у старых строк. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recognition_gift_id", updatable = false)
    private RecognitionGift gift;

    @Column(name = "points", nullable = false, updatable = false)
    private long points;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, updatable = false, length = 32)
    private Reason reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    private ReputationEntry(User member, Task task, RecognitionGift gift,
                            long points, Reason reason, Instant now) {
        this.member = member;
        this.task = task;
        this.gift = gift;
        this.points = points;
        this.reason = reason;
        this.createdAt = now;
    }

    /**
     * Начисляет репутацию за жест признания ({@code BR-REP-1},
     * {@code BR-RECOG-3}).
     *
     * @param member кому начисляют
     * @param gift   жест, которым начислено
     * @param now    момент начисления
     * @return запись журнала
     * @throws IllegalArgumentException если очков не положительно
     */
    public static ReputationEntry forRecognition(User member, RecognitionGift gift,
                                                 Instant now) {
        Objects.requireNonNull(member, "член сообщества обязателен");
        Objects.requireNonNull(gift, "жест признания обязателен");
        Objects.requireNonNull(now, "момент начисления обязателен");
        if (gift.getPoints() <= 0) {
            throw new IllegalArgumentException("репутация начисляется только положительная");
        }
        return new ReputationEntry(member, null, gift, gift.getPoints(),
                Reason.RECOGNITION, now);
    }

    /**
     * Работа, за которую начислена репутация.
     *
     * <p>У записи признания — предмет жеста; у исторической строки — закрытая
     * задача. Витрина показывает основание вместе с работой
     * ({@code BR-RECOG-4}).
     *
     * @return вид работы и её идентификатор; {@code null} у старых строк без задачи
     */
    public RecognitionSubject subject() {
        if (gift != null) {
            return gift.subject();
        }
        if (task != null) {
            return new RecognitionSubject(RecognitionSubjectKind.TASK, task.getId());
        }
        return null;
    }

    @Override
    public String toString() {
        return "ReputationEntry{id=" + id + ", points=" + points + ", reason=" + reason + "}";
    }
}
