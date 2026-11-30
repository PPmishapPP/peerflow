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
import ru.peerflow.task.domain.Task;

/**
 * Кандидатура члена на роль лидера по задаче ({@code BR-LEADER-1},
 * {@code BR-LEADER-2}, {@code BR-LEADER-9}).
 *
 * <p>Кандидатом становятся сами: отдельного «согласия баллотироваться» нет,
 * потому что лидерство здесь — не должность, а готовность выполнить конкретную
 * задачу ({@code BR-LEGIT-1}).
 *
 * <p>Кандидатура — часть задачи: она не имеет смысла вне её и удаляется вместе
 * с ней. По разным задачам человек может быть кандидатом независимо
 * ({@code BR-LEADER-8}).
 *
 * <p>Кандидатуры, выдвинутые до решения «делаем», живут в
 * {@link Candidacy}: там ещё нет задачи, и общего владельца у строки быть не
 * может.
 */
@Entity
@Table(name = "candidate")
public class Candidate {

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

    /**
     * За сколько человек берётся выполнить задачу ({@code BR-BUDGET-8}).
     *
     * <p>Цена — обязательство, а не пожелание: лидер, победив, работает именно
     * за неё, и она становится бюджетом задачи ({@code BR-BUDGET-3}).
     */
    @Positive
    @Column(name = "price", nullable = false)
    private long price;

    protected Candidate() {
    }

    private Candidate(Task task, User member, long price, Instant now) {
        this.task = task;
        this.member = member;
        this.price = price;
        this.createdAt = now;
    }

    /**
     * Выдвигает члена кандидатом по задаче ({@code BR-LEADER-1}).
     *
     * <p>Выдвигаться можно только по задаче своего сообщества и только пока
     * она в работе: закрытая задача только читается ({@code BR-TASK-5}).
     *
     * @param task   задача
     * @param member действующий член сообщества задачи
     * @param price  цена: за сколько человек выполнит задачу; больше нуля
     * @param now    момент выдвижения
     * @return кандидатура
     * @throws IllegalArgumentException если цена не положительна или выше потолка
     * @throws IllegalStateException    если задача закрыта или человек не член
     *                                  её сообщества
     */
    public static Candidate nominate(Task task, User member, long price, Instant now) {
        Objects.requireNonNull(task, "задача обязательна");
        Objects.requireNonNull(member, "кандидат обязателен");
        Objects.requireNonNull(now, "момент выдвижения обязателен");
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(), task.getCommunity())) {
            throw new IllegalStateException(
                    "выдвигаться может только член сообщества задачи");
        }
        if (price <= 0) {
            throw new IllegalArgumentException("кандидат должен назвать цену больше нуля");
        }
        if (price > task.getCeiling()) {
            throw new IllegalArgumentException(
                    "цена кандидата больше потолка бюджета: " + price
                            + " > " + task.getCeiling());
        }
        task.requireWorkOpen("выдвигаться можно только по задаче в работе");
        return new Candidate(task, member, price, now);
    }

    /**
     * Меняет цену, за которую кандидат берётся выполнить задачу
     * ({@code BR-BUDGET-8}).
     *
     * @param newPrice новая цена; больше нуля и не выше потолка
     * @throws IllegalArgumentException если цена не положительна или выше потолка
     * @throws IllegalStateException    если задача уже закрыта
     */
    public void reprice(long newPrice) {
        if (newPrice <= 0) {
            throw new IllegalArgumentException("кандидат должен назвать цену больше нуля");
        }
        if (newPrice > task.getCeiling()) {
            throw new IllegalArgumentException(
                    "цена кандидата больше потолка бюджета: " + newPrice
                            + " > " + task.getCeiling());
        }
        task.requireWorkOpen("менять цену можно только по задаче в работе");
        this.price = newPrice;
    }

    /**
     * Проверяет, что цена укладывается в потолок, утверждённый сообществом
     * ({@code BR-BUDGET-8}).
     *
     * @param ceiling потолок задачи
     * @throws IllegalArgumentException если цена больше потолка
     */
    public void requirePriceWithin(long ceiling) {
        if (price > ceiling) {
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

    public UUID getId() {
        return id;
    }

    public Task getTask() {
        return task;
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
        Candidate other = (Candidate) o;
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
        return "Candidate{id=" + id + ", price=" + price + ", createdAt=" + createdAt + "}";
    }
}
