package ru.peerflow.proposal.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Вариант ответа в опросе ({@code BR-POLL-2}).
 *
 * <p>Порядок задаётся {@code sortOrder} и входит в ключ уникальности: два
 * варианта на одном месте сделали бы порядок неоднозначным. Имя колонки —
 * {@code sort_order}, потому что {@code position} в PostgreSQL служебное слово
 * и колонка без кавычек не создалась бы.
 *
 * <p>Ответы принадлежат варианту: {@code proposal_poll_vote.option_id} объявлен
 * {@code NOT NULL} и связан с вариантом составным внешним ключом. Владелец
 * ответа один — этот вариант, — иначе две коллекции с {@code cascade} спорили
 * бы за одну строку и Hibernate обнулял бы {@code option_id}. Удаление варианта
 * уносит его ответы ({@code cascade = ALL}).
 */
@Entity
@Table(name = "proposal_poll_option")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProposalPollOption extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "poll_id", nullable = false, updatable = false)
    private ProposalPoll poll;

    @NotBlank
    @Size(max = ProposalPoll.MAX_OPTION_LENGTH)
    @Column(name = "label", nullable = false, length = ProposalPoll.MAX_OPTION_LENGTH,
            updatable = false)
    private String label;

    @Column(name = "sort_order", nullable = false, updatable = false)
    private int sortOrder;

    /**
     * Ответы на этот вариант.
     *
     * <p>Без {@code orphanRemoval}: смена выбора переносит ту же строку в другой
     * вариант, а не удаляет её и не вставляет заново — иначе на уникальном
     * ключе {@code (poll_id, member_id)} было бы временное нарушение.
     */
    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "option", cascade = CascadeType.ALL)
    private List<ProposalPollVote> votes = new ArrayList<>();

    ProposalPollOption(ProposalPoll poll, String label, int sortOrder) {
        this.poll = Objects.requireNonNull(poll, "опрос обязателен");
        this.label = Objects.requireNonNull(label, "вариант обязателен");
        this.sortOrder = sortOrder;
    }

    /**
     * Запоминает ответ на этот вариант ({@code BR-POLL-3}).
     *
     * @param vote ответ
     */
    void addVote(ProposalPollVote vote) {
        votes.add(Objects.requireNonNull(vote, "ответ обязателен"));
    }

    /**
     * Убирает ответ из этого варианта: человек выбрал другой
     * ({@code BR-POLL-3}).
     *
     * @param vote ответ
     */
    void removeVote(ProposalPollVote vote) {
        votes.remove(vote);
    }

    /**
     * Сколько человек выбрали этот вариант ({@code BR-POLL-4}).
     *
     * @return число ответов
     */
    public long voteCount() {
        return votes.size();
    }

    /**
     * Ответы на этот вариант — только для чтения.
     *
     * @return неизменяемый список ответов
     */
    public List<ProposalPollVote> getVotes() {
        return Collections.unmodifiableList(votes);
    }

    /**
     * Выбран ли этот вариант этим человеком.
     *
     * @param candidate аккаунт
     * @return {@code true}, если ответ его
     */
    boolean isChosenBy(User candidate) {
        return votes.stream().anyMatch(vote -> vote.isCastBy(candidate));
    }

    @Override
    public String toString() {
        return "ProposalPollOption{id=" + id + ", label=" + label + "}";
    }
}
