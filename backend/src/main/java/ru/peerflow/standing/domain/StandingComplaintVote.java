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

/**
 * Голос «прекратить / продолжать» по претензии ({@code BR-VOTE-17}).
 *
 * <p>Отдельная таблица, а не переиспользование голосов «делаем / не делаем»
 * или «выполнено / не выполнено»: это третий вопрос о той же работе, и голоса
 * по нему не переносятся ({@code BR-VOTE-5}, {@code BR-VOTE-17}).
 *
 * <p>Один голос на человека ({@code UNIQUE (complaint_id, member_id)}): голос
 * можно поменять, но второй записи не появляется — как и в остальных
 * голосованиях ({@code BR-VOTE-13}).
 */
@Entity
@Table(name = "standing_complaint_vote")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StandingComplaintVote extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complaint_id", nullable = false, updatable = false)
    private StandingComplaint complaint;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false, updatable = false)
    private User member;

    /** {@code true} — «прекратить», {@code false} — «продолжать». */
    @Column(name = "terminate", nullable = false)
    private boolean terminate;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private StandingComplaintVote(StandingComplaint complaint, User member,
                                  boolean terminate, Instant now) {
        this.complaint = complaint;
        this.member = member;
        this.terminate = terminate;
        this.updatedAt = now;
    }

    /**
     * Подаёт голос по претензии ({@code BR-VOTE-17}).
     *
     * @param complaint претензия, по которой идёт голосование
     * @param member    действующий член сообщества работы
     * @param terminate {@code true} — «прекратить», {@code false} — «продолжать»
     * @param now       момент голоса
     * @return голос
     * @throws IllegalStateException если претензия уже рассмотрена или голосует
     *                               не член сообщества
     */
    public static StandingComplaintVote cast(StandingComplaint complaint, User member,
                                             boolean terminate, Instant now) {
        Objects.requireNonNull(complaint, "претензия обязательна");
        Objects.requireNonNull(member, "голосующий обязателен");
        Objects.requireNonNull(now, "момент голоса обязателен");
        if (!complaint.isOpen()) {
            throw new IllegalStateException(
                    "голосование по претензии закрыто: работа уже рассмотрена");
        }
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(),
                        complaint.getTask().getCommunity())) {
            throw new IllegalStateException("голосовать может только член сообщества");
        }
        return new StandingComplaintVote(complaint, member, terminate, now);
    }

    /**
     * Меняет ответ на вопрос претензии ({@code BR-VOTE-13}).
     *
     * @param newTerminate новый ответ
     * @param now          момент смены
     * @throws IllegalStateException если голосование уже закрыто
     */
    public void changeTo(boolean newTerminate, Instant now) {
        Objects.requireNonNull(now, "момент смены обязателен");
        if (!complaint.isOpen()) {
            throw new IllegalStateException("голосование по претензии закрыто");
        }
        this.terminate = newTerminate;
        this.updatedAt = now;
    }

    /**
     * Голос подан этим человеком.
     *
     * @param candidateId аккаунт
     * @return {@code true}, если голос его
     */
    public boolean isCastBy(UUID candidateId) {
        return Objects.equals(member.getId(), candidateId);
    }

    @Override
    public String toString() {
        return "StandingComplaintVote{id=" + id + ", terminate=" + terminate + "}";
    }
}
