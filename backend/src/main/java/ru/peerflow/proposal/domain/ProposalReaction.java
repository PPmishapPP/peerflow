package ru.peerflow.proposal.domain;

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

import org.hibernate.proxy.HibernateProxy;

import ru.peerflow.community.domain.User;
import ru.peerflow.relevance.domain.RelevanceMark;

/**
 * Метка «по делу» на предложении ({@code BR-REL-1}, {@code BR-RANK-6}).
 *
 * <p>Предложение поднимается потому, что на него указали другие участники, а не
 * потому, что под ним много писали или за него много голосовали. Поэтому метка
 * живёт отдельно от {@link DecisionVote}: это разные шкалы — «стоит прочитать
 * первым» и «делаем / не делаем» ({@code BR-VOTE-6}).
 *
 * <p>Пара «предложение + человек» уникальна в базе: метка одна, и повторное
 * нажатие меняет её вид, а не добавляет вторую.
 */
@Entity
@Table(name = "proposal_reaction")
public class ProposalReaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "proposal_id", nullable = false)
    private Proposal proposal;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private User member;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 8)
    private RelevanceMark kind;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** Когда метку последний раз меняли. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected ProposalReaction() {
    }

    ProposalReaction(Proposal proposal, User member, RelevanceMark kind) {
        this.proposal = Objects.requireNonNull(proposal, "предложение обязательно");
        this.member = Objects.requireNonNull(member, "оценивающий обязателен");
        this.kind = Objects.requireNonNull(kind, "вид метки обязателен");
    }

    /**
     * Меняет вид метки.
     *
     * <p>Проверки «член сообщества» и «не своё предложение» делает
     * {@link Proposal}: метка не должна уметь менять себя в обход агрегата.
     *
     * @param kind новый вид метки
     */
    void changeTo(RelevanceMark kind) {
        Objects.requireNonNull(kind, "вид метки обязателен");
        if (this.kind != kind) {
            this.kind = kind;
            this.updatedAt = Instant.now();
        }
    }

    /**
     * Проверяет, что метку поставил этот человек.
     *
     * @param candidate проверяемый аккаунт
     * @return {@code true}, если метка его
     */
    public boolean isMadeBy(User candidate) {
        return member.equals(candidate);
    }

    public UUID getId() {
        return id;
    }

    public Proposal getProposal() {
        return proposal;
    }

    public User getMember() {
        return member;
    }

    public RelevanceMark getKind() {
        return kind;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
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
        ProposalReaction other = (ProposalReaction) o;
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
        return "ProposalReaction{id=" + id + ", kind=" + kind + "}";
    }
}
