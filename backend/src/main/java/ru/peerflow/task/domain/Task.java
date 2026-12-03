package ru.peerflow.task.domain;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.domain.ProposalStage;
import ru.peerflow.proposal.domain.WorkKind;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Задача — работа по принятому предложению ({@code BR-TASK-1}–{@code BR-TASK-5}).
 *
 * <p>Что здесь, а что в {@link Proposal}: предложение отвечает на вопрос
 * «делаем ли» и после решения становится архивом ({@code BR-LIFE-2}). Всё, что
 * начинается после «делаем», — лидер, бюджет, отчёты, закрытие — живёт в
 * задаче. Поэтому задача может закрыться, остаться без лидера
 * ({@code BR-TASK-4}) или быть прочитанной после закрытия
 * ({@code BR-TASK-5}), не задевая предложение.
 *
 * <p>Задача всегда одна на предложение: это свойство схемы
 * ({@code UNIQUE (proposal_id)}), а не проверка в сервисе. Поэтому повторное
 * применение решения «делаем» не создаёт вторую задачу
 * ({@code BR-TASK-1}), и идемпотентность не нужно изобретать в коде.
 *
 * <p>Голоса «выполнено / не выполнено» — часть агрегата: вне задачи они не
 * имеют смысла и умирают вместе с ней ({@code cascade = ALL},
 * {@code orphanRemoval}).
 */
