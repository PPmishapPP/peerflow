package ru.peerflow.recognition.domain;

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

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Жест признания: кто, кому, за какую работу и сколько ({@code BR-RECOG-3}).
 *
 * <p>Отдельная запись, а не только строка журнала репутации. Журнал отвечает
 * «что я получил», а жест — «кто отдал и что потратил». Без него провенанс был
 * бы односторонним: получатель видит сумму, но проверить, что дающий
 * действительно имел это признание, нечем ({@code design.md}, решение 2).
 *
 * <p>Жест неизменяем и не отзывается ({@code BR-RECOG-4}): у сущности нет
 * сеттеров, а в базе журнал репутации защищён триггером «только дописывать».
 * Отзыв сделал бы награду предметом торга.
 *
 * <p>Предмет полиморфный — задача или подзадача. Две ссылки вместо пары
 * «вид + идентификатор» дали бы схеме состояние «жест сразу за двумя работами»,
 * а исполнитель определяется по предмету, а не хранится здесь: он мог
 * смениться, и жест должен вести к работе, а не к снимку ответственного.
 */
@Entity
@Table(name = "recognition_gift")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecognitionGift extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Кто отдал признание. */
    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "from_member_id", nullable = false, updatable = false)
    private User from;

    /** Кто получил признание; растёт его репутация. */
    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "to_member_id", nullable = false, updatable = false)
    private User to;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "subject_kind", nullable = false, updatable = false, length = 16)
    private RecognitionSubjectKind subjectKind;

    @Column(name = "subject_id", nullable = false, updatable = false)
    private UUID subjectId;

    /** Сколько единиц признания передано; равно прибавке репутации. */
    @Column(name = "points", nullable = false, updatable = false)
    private long points;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /**
     * Сутки, за которые переведена доля подписки ({@code BR-WORK-4}).
     *
     * <p>Пусто у разового жеста: он не привязан к периоду. Заполнено только у
     * перевода по подписке, и тогда пара {@code (subject, period, from)} —
     * ключ идемпотентности: один подписчик оплачивает одни сутки один раз.
     */
    @Column(name = "period_start", updatable = false)
    private Instant periodStart;

    private RecognitionGift(User from, User to, RecognitionSubject subject,
                           long points, Instant periodStart, Instant now) {
        this.from = from;
        this.to = to;
        this.subjectKind = subject.kind();
        this.subjectId = subject.id();
        this.points = points;
        this.periodStart = periodStart;
        this.createdAt = now;
    }

    /**
     * Создаёт жест признания ({@code BR-RECOG-3}).
     *
     * <p>Проверяет только то, что относится к самой записи: «не себе» и
     * «положительное число». Достаточность запаса, членство и наличие
     * исполнителя у работы — не свойства жеста, их спрашивает сервис: жест не
     * знает ни о норме, ни о мандатах.
     *
     * @param from    кто признаёт
     * @param to      кого признают
     * @param subject за какую работу
     * @param points  сколько единиц; должно быть больше нуля
     * @param now     момент жеста
     * @return запись жеста
     * @throws IllegalArgumentException если признают себя или очков не положительно
     */
    public static RecognitionGift create(User from, User to, RecognitionSubject subject,
                                         long points, Instant now) {
        return create(from, to, subject, points, null, now);
    }

    /**
     * Создаёт перевод по подписке за конкретные сутки ({@code BR-WORK-4}).
     *
     * <p>Это тот же жест признания — от подписчика держателю за работу, — но с
     * указанием периода. Новая причина репутации не нужна: она растёт из
     * признания по {@code BR-REP-1}, а вид оплаты виден по провенансу
     * ({@code design.md}, решение 5).
     *
     * <p>Проверка остатка запаса к такому переводу не применяется
     * ({@code BR-RECOG-3}): подписка оплачивается из дневного пополнения по
     * {@code BR-WORK-8}, а остаток — это то, что осталось после неё.
     *
     * @param from        подписчик
     * @param to          держатель
     * @param subject     работа
     * @param points      доля подписки за период; больше нуля
     * @param periodStart полночь UTC оплачиваемых суток
     * @param now         момент перевода
     * @return запись перевода
     * @throws IllegalArgumentException если признают себя, очков не положительно
     *                                  или период не задан
     */
    public static RecognitionGift forPeriod(User from, User to, RecognitionSubject subject,
                                            long points, Instant periodStart, Instant now) {
        Objects.requireNonNull(periodStart, "период оплаты обязателен");
        return create(from, to, subject, points, periodStart, now);
    }

    private static RecognitionGift create(User from, User to, RecognitionSubject subject,
                                          long points, Instant periodStart, Instant now) {
        Objects.requireNonNull(from, "дающий обязателен");
        Objects.requireNonNull(to, "получатель обязателен");
        Objects.requireNonNull(subject, "работа обязательна");
        Objects.requireNonNull(now, "момент жеста обязателен");
        if (samePerson(from, to)) {
            throw new IllegalArgumentException("признать самого себя нельзя");
        }
        if (points <= 0) {
            throw new IllegalArgumentException("признание передаётся только положительное");
        }
        return new RecognitionGift(from, to, subject, points, periodStart, now);
    }

    /**
     * Предмет жеста.
     *
     * @return вид работы и её идентификатор
     */
    public RecognitionSubject subject() {
        return new RecognitionSubject(subjectKind, subjectId);
    }

    /**
     * Это один и тот же человек.
     *
     * <p>Сравнение по идентификатору, а не по полям: два аккаунта с одинаковым
     * именем — разные люди. Ещё не сохранённые сущности идентификатора не имеют,
     * поэтому для них годится только совпадение объектов: иначе два новых
     * человека «были бы» одним и тем же и запрет срабатывал бы ложно.
     */
    private static boolean samePerson(User from, User to) {
        if (from == to) {
            return true;
        }
        UUID fromId = from.getId();
        return fromId != null && fromId.equals(to.getId());
    }

    @Override
    public String toString() {
        return "RecognitionGift{id=" + id + ", points=" + points
                + ", subjectKind=" + subjectKind + "}";
    }
}
