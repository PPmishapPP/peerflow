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
import ru.peerflow.shared.domain.BaseEntity;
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
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Candidate extends BaseEntity {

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
     *
     * <p>Три состояния ({@code BR-BUDGET-12}): {@code null} — «согласен с
     * утверждённым потолком», {@code 0} — «делаю бесплатно», {@code > 0} — своя
     * цена. У постоянной работы цены нет ({@code BR-BUDGET-11}): деньги задаёт
     * автор, а держатель торгуется поддержкой.
     */
    @PositiveOrZero
    @Column(name = "price")
    private Long price;

    private Candidate(Task task, User member, Long price, Instant now) {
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
     * <p>Цену называют только по разовой работе. У постоянной её нет
     * ({@code BR-BUDGET-11}): деньги работы задаёт автор, и торг держателя о
     * них не имеет смысла.
     *
     * @param task   задача
     * @param member действующий член сообщества задачи
     * @param price  цена: {@code null} — согласен с потолком, {@code 0} —
     *               бесплатно, {@code > 0} — своя цена не выше потолка, если он
     *               есть; у постоянной — {@code null}
     * @param now    момент выдвижения
     * @return кандидатура
     * @throws IllegalArgumentException если цена не соответствует виду работы
     *                                  или выше потолка
     * @throws IllegalStateException    если задача закрыта или человек не член
     *                                  её сообщества
     */
    public static Candidate nominate(Task task, User member, Long price, Instant now) {
        Objects.requireNonNull(task, "задача обязательна");
        Objects.requireNonNull(member, "кандидат обязателен");
        Objects.requireNonNull(now, "момент выдвижения обязателен");
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(), task.getCommunity())) {
            throw new IllegalStateException(
                    "выдвигаться может только член сообщества задачи");
        }
        requirePriceOfKind(task, price);
        task.requireWorkOpen("выдвигаться можно только по задаче в работе");
        return new Candidate(task, member, price, now);
    }

    /**
     * Меняет цену, за которую кандидат берётся выполнить задачу
     * ({@code BR-BUDGET-8}).
     *
     * @param newPrice новая цена: {@code null} — согласен с потолком, {@code 0}
     *                 — бесплатно, {@code > 0} — своя цена; у постоянной —
     *                 {@code null}
     * @throws IllegalArgumentException если цена не соответствует виду работы
     *                                  или выше потолка
     * @throws IllegalStateException    если задача уже закрыта
     */
    public void reprice(Long newPrice) {
        requirePriceOfKind(task, newPrice);
        task.requireWorkOpen("менять цену можно только по задаче в работе");
        this.price = newPrice;
    }

    /**
     * Цена соответствует виду работы ({@code BR-BUDGET-8},
     * {@code BR-BUDGET-11}, {@code BR-BUDGET-12}).
     *
     * <p>Одно правило на выдвижение и на смену цены: иначе кандидат мог бы
     * выдвинуться без цены, а потом назвать её, и «постоянная работа с ценой»
     * появилась бы не на входе, а по ходу дела.
     */
    private static void requirePriceOfKind(Task task, Long price) {
        if (task.isStanding()) {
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
        Long ceiling = task.ceiling();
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
        return "Candidate{id=" + id + ", price=" + price + ", createdAt=" + createdAt + "}";
    }
}
