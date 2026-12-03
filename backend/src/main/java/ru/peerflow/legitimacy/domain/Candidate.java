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
     * <p>У постоянной работы цены нет ({@code BR-BUDGET-11}): её стоимость —
     * ставка, утверждённая вместе с решением. Пустое значение и ноль здесь
     * разные вещи: ноль не должен выглядеть как названная цена.
     */
    @Positive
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
     * ({@code BR-BUDGET-11}): работа стоит ставку в сутки, и торг о ней не
     * имеет смысла.
     *
     * @param task   задача
     * @param member действующий член сообщества задачи
     * @param price  цена: за сколько человек выполнит задачу; у постоянной —
     *               {@code null}, у разовой больше нуля и не выше потолка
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
     * @param newPrice новая цена; у разовой больше нуля и не выше потолка, у
     *                 постоянной — {@code null}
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
     * Проверяет, что цена укладывается в потолок, утверждённый сообществом
     * ({@code BR-BUDGET-8}).
     *
     * @param ceiling потолок задачи
     * @throws IllegalArgumentException если цена больше потолка
     */
    public void requirePriceWithin(long ceiling) {
        if (price != null && price > ceiling) {
            throw new IllegalArgumentException(
                    "цена кандидата больше потолка бюджета: " + price
                            + " > " + ceiling);
        }
    }

    /**
     * Цена, которую принял бы кандидат ({@code BR-BUDGET-8}).
     *
     * <p>У разовой работы её отсутствие — ошибка состояния: без цены нельзя
     * назначить бюджет. У постоянной — норма, поэтому метод отвечает на
     * «сколько стоит этот человек» только для разовой работы.
     *
     * @return цена; {@code null}, если работа постоянная
     * @throws IllegalStateException если разовая работа осталась без цены
     */
    public long requirePrice() {
        if (price == null) {
            throw new IllegalStateException(
                    "кандидат по разовой работе обязан назвать цену");
        }
        return price;
    }

    /**
     * Цена соответствует виду работы ({@code BR-BUDGET-8},
     * {@code BR-BUDGET-11}).
     *
     * <p>Одно правило на выдвижение и на смену цены: иначе кандидат мог бы
     * выдвинуться без цены, а потом назвать её, и «постоянная работа с ценой»
     * появилась бы не на входе, а по ходу дела.
     */
    private static void requirePriceOfKind(Task task, Long price) {
        if (task.isStanding()) {
            if (price != null) {
                throw new IllegalArgumentException(
                        "у постоянной работы не бывает цены кандидата: есть ставка в сутки");
            }
            return;
        }
        if (price == null) {
            throw new IllegalArgumentException("кандидат должен назвать цену больше нуля");
        }
        if (price <= 0) {
            throw new IllegalArgumentException("кандидат должен назвать цену больше нуля");
        }
        if (price > task.getCeiling()) {
            throw new IllegalArgumentException(
                    "цена кандидата больше потолка бюджета: " + price
                            + " > " + task.getCeiling());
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
