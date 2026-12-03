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
import jakarta.validation.constraints.PositiveOrZero;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.shared.domain.BaseEntity;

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
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Candidacy extends BaseEntity {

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
     *
     * <p>Три состояния ({@code BR-BUDGET-12}): {@code null} — «согласен с
     * утверждённым потолком», {@code 0} — «делаю бесплатно», {@code > 0} — своя
     * цена. У постоянной работы цены нет вовсе ({@code BR-BUDGET-11}): деньги
     * торгует автор, а держатель торгуется поддержкой.
     */
    @PositiveOrZero
    @Column(name = "price")
    private Long price;

    private Candidacy(Proposal proposal, User member, Long price, Instant now) {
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
     * @param price    цена: {@code null} — согласен с потолком, {@code 0} —
     *                 бесплатно, {@code > 0} — своя цена не выше потолка, если
     *                 он есть; у постоянной работы — {@code null}
     * @param now      момент выдвижения
     * @return кандидатура
     * @throws IllegalArgumentException если цена не соответствует виду работы
     *                                  или выше потолка
     * @throws IllegalStateException    если голосование уже закрыто или человек
     *                                  не член сообщества предложения
     */
    public static Candidacy nominate(Proposal proposal, User member, Long price, Instant now) {
        Objects.requireNonNull(proposal, "предложение обязательно");
        Objects.requireNonNull(member, "кандидат обязателен");
        Objects.requireNonNull(now, "момент выдвижения обязателен");
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(), proposal.getCommunity())) {
            throw new IllegalStateException(
                    "выдвигаться может только член сообщества предложения");
        }
        requirePriceOfKind(proposal, price);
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
     * @param newPrice новая цена: {@code null} — согласен с потолком, {@code 0}
     *                 — бесплатно, {@code > 0} — своя цена; у постоянной —
     *                 {@code null}
     * @throws IllegalArgumentException если цена не соответствует виду работы
     *                                  или выше потолка
     * @throws IllegalStateException    если обсуждение уже закончилось
     */
    public void reprice(Long newPrice) {
        requirePriceOfKind(proposal, newPrice);
        proposal.requireVotingOpen();
        this.price = newPrice;
    }

    /**
     * Цена соответствует виду работы ({@code BR-BUDGET-8},
     * {@code BR-BUDGET-11}, {@code BR-BUDGET-12}).
     *
     * <p>Одно правило на выдвижение и на смену цены — как и у кандидата по
     * задаче: «постоянная работа с ценой» не должна появляться ни на входе, ни
     * по ходу обсуждения. Пусто и ноль — разные состояния: пусто значит «согласен
     * с потолком», ноль — осознанный отказ от денег.
     */
    private static void requirePriceOfKind(Proposal proposal, Long price) {
        if (proposal.isStanding()) {
            if (price != null) {
                throw new IllegalArgumentException(
                        "у постоянной работы не бывает цены кандидата: деньги задаёт автор");
            }
            return;
        }
        if (price == null) {
            return;
        }
        if (price < 0) {
            throw new IllegalArgumentException("цена кандидата не бывает отрицательной");
        }
        Long ceiling = proposal.getBudget();
        if (ceiling != null && price > ceiling) {
            throw new IllegalArgumentException(
                    "цена кандидата больше потолка бюджета: " + price
                            + " > " + ceiling);
        }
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

    @Override
    public String toString() {
        return "Candidacy{id=" + id + ", price=" + price + ", createdAt=" + createdAt + "}";
    }
}
