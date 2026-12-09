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
import jakarta.validation.constraints.NotNull;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Ответ члена на совещательный опрос ({@code BR-POLL-3}).
 *
 * <p>У человека ровно один ответ в опросе: пара «опрос + человек» уникальна в
 * базе, а не только проверяется кодом. Смена выбора обновляет эту строку, а не
 * добавляет вторую — по образцу смены голоса «делаем / не делаем»
 * ({@code BR-VOTE-13}).
 *
 * <p>Вариант принадлежит тому же опросу: это держит составной внешний ключ
 * {@code (option_id, poll_id)}. Ответ не влияет ни на счётчики голосования, ни
 * на значимость — у него нет ни срока, ни стадии ({@code BR-POLL-1}).
 */
@Entity
@Table(name = "proposal_poll_vote")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProposalPollVote extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "poll_id", nullable = false, updatable = false)
    private ProposalPoll poll;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false, updatable = false)
    private User member;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "option_id", nullable = false)
    private ProposalPollOption option;

    /** Когда ответ последний раз меняли ({@code BR-POLL-3}). */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    ProposalPollVote(ProposalPoll poll, User member, ProposalPollOption option, Instant now) {
        this.poll = Objects.requireNonNull(poll, "опрос обязателен");
        this.member = Objects.requireNonNull(member, "отвечающий обязателен");
        this.option = Objects.requireNonNull(option, "вариант обязателен");
        this.updatedAt = Objects.requireNonNull(now, "момент ответа обязателен");
    }

    /**
     * Меняет выбор ({@code BR-POLL-3}).
     *
     * <p>Проверку «обсуждение ещё открыто» делает {@link ProposalPoll}: ответ не
     * должен уметь менять себя в обход опроса.
     *
     * @param chosen новый вариант
     * @param now    момент смены
     */
    void changeTo(ProposalPollOption chosen, Instant now) {
        if (!Objects.equals(option, chosen)) {
            this.option = chosen;
            this.updatedAt = now;
        }
    }

    /**
     * Ответил ли этот человек.
     *
     * @param candidate аккаунт
     * @return {@code true}, если ответ его
     */
    public boolean isCastBy(User candidate) {
        return Objects.equals(member, candidate);
    }

    /**
     * Выбран ли этот вариант.
     *
     * @param candidate вариант
     * @return {@code true}, если выбран он
     */
    public boolean isFor(ProposalPollOption candidate) {
        return Objects.equals(option, candidate);
    }

    @Override
    public String toString() {
        return "ProposalPollVote{poll=" + poll.getId() + ", option=" + option.getId() + "}";
    }
}
