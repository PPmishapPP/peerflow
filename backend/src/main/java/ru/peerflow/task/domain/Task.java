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

import org.hibernate.proxy.HibernateProxy;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.domain.ProposalStage;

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
public class Task {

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
    private Set<ClosureVote> closureVotes = new LinkedHashSet<>();

    protected Task() {
    }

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
     * Закрывает выполненную задачу ({@code BR-LIFE-9}).
     *
     * @param now момент закрытия
     * @throws IllegalStateException если задача уже не в работе
     */
    public void close(Instant now) {
        Objects.requireNonNull(now, "момент закрытия обязателен");
        requireWorkOpen("закрыть можно только задачу в работе");
        this.stage = TaskStage.CLOSED;
        this.decidedAt = now;
        this.closureOpenedAt = null;
    }

    /**
     * Назначает бюджет задачи по цене лидера ({@code BR-LIFE-6},
     * {@code BR-BUDGET-3}, {@code BR-BUDGET-7}).
     *
     * <p>Вызывается только при выдаче мандата: бюджет задачи — это цена
     * действующего лидера, и другого источника у него нет. Поэтому сумма
     * проверяется сразу — мандат без бюджета превратил бы отчёт и траты в
     * задачу без счёта.
     *
     * @param price цена лидера
     * @throws IllegalArgumentException если цена не положительна или больше
     *                                  утверждённого потолка
     */
    public void assignTaskBudget(long price) {
        if (price <= 0) {
            throw new IllegalArgumentException("бюджет задачи должен быть больше нуля");
        }
        long ceiling = proposal.getBudget();
        if (price > ceiling) {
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

    public UUID getId() {
        return id;
    }

    public Proposal getProposal() {
        return proposal;
    }

    public Community getCommunity() {
        return community;
    }

    public TaskStage getStage() {
        return stage;
    }

    /**
     * Бюджет задачи — цена действующего лидера ({@code BR-BUDGET-3}).
     *
     * @return сумма; {@code null}, пока лидера нет
     */
    public Long getTaskBudget() {
        return taskBudget;
    }

    /**
     * Потолок бюджета, утверждённый сообществом ({@code BR-BUDGET-2}).
     *
     * <p>Живёт у предложения и после решения не меняется — задача лишь
     * сверяется с ним.
     *
     * @return потолок в рублях
     */
    public long getCeiling() {
        return proposal.getBudget();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    /**
     * Когда лидер запустил процедуру закрытия ({@code BR-LIFE-8}).
     *
     * @return момент запуска; {@code null} — процедура не запускалась
     */
    public Instant getClosureOpenedAt() {
        return closureOpenedAt;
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
        Task other = (Task) o;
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
        return "Task{id=" + id + ", stage=" + stage + ", taskBudget=" + taskBudget + "}";
    }
}
