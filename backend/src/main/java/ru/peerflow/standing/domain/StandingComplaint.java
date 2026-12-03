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
import ru.peerflow.task.domain.Task;

/**
 * Претензия к постоянной работе ({@code BR-WORK-6}, {@code BR-VOTE-17}).
 *
 * <p>Претензия останавливает оплату и открывает голосование «продолжать /
 * прекратить». Она не уменьшает репутацию держателя и не отменяет прежние
 * начисления: это вопрос «нужна ли работа дальше», а не наказание
 * ({@code BR-WORK-6}).
 *
 * <p>Открытая претензия одна на работу ({@code UNIQUE (task_id) WHERE
 * resolved_at IS NULL}): второй жалующийся присоединяется к тому же
 * голосованию, а не открывает второе. Иначе две претензии означали бы два
 * разных вопроса об одной работе.
 *
 * <p>Бремя доказательства лежит на жалующемся: при равенстве голосов
 * претензия считается недоказанной, и работа продолжается
 * ({@code BR-VOTE-17}). Это осознанная асимметрия в пользу работы
 * ({@code design.md}, решение 4).
 */
@Entity
@Table(name = "standing_complaint")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StandingComplaint extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false, updatable = false)
    private Task task;

    /** Кто подал претензию; бремя доказательства на нём. */
    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false, updatable = false)
    private User member;

    @Column(name = "opened_at", nullable = false, updatable = false)
    private Instant openedAt;

    /** Когда разбор закончился; {@code null} — претензия открыта. */
    @Column(name = "resolved_at")
    private Instant resolvedAt;

    /**
     * Претензия доказана, и работа прекращена ({@code BR-VOTE-17}).
     *
     * <p>Отдельное поле, а не вывод из стадии задачи: по нему видно, за какие
     * приостановленные периоды оплату не начислять, даже когда задача уже
     * давно прекращена.
     */
    @Column(name = "terminated", nullable = false)
    private boolean terminated;

    private StandingComplaint(Task task, User member, Instant now) {
        this.task = task;
        this.member = member;
        this.openedAt = now;
    }

    /**
     * Подаёт претензию к постоянной работе ({@code BR-WORK-6}).
     *
     * <p>Подать может любой действующий член сообщества, а не только
     * подписчик: работа видна всем, и её качество касается всех.
     *
     * @param task   постоянная работа в работе
     * @param member действующий член сообщества работы
     * @param now    момент подачи
     * @return открытая претензия
     * @throws IllegalArgumentException если работа не постоянная
     * @throws IllegalStateException    если человек не член этого сообщества
     */
    public static StandingComplaint file(Task task, User member, Instant now) {
        Objects.requireNonNull(task, "работа обязательна");
        Objects.requireNonNull(member, "жалующийся обязателен");
        Objects.requireNonNull(now, "момент подачи обязателен");
        if (!task.isStanding()) {
            throw new IllegalArgumentException(
                    "претензия возможна только к постоянной работе");
        }
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(), task.getCommunity())) {
            throw new IllegalStateException(
                    "подать претензию может только член сообщества работы");
        }
        task.requireWorkOpen("претензию можно подать только к работе в работе");
        return new StandingComplaint(task, member, now);
    }

    /**
     * Закрывает разбор претензии ({@code BR-VOTE-17}).
     *
     * <p>Претензия закрывается один раз: повторный разбор не должен менять
     * состоявшееся решение о работе.
     *
     * @param terminated доказана ли претензия — то есть прекращена ли работа
     * @param now        момент решения
     * @throws IllegalStateException если претензия уже закрыта
     */
    public void resolve(boolean terminated, Instant now) {
        Objects.requireNonNull(now, "момент решения обязателен");
        if (!isOpen()) {
            throw new IllegalStateException("претензия уже рассмотрена");
        }
        this.terminated = terminated;
        this.resolvedAt = now;
    }

    /**
     * Претензия ещё рассматривается.
     *
     * @return {@code true}, если решение не принято
     */
    public boolean isOpen() {
        return resolvedAt == null;
    }

    @Override
    public String toString() {
        return "StandingComplaint{id=" + id + ", open=" + isOpen()
                + ", terminated=" + terminated + "}";
    }
}
