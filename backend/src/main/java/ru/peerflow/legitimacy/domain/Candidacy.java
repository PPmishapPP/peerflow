package ru.peerflow.legitimacy.domain;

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
import jakarta.validation.constraints.Positive;

import org.hibernate.proxy.HibernateProxy;

import ru.peerflow.community.domain.User;
import ru.peerflow.proposal.domain.Proposal;

/**
 * Кандидатура по предложению до решения «делаем» ({@code BR-LEADER-1},
 * {@code BR-LEADER-2}, {@code BR-LIFE-3}).
 *
 * <p>Почему отдельно от {@link Candidate}: задачи ещё нет, а выдвинуться уже
 * можно. Держать одного кандидата с двумя возможными владельцами значило бы
 * разрешить «кандидата без задачи» на уровне схемы; поэтому у предложения своя
 * таблица {@code candidacy}, у задачи — {@code candidate}. При создании задачи
 * строки {@code candidacy} копируются в {@code candidate}.
 *
 * <p>Кандидатура — часть предложения: она не имеет смысла вне его и удаляется
 * вместе с ним.
 */
@Entity
@Table(name = "candidacy")
public class Candidacy {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "proposal_id", nullable = false, updatable = false)
    private Proposal proposal;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false, updatable = false)
    private User member;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /**
     * За сколько человек берётся выполнить задачу ({@code BR-BUDGET-8}).
     *
     * <p>Цена — обязательство, а не пожелание: победив, лидер работает именно
     * за неё. Потолок здесь не хранится — он у предложения, и сравнивает с ним
     * та сторона, у которой он есть.
     */
    @Positive
    @Column(name = "price", nullable = false)
    private long price;

    protected Candidacy() {
    }

    private Candidacy(Proposal proposal, User member, long price, Instant now) {
        this.proposal = proposal;
        this.member = member;
        this.price = price;
        this.createdAt = now;
    }

    /**
     * Выдвигает члена кандидатом по предложению ({@code BR-LEADER-1}).
     *
     * <p>Выдвигаться можно, только пока идёт обсуждение: после решения выборы
     * идут уже по задаче, и строка предложения становится архивом.
     *
     * @param proposal предложение
     * @param member   действующий член сообщества предложения
     * @param price    цена: за сколько человек выполнит задачу; больше нуля
     * @param now      момент выдвижения
     * @return кандидатура
     * @throws IllegalArgumentException если цена не положительна или выше потолка
     * @throws IllegalStateException    если голосование уже закрыто или человек
     *                                  не член сообщества предложения
     */
    public static Candidacy nominate(Proposal proposal, User member, long price, Instant now) {
        Objects.requireNonNull(proposal, "предложение обязательно");
        Objects.requireNonNull(member, "кандидат обязателен");
        Objects.requireNonNull(now, "момент выдвижения обязателен");
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(), proposal.getCommunity())) {
            throw new IllegalStateException(
                    "выдвигаться может только член сообщества предложения");
        }
        if (price <= 0) {
            throw new IllegalArgumentException("кандидат должен назвать цену больше нуля");
        }
        if (price > proposal.getBudget()) {
            throw new IllegalArgumentException(
                    "цена кандидата больше потолка бюджета: " + price
                            + " > " + proposal.getBudget());
        }
        proposal.requireVotingOpen();
        return new Candidacy(proposal, member, price, now);
    }

    /**
     * Меняет цену, за которую кандидат берётся выполнить задачу
     * ({@code BR-BUDGET-8}).
     *
     * <p>Передумать можно, пока идёт обсуждение: цена — предложение
     * сообществу, а не обязательство, данное однажды.
     *
     * @param newPrice новая цена; больше нуля и не выше потолка
     * @throws IllegalArgumentException если цена не положительна или выше потолка
     * @throws IllegalStateException    если обсуждение уже закончилось
     */
    public void reprice(long newPrice) {
        if (newPrice <= 0) {
            throw new IllegalArgumentException("кандидат должен назвать цену больше нуля");
        }
        if (newPrice > proposal.getBudget()) {
            throw new IllegalArgumentException(
                    "цена кандидата больше потолка бюджета: " + newPrice
                            + " > " + proposal.getBudget());
        }
        proposal.requireVotingOpen();
        this.price = newPrice;
    }

    /**
     * Тот же ли человек выдвинут.
     *
     * @param candidateId проверяемый аккаунт
     * @return {@code true}, если кандидатура принадлежит ему
     */
    public boolean isOf(UUID candidateId) {
        return Objects.equals(member.getId(), candidateId);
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

    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Цена, за которую кандидат выполнит задачу ({@code BR-BUDGET-8}).
     *
     * @return сумма в рублях; больше нуля
     */
    public long getPrice() {
        return price;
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
        Candidacy other = (Candidacy) o;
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
        return "Candidacy{id=" + id + ", price=" + price + ", createdAt=" + createdAt + "}";
    }
}