@Entity
@Table(name = "task")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Task extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /**
     * Предложение, из которого создана задача ({@code BR-TASK-2}).
     *
     * <p>Ссылка обязательна и уникальна: задачи без предложения не бывает
     * ({@code BR-TASK-1}), и двух задач по одному решению — тоже.
     */
    @NotNull
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "proposal_id", nullable = false, updatable = false)
    private Proposal proposal;

    /** Сообщество, в котором ведётся работа ({@code BR-PRIV-1}). */
    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "community_id", nullable = false, updatable = false)
    private Community community;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "stage", nullable = false, length = 16)
    private TaskStage stage = TaskStage.IN_WORK;

    /**
     * Почему задача закончилась ({@code BR-TASK-7}).
     *
     * <p>Пишется один раз вместе с закрытием и дальше только читается. У задачи
     * в работе причины нет: «ещё не кончилась» — не причина.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", length = 16)
    private TaskEndReason endReason;

    /**
     * Бюджет задачи — цена действующего лидера ({@code BR-BUDGET-3},
     * {@code BR-BUDGET-7}).
     *
     * <p>Не потолок: потолок утвердило сообщество и он остаётся у предложения.
     * Пока лидера нет, значения нет — задача ждёт поддержанного кандидата
     * ({@code BR-TASK-4}), и тратить некому.
     */
    @Column(name = "task_budget")
    private Long taskBudget;

    /** Когда задача создана — то есть когда сообщество сказало «делаем». */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** Когда сообщество закрыло задачу ({@code BR-LIFE-9}); иначе {@code null}. */
    @Column(name = "decided_at")
    private Instant decidedAt;

    /**
     * Когда лидер запустил процедуру закрытия ({@code BR-LIFE-8}).
     *
     * <p>Отдельно от {@link #decidedAt}: начало процедуры и её итог — разные
     * события, и срок голосования отсчитывается от запуска.
     */
    @Column(name = "closure_opened_at")
    private Instant closureOpenedAt;

    @OneToMany(mappedBy = "task", cascade = CascadeType.ALL, orphanRemoval = true)
    @Getter(AccessLevel.NONE)
    private Set<ClosureVote> closureVotes = new LinkedHashSet<>();

    private Task(Proposal proposal, Instant now) {
        this.proposal = proposal;
        this.community = proposal.getCommunity();
        this.createdAt = now;
    }

    /**
     * Создаёт задачу по принятому предложению ({@code BR-TASK-1}).
     *
     * <p>Вызывается только в транзакции решения «делаем»: лидер выбирается уже
     * по задаче, поэтому задача появляется до выборов.
     *
     * @param proposal принятое предложение
     * @param now      момент решения
     * @return задача в стадии «В работе»
     * @throws IllegalStateException если предложение ещё не принято
     */
    public static Task create(Proposal proposal, Instant now) {
        Objects.requireNonNull(proposal, "предложение обязательно");
        Objects.requireNonNull(now, "момент создания обязателен");
        if (proposal.getStage() != ProposalStage.ACCEPTED) {
            throw new IllegalStateException(
                    "задача создаётся только по принятому предложению: "
                            + proposal.getStage());
        }
        return new Task(proposal, now);
    }

    /**
     * Открывает голосование «выполнено / не выполнено» ({@code BR-LIFE-8}).
     *
     * <p>Проверку «это лидер запустил» делает сервис: у задачи нет мандата, и
     * вопрос «кто вправе» — не её. Здесь только правило «процедура уже идёт
     * или задача закрыта».
     *
     * @param now момент запуска
     * @throws IllegalStateException если задача закрыта или процедура уже идёт
     */
    public void openClosure(Instant now) {
        Objects.requireNonNull(now, "момент запуска обязателен");
        requireWorkOpen("закрыть можно только задачу в работе");
        if (closureOpenedAt != null) {
            throw new IllegalStateException("процедура закрытия уже запущена");
        }
        // Голоса прошлой попытки не переносятся: сообщество отвечает на новый
        // вопрос — «выполнено ли сейчас», а не подтверждает старый ответ.
        closureVotes.clear();
        this.closureOpenedAt = now;
    }

    /**
     * Отменяет процедуру закрытия: сообщество решило «не выполнено»
     * ({@code BR-OVER-9}).
     *
     * <p>Задача остаётся в работе: «не выполнено» — требование доработать, а не
     * отказ. Голоса очищаются, чтобы следующая попытка начиналась с чистого
     * листа.
     *
     * @param now момент решения
     */
    public void cancelClosure(Instant now) {
        requireClosureOpen();
        Objects.requireNonNull(now, "момент решения обязателен");
        this.closureOpenedAt = null;
        this.closureVotes.clear();
    }

    /**
     * Прерывает процедуру закрытия без решения ({@code BR-LEADER-9}).
     *
     * <p>Вызывается при смене лидера: голосование вёл прежний лидер, и оно не
     * должно закрыть задачу за него. В отличие от {@link #cancelClosure(Instant)}
     * это не «не выполнено», а «вопрос снят»: новый лидер запускает процедуру
     * заново.
     */
    public void abortClosure() {
        this.closureOpenedAt = null;
        this.closureVotes.clear();
    }

    /**
     * Закрывает задачу с причиной окончания ({@code BR-LIFE-9},
     * {@code BR-TASK-7}).
     *
     * <p>Причина записывается один раз и не переписывается: задача не может
     * закончиться дважды, а задним числом объяснение меняют только те, кому это
     * выгодно. Поэтому закрытая задача отклоняет и повторное закрытие, и новую
     * причину — независимо от того, каким путём её пытаются поставить.
     *
     * @param now    момент закрытия
     * @param reason почему работа закончилась
     * @throws IllegalStateException если задача уже не в работе
     */
    public void close(Instant now, TaskEndReason reason) {
        Objects.requireNonNull(now, "момент закрытия обязателен");
        Objects.requireNonNull(reason, "причина окончания обязательна");
        requireWorkOpen("закрыть можно только задачу в работе");
        if (endReason != null) {
            throw new IllegalStateException(
                    "причина окончания уже записана: " + endReason);
        }
        this.stage = TaskStage.CLOSED;
        this.endReason = reason;
        this.decidedAt = now;
        this.closureOpenedAt = null;
    }

    /**
     * Назначает бюджет задачи по цене лидера ({@code BR-LIFE-6},
     * {@code BR-BUDGET-3}, {@code BR-BUDGET-7}, {@code BR-BUDGET-12}).
     *
     * <p>Вызывается только при выдаче мандата: бюджет задачи — это цена
     * действующего лидера, и другого источника у него нет. Три состояния цены
     * дают три разных бюджета ({@code design.md}, решение 3):
     * <ul>
     *   <li>{@code null} — «согласен с потолком»: бюджет равен потолку, а если
     *       потолка нет, бюджета нет;</li>
     *   <li>{@code 0} — «бесплатно»: бюджета нет, тратить нечего;</li>
     *   <li>{@code > 0} — своя цена, не выше потолка, если он есть.</li>
     * </ul>
     * Отдельного признака «бесплатная работа» нет: {@code taskBudget == null}
     * уже значит «тратить нечего», как и «лидера нет».
     *
     * @param price цена лидера; {@code null} — согласен с потолком
     * @throws IllegalArgumentException если цена отрицательна или больше
     *                                  утверждённого потолка
     */
    public void assignTaskBudget(Long price) {
        Long ceiling = ceiling();
        if (price == null) {
            this.taskBudget = ceiling;
            return;
        }
        if (price < 0) {
            throw new IllegalArgumentException("цена лидера не бывает отрицательной");
        }
        if (price == 0) {
            this.taskBudget = null;
            return;
        }
        if (ceiling != null && price > ceiling) {
            throw new IllegalArgumentException(
                    "цена лидера больше потолка бюджета: " + price + " > " + ceiling);
        }
        this.taskBudget = price;
    }

    /**
     * Сбрасывает бюджет задачи, когда лидера больше нет ({@code BR-BUDGET-7}).
     *
     * <p>Потолок остаётся: его утвердило сообщество и не отзывало. Пустой
     * бюджет задачи значит «лидера нет», а не «задача ничего не стоит».
     */
    public void clearTaskBudget() {
        this.taskBudget = null;
    }

    /**
     * Проверяет, что задача ещё в работе ({@code BR-TASK-5}).
     *
     * <p>Закрытая задача только читается: новые отчёты, комментарии, метки,
     * траты и голоса в неё не принимаются.
     *
     * @param action что пытаются сделать — попадёт в сообщение об ошибке
     * @throws IllegalStateException если задача закрыта
     */
    public void requireWorkOpen(String action) {
        if (stage != TaskStage.IN_WORK) {
            throw new IllegalStateException(action + ": " + stage);
        }
    }

    /**
     * Голосует «выполнено / не выполнено» или меняет ответ
     * ({@code BR-VOTE-5}, {@code BR-OVER-9}).
     *
     * @param voter     действующий член сообщества
     * @param completed {@code true} — «выполнено»
     * @throws IllegalStateException если процедура закрытия не идёт
     */
    public void castClosureVote(User voter, boolean completed) {
        Objects.requireNonNull(voter, "голосующий обязателен");
        requireClosureOpen();
        if (!voter.isActiveMember() || !Objects.equals(voter.getCommunity(), community)) {
            throw new IllegalStateException("голосовать может только член сообщества");
        }
        ClosureVote existing = closureVoteOf(voter);
        if (existing == null) {
            closureVotes.add(new ClosureVote(this, voter, completed));
        } else {
            existing.changeTo(completed);
        }
    }

    /**
     * Голос этого человека по выполнению, если он есть.
     *
     * @param candidate член сообщества
     * @return голос или {@code null}
     */
    public ClosureVote closureVoteOf(User candidate) {
        return closureVotes.stream()
                .filter(vote -> vote.isCastBy(candidate))
                .findFirst()
                .orElse(null);
    }

    /**
     * Сводка голосов «выполнено / не выполнено» ({@code BR-VOTE-5}).
     *
     * @return сводка: {@code completed} — «выполнено»
     */
    public ClosureTally closureTally() {
        long completed = closureVotes.stream().filter(ClosureVote::isCompleted).count();
        return new ClosureTally(completed, closureVotes.size() - completed);
    }

    /**
     * Идёт ли сейчас голосование «выполнено / не выполнено».
     *
     * @return {@code true}, если лидер запустил процедуру и задача в работе
     */
    public boolean isClosureOpen() {
        return stage == TaskStage.IN_WORK && closureOpenedAt != null;
    }

    /**
     * Проверяет, что голосование по выполнению идёт.
     *
     * @throws IllegalStateException если процедура не запущена или задача уже
     *                               закрыта
     */
    public void requireClosureOpen() {
        if (!isClosureOpen()) {
            throw new IllegalStateException(
                    "голосование по выполнению не идёт: " + stage);
        }
    }

    /**
     * Потолок бюджета разовой работы, утверждённый сообществом
     * ({@code BR-BUDGET-2}).
     *
     * <p>Живёт у предложения и после решения не меняется — задача лишь
     * сверяется с ним. {@code null} — денег нет: у постоянной работы потолка
     * нет вовсе, у разовой его мог не указать автор ({@code BR-BUDGET-11}).
     *
     * <p>Отдельное чтение, а не общий «бюджет работы»: у постоянной работы
     * сумма другая — {@link #monthlyBudget()} на календарный месяц, и путать
     * их значило бы считать остаток не по той величине.
     *
     * @return потолок в рублях; {@code null} — работы без потолка
     */
    public Long ceiling() {
        return isStanding() ? null : proposal.getBudget();
    }

    /**
     * Денежный бюджет постоянной работы на календарный месяц
     * ({@code BR-BUDGET-13}).
     *
     * <p>Живёт у предложения и утверждён тем же голосованием «делаем», что и
     * ставка. {@code null} — денег нет или работа разовая. У разовой работы
     * денежная сумма другая — {@link #ceiling()}.
     *
     * @return месячный бюджет в рублях; {@code null} — денег нет
     */
    public Long monthlyBudget() {
        return isStanding() ? proposal.getMonthlyBudget() : null;
    }

    /**
     * Вид работы ({@code BR-TASK-6}).
     *
     * <p>Читается через предложение, как и потолок: тип утвердило то же
     * голосование «делаем», и копия в задаче стала бы вторым источником правды
     * там, где меняться уже нельзя.
     *
     * @return разовая или постоянная работа
     */
    public WorkKind kind() {
        return proposal.getKind();
    }

    /**
     * Работа постоянная ({@code BR-TASK-6}).
     *
     * @return {@code true}, если задача ведёт постоянную обязанность
     */
    public boolean isStanding() {
        return kind() == WorkKind.STANDING;
    }

    /**
     * Ставка признания в сутки ({@code BR-WORK-2}).
     *
     * <p>Пусто у разовой работы: её стоимость — потолок и цена лидера, а не
     * повторяющийся платёж.
     *
     * @return ставка в сутки; {@code null} у разовой работы
     */
    public Long rate() {
        return proposal.getRate();
    }

    /**
     * Голоса «выполнено / не выполнено» только для чтения.
     *
     * @return неизменяемое представление голосов
     */
    public Set<ClosureVote> getClosureVotes() {
        return Collections.unmodifiableSet(closureVotes);
    }

    @Override
    public String toString() {
        return "Task{id=" + id + ", stage=" + stage + ", taskBudget=" + taskBudget + "}";
    }
}
