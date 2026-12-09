package ru.peerflow.proposal.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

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
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.relevance.domain.Relevance;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Предложение сообщества: вопрос «делаем ли»
 * ({@code BR-OVER-2}, {@code BR-LIFE-1}).
 *
 * <p>После решения предложение становится архивом: обсуждение, голоса и метки
 * остаются читаемыми, но новые сообщения и метки не принимаются
 * ({@code BR-LIFE-2}). Работа по принятому предложению — отдельный агрегат
 * {@link ru.peerflow.task.domain.Task} ({@code BR-TASK-1}); здесь нет ни
 * лидера, ни бюджета задачи, ни закрытия.
 *
 * <p>Главные правила собраны здесь, а не в сервисе:
 * <ul>
 *   <li>вид работы задаётся при внесении и не меняется
 *       ({@code BR-WORK-1}, {@code BR-TASK-6});</li>
 *   <li>у разовой работы бюджет — потолок, которого может не быть; у
 *       постоянной — положительная ставка в сутки, обязанности и
 *       необязательный денежный бюджет на месяц ({@code BR-BUDGET-2},
 *       {@code BR-BUDGET-11}, {@code BR-BUDGET-13});</li>
 *   <li>голосовать может только действующий член сообщества, один голос на
 *       человека ({@code BR-VOTE-1}, {@code BR-VOTE-2});</li>
 *   <li>голос можно поменять, пока голосование не закрыто
 *       ({@code BR-VOTE-13});</li>
 *   <li>стадия меняется только по решению сообщества
 *       ({@code BR-LIFE-4}).</li>
 * </ul>
 *
 * <p>Когда голосование закрыто, решает не сущность, а {@link VotingRules} —
 * срок и досрочка зависят от числа членов сообщества и настроек, которых у
 * предложения нет. Сущность только знает, что после закрытия голоса больше не
 * принимаются.
 *
 * <p>Голоса — часть агрегата: они не имеют смысла вне предложения, поэтому
 * живут и умирают вместе с ним ({@code cascade = ALL}, {@code orphanRemoval}).
 */
@Entity
@Table(name = "proposal")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Proposal extends BaseEntity {

    /**
     * Предел длины описания ({@code BR-FORMAT-2}).
     *
     * <p>Документ с таблицами, разделами и опросами легко занимает десятки
     * тысяч символов; 40 000 — запас, который человеку можно назвать словами
     * («до 40 тысяч символов»). Колонка остаётся {@code text}: ограничение —
     * правило, а не тип хранилища ({@code design.md}, решение 8).
     */
    public static final int MAX_DESCRIPTION_LENGTH = 40_000;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Кто внёс предложение. */
    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;

    /** Сообщество, в котором предложение обсуждается ({@code BR-PRIV-1}). */
    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    /** Тема — короткая формулировка, по ней предложение узнают в списке. */
    @NotBlank
    @Size(max = 200)
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    /** Описание: что и зачем делаем. */
    @NotBlank
    @Size(max = MAX_DESCRIPTION_LENGTH)
    @Column(name = "description", nullable = false, columnDefinition = "text")
    private String description;
    /**
     * Вид работы ({@code BR-WORK-1}, {@code BR-TASK-6}).
     *
     * <p>Задаётся при внесении и после решения не меняется: этим же решением
     * утверждается стоимость работы. Значение по умолчанию — разовая, чтобы
     * строки, внесённые до появления постоянной работы, читались как раньше.
     */
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 16)
    private WorkKind kind = WorkKind.ONE_OFF;

    /**
     * Потолок бюджета в рублях ({@code BR-BUDGET-2}).
     *
     * <p>Это именно потолок: автор задаёт верхнюю границу того, сколько задача
     * может стоить, а конкретную цену называет тот, кто берётся её выполнить
     * ({@link ru.peerflow.legitimacy.domain.Candidacy}). Сообщество утверждает
     * потолок, голосуя «делаем» ({@code BR-BUDGET-3}). После решения потолок
     * остаётся у предложения и служит границей цены лидера
     * ({@code BR-BUDGET-8}).
     *
     * <p>{@code null} — у работы денег нет: разовая работа без потолка
     * бесплатна, пока лидер не назовёт свою цену ({@code BR-BUDGET-2},
     * {@code BR-BUDGET-12}). Ноль недопустим: он означал бы «потолок есть, но
     * нулевой», а это то же самое, что денег нет, — два состояния на один факт.
     *
     * <p>В MVP бюджет виртуальный — это учёт, а не касса
     * ({@code BR-BUDGET-6}). Копейки не нужны: целое число не даёт ошибок
     * округления и совпадает с тем, что человек вводит на экране.
     */
    @Positive
    @Column(name = "budget", updatable = false)
    private Long budget;

    /**
     * Денежный бюджет постоянной работы на календарный месяц
     * ({@code BR-BUDGET-13}, {@code BR-BUDGET-14}).
     *
     * <p>Утверждается тем же голосованием «делаем», что и ставка, и после
     * решения не меняется. {@code null} — работы без денег. Остаток месяца не
     * хранится: он считается по тратам работы за месяц, а не пишется сюда.
     */
    @Positive
    @Column(name = "monthly_budget", updatable = false)
    private Long monthlyBudget;

    /**
     * Ставка признания в сутки ({@code BR-WORK-2}).
     *
     * <p>Заменяет потолок у постоянной работы: потолок отвечает «сколько всего»,
     * а ставка — «сколько в сутки, пока работа идёт». Автор задаёт её вместе с
     * предложением, и то же голосование «делаем» её утверждает — отдельного
     * голосования о цене нет ({@code BR-LIFE-4}). После решения ставка
     * неизменна: поменять её можно только новым предложением.
     *
     * <p>Пусто у разовой работы: «ставки нет» и «ставка ноль» — разные вещи.
     */
    @Column(name = "rate", updatable = false)
    private Long rate;

    /**
     * Обязанности постоянной работы ({@code BR-WORK-1}).
     *
     * <p>Описание отвечает «что и зачем делаем», обязанности — «что человек
     * должен делать каждый день». Для разовой работы их нет: её результат
     * виден, и перечислять процесс незачем.
     */
    @Column(name = "duties", updatable = false, columnDefinition = "text")
    private String duties;

    /**
     * Срок постоянной работы ({@code BR-WORK-1}, {@code BR-WORK-7}).
     *
     * <p>Пусто — работа бессрочная, и заканчивается она только решением
     * сообщества о прекращении. У разовой работы срока нет вовсе: её закрывают
     * по выполнению ({@code BR-LIFE-8}).
     */
    @Column(name = "term_end", updatable = false)
    private Instant termEnd;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "stage", nullable = false, length = 16)
    private ProposalStage stage = ProposalStage.DISCUSSION;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /**
     * Когда открылось текущее голосование ({@code BR-VOTE-9}).
     *
     * <p>Заполняется при внесении. Отдельная колонка осталась от прежней
     * модели: срок голосования считается от неё, а не от {@code createdAt},
     * чтобы пережить перенос данных и не зависеть от правок времени создания.
     */
    @Column(name = "voting_opened_at")
    @Getter(AccessLevel.NONE)
    private Instant votingOpenedAt;

    /** Момент решения — приняли или отклонили; иначе {@code null}. */
    @Column(name = "decided_at")
    private Instant decidedAt;

    @OneToMany(mappedBy = "proposal", cascade = CascadeType.ALL, orphanRemoval = true)
    @Getter(AccessLevel.NONE)
    private Set<DecisionVote> votes = new LinkedHashSet<>();

    /**
     * Метки «по делу» ({@code BR-RANK-6}): часть агрегата, потому что без
     * предложения не имеют смысла и меняются только через
     * {@link #react(User, RelevanceMark)}.
     */
    @OneToMany(mappedBy = "proposal", cascade = CascadeType.ALL, orphanRemoval = true)
    @Getter(AccessLevel.NONE)
    private Set<ProposalReaction> reactions = new LinkedHashSet<>();

    /**
     * Изображения описания ({@code BR-FORMAT-3}).
     *
     * <p>Часть агрегата: картинка без предложения не видна никому, а удаление
     * предложения уносит и файлы записями ({@code ON DELETE CASCADE}).
     */
    @OneToMany(mappedBy = "proposal", cascade = CascadeType.ALL, orphanRemoval = true)
    @Getter(AccessLevel.NONE)
    private Set<ProposalImage> images = new LinkedHashSet<>();

    /**
     * Совещательные опросы описания ({@code BR-POLL-1}).
     *
     * <p>Часть агрегата, но не часть решения: {@link #tally()} и
     * {@link #relevance} о них не знают ({@code BR-POLL-1}, {@code BR-VOTE-6}).
     */
    @OneToMany(mappedBy = "proposal", cascade = CascadeType.ALL, orphanRemoval = true)
    @Getter(AccessLevel.NONE)
    private Set<ProposalPoll> polls = new LinkedHashSet<>();

    private Proposal(User author, Community community, String title,
                     String description, WorkTerms terms) {
        this.author = author;
        this.community = community;
        this.title = title;
        this.description = description;
        this.kind = terms.kind();
        this.budget = terms.budget();
        this.monthlyBudget = terms.monthlyBudget();
        this.rate = terms.rate();
        this.duties = terms.duties();
        this.termEnd = terms.termEnd();
    }

    /**
     * Вносит предложение ({@code BR-OVER-2}, {@code BR-LIFE-1}).
     *
     * <p>Потолок бюджета необязателен: работа без денег — это полноценное
     * предложение, а не «забыли заполнить» ({@code BR-BUDGET-2}). Если потолок
     * указан, он должен быть больше нуля; сообщество утверждает его вместе с
     * решением ({@code BR-BUDGET-3}). Конкретную цену называет кандидат в
     * лидеры ({@link ru.peerflow.legitimacy.domain.Candidacy}).
     *
     * <p>Эта перегрузка — для разовой работы; постоянная вносится через
     * {@link #create(User, Community, String, String, WorkTerms, Instant)}.
     *
     * @param author      действующий член сообщества
     * @param community   сообщество, где предлагают
     * @param title       тема предложения
     * @param description описание
     * @param budget      потолок бюджета в рублях; {@code null} — работы без
     *                    денег, иначе больше нуля
     * @param now         момент внесения — от него отсчитывается срок
     *                    голосования ({@code BR-VOTE-9})
     * @return новое предложение в стадии {@link ProposalStage#DISCUSSION}
     * @throws IllegalArgumentException если потолок не положителен
     * @throws IllegalStateException    если автор не действующий член
     *                                  сообщества ({@code BR-VOTE-1})
     */
    public static Proposal create(User author, Community community, String title,
                                  String description, Long budget, Instant now) {
        return create(author, community, title, description, WorkTerms.oneOff(budget), now);
    }

    /**
     * Вносит предложение с явно выбранным видом работы ({@code BR-WORK-1},
     * {@code BR-WORK-2}).
     *
     * <p>Вид и стоимость проверяет {@link WorkTerms}: у разовой работы — только
     * потолок (возможно, отсутствующий), у постоянной — ставка и обязанности при
     * отсутствии потолка и необязательном месячном бюджете. Одна проверка на два
     * входа (домен и запрос клиента) не даёт появиться состоянию «постоянная
     * работа с потолком».
     *
     * @param author      действующий член сообщества
     * @param community   сообщество, где предлагают
     * @param title       тема предложения
     * @param description описание
     * @param terms       вид работы и её стоимость
     * @param now         момент внесения
     * @return новое предложение в стадии {@link ProposalStage#DISCUSSION}
     * @throws IllegalArgumentException если условия работы противоречивы
     * @throws IllegalStateException    если автор не действующий член
     *                                  сообщества ({@code BR-VOTE-1})
     */
    public static Proposal create(User author, Community community, String title,
                                  String description, WorkTerms terms, Instant now) {
        Objects.requireNonNull(author, "автор обязателен");
        Objects.requireNonNull(community, "сообщество обязательно");
        Objects.requireNonNull(terms, "условия работы обязательны");
        Objects.requireNonNull(now, "момент внесения обязателен");
        if (!author.isActiveMember() || !Objects.equals(author.getCommunity(), community)) {
            throw new IllegalStateException("вносить предложение может только член сообщества");
        }
        String text = description == null ? "" : description.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("описание обязательно");
        }
        if (text.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException(
                    "описание длиннее " + MAX_DESCRIPTION_LENGTH
                            + " символов — введённый текст не сохранён, сократите его");
        }
        Proposal proposal = new Proposal(author, community, title, text, terms);
        proposal.createdAt = now;
        proposal.votingOpenedAt = now;
        return proposal;
    }

    /**
     * Работа постоянная ({@code BR-WORK-1}).
     *
     * @return {@code true}, если это постоянная обязанность, а не разовая задача
     */
    public boolean isStanding() {
        return kind == WorkKind.STANDING;
    }

    /**
     * Истёк ли срок постоянной работы ({@code BR-WORK-7}).
     *
     * <p>Сравнение при чтении, а не по таймеру: срок — дата, записанная при
     * внесении, и она не продлевается от того, что действие не выполняли
     * вручную.
     *
     * @param now момент проверки
     * @return {@code true}, если срок был задан и уже наступил
     */
    public boolean termExpiredAt(Instant now) {
        Objects.requireNonNull(now, "момент проверки обязателен");
        return termEnd != null && !now.isBefore(termEnd);
    }

    /**
     * Голосует «делаем / не делаем» или меняет свой голос ({@code BR-VOTE-4},
     * {@code BR-VOTE-13}).
     *
     * <p>Повторный голос не создаёт вторую строку: голос человека один, меняется
     * только его направление ({@code BR-VOTE-2}). Это делает быстрые повторные
     * нажатия на клиенте безопасными.
     *
     * @param voter    действующий член сообщества
     * @param inFavor  {@code true} — «делаем», {@code false} — «не делаем»
     * @throws IllegalStateException если голосование закрыто или голосует
     *                               не член этого сообщества
     */
    public void castVote(User voter, boolean inFavor) {
        Objects.requireNonNull(voter, "голосующий обязателен");
        requireVotingOpen();
        if (!voter.isActiveMember() || !Objects.equals(voter.getCommunity(), community)) {
            throw new IllegalStateException("голосовать может только член сообщества");
        }
        DecisionVote existing = voteOf(voter);
        if (existing == null) {
            votes.add(new DecisionVote(this, voter, inFavor));
        } else {
            existing.changeTo(inFavor);
        }
    }

    /**
     * Проверяет, голосовал ли уже этот человек.
     *
     * @param candidate член сообщества
     * @return {@code true}, если голос уже подан
     */
    public boolean hasVotedBy(User candidate) {
        return voteOf(candidate) != null;
    }

    /**
     * Голос этого человека, если он есть.
     *
     * @param candidate член сообщества
     * @return голос или {@code null}
     */
    public DecisionVote voteOf(User candidate) {
        return votes.stream()
                .filter(vote -> vote.isCastBy(candidate))
                .findFirst()
                .orElse(null);
    }

    /**
     * Принимает предложение ({@code BR-LIFE-4}).
     *
     * <p>Лидера на этом шаге ещё нет: задача создаётся в той же транзакции и
     * получает его по правилам легитимности ({@code BR-LEADER-3}).
     *
     * @param now момент решения
     * @throws IllegalStateException если решение уже принято
     */
    public void accept(Instant now) {
        decide(ProposalStage.ACCEPTED, now);
    }

    /**
     * Отклоняет предложение ({@code BR-LIFE-4}).
     *
     * @param now момент решения
     * @throws IllegalStateException если решение уже принято
     */
    public void reject(Instant now) {
        decide(ProposalStage.REJECTED, now);
    }

    /**
     * Проверяет, что обсуждение ещё открыто ({@code BR-LIFE-2}).
     *
     * <p>После решения предложение — архив: сообщения, ответы и метки только
     * читаются. Проверка живёт в домене, а не в контроллере, чтобы её нельзя
     * было обойти новым эндпоинтом.
     *
     * @param action что пытаются сделать — попадёт в сообщение об ошибке
     * @throws IllegalStateException если решение уже принято
     */
    public void requireDiscussionOpen(String action) {
        if (stage != ProposalStage.DISCUSSION) {
            throw new IllegalStateException(action + ": обсуждение закрыто " + stage);
        }
    }

    /**
     * Открыто ли обсуждение прямо сейчас ({@code BR-DISC-3}, {@code BR-DISC-9}).
     *
     * <p>Нужен там, где нельзя бросать исключение: сервер отдаёт признак «можно
     * ответить» в ответе ({@code BR-WEB-15}), а клиент по нему скрывает кнопку.
     *
     * @return {@code true}, пока предложение находится в стадии обсуждения
     */
    public boolean isDiscussionOpen() {
        return stage == ProposalStage.DISCUSSION;
    }

    /**
     * Проверяет, что голосование ещё не закрыто самим предложением.
     *
     * <p>Срок и досрочное закрытие проверяет {@link VotingRules} в сервисе:
     * предложение об этом ничего не знает. Здесь — только переходы стадии,
     * которые уже состоялись.
     *
     * @throws IllegalStateException если стадия уже не
     *                               {@link ProposalStage#DISCUSSION}
     */
    public void requireVotingOpen() {
        if (stage != ProposalStage.DISCUSSION) {
            throw new IllegalStateException("голосование по предложению закрыто: " + stage);
        }
    }

    /**
     * Считает голоса по предложению ({@code BR-VOTE-4}).
     *
     * @return сводка голосов «за» и «против»
     */
    public DecisionTally tally() {
        long votesFor = votes.stream().filter(DecisionVote::isInFavor).count();
        return new DecisionTally(votesFor, votes.size() - votesFor);
    }

    /**
     * Число уникальных участников обсуждения ({@code BR-RANK-6}).
     *
     * <p>Это справка о том, сколько людей причастно к задаче, а не метрика
     * порядка: поднимают предложение только явные метки «по делу»
     * ({@code BR-REL-2}). Объём сообщений не считается — иначе шум поднимал бы
     * предложение.
     *
     * <p>Без авторов сообщений: их знает только дискуссия, и сервис передаёт
     * их в {@link #participants(java.util.Collection)}.
     *
     * @return количество уникальных людей, причастных к предложению
     */
    public long participants() {
        return participants(Set.of());
    }

    /**
     * Число уникальных участников с учётом авторов сообщений
     * ({@code BR-RANK-6}).
     *
     * <p>Автор сообщения — участник обсуждения, но количество сообщений на
     * показатель не влияет: человек учитывается один раз, сколько бы он ни
     * написал.
     *
     * @param extraParticipants авторы сообщений, известные вне агрегата
     * @return количество уникальных людей, причастных к предложению
     */
    public long participants(java.util.Collection<UUID> extraParticipants) {
        Set<UUID> people = votes.stream()
                .map(vote -> vote.getVoter().getId())
                .collect(Collectors.toCollection(HashSet::new));
        // Автор тоже участник, даже если сам не голосовал.
        people.add(author.getId());
        people.addAll(extraParticipants);
        return people.size();
    }

    /**
     * Ставит или меняет метку «по делу» этого члена ({@code BR-REL-1},
     * {@code BR-RANK-6}).
     *
     * <p>Одна метка на человека: повторное нажатие меняет её вид. Своё
     * предложение оценивать нельзя — иначе автор поднимал бы свою задачу, а
     * правило «поднимают другие» потеряло бы смысл.
     *
     * @param member действующий член сообщества
     * @param mark   вид метки
     * @throws IllegalStateException если ставит не член сообщества или автор,
     *                               либо обсуждение уже закрыто
     */
    public void react(User member, RelevanceMark mark) {
        Objects.requireNonNull(member, "оценивающий обязателен");
        Objects.requireNonNull(mark, "вид метки обязателен");
        requireDiscussionOpen("оценивать предложение нельзя");
        if (!member.isActiveMember() || !Objects.equals(member.getCommunity(), community)) {
            throw new IllegalStateException("оценивать может только член сообщества");
        }
        if (Objects.equals(member, author)) {
            throw new IllegalStateException("своё предложение оценивать нельзя");
        }
        ProposalReaction existing = reactionOf(member);
        if (existing == null) {
            reactions.add(new ProposalReaction(this, member, mark));
        } else {
            existing.changeTo(mark);
        }
    }

    /**
     * Метка этого человека, если она есть.
     *
     * @param candidate член сообщества
     * @return метка или {@code null}
     */
    public ProposalReaction reactionOf(User candidate) {
        return reactions.stream()
                .filter(reaction -> reaction.isMadeBy(candidate))
                .findFirst()
                .orElse(null);
    }

    /**
     * Сколько раз предложение отметили «вверх» ({@code BR-REL-2}).
     *
     * @return число меток «вверх»
     */
    public long upCount() {
        return count(RelevanceMark.UP);
    }

    /**
     * Сколько раз предложение отметили «вниз» ({@code BR-REL-2}).
     *
     * @return число меток «вниз»
     */
    public long downCount() {
        return count(RelevanceMark.DOWN);
    }

    /**
     * Значимость предложения и место в очереди на внимание ({@code BR-REL-2},
     * {@code BR-REL-3}).
     *
     * <p>Голоса «делаем / не делаем» и число участников в неё не входят: иначе
     * предложение поднималось бы за счёт активности, что правило прямо
     * отменяет.
     *
     * @param now    текущий момент
     * @param window окно ожидания оценки
     * @return значимость предложения
     */
    public Relevance relevance(Instant now, Duration window) {
        return Relevance.of(upCount(), downCount(), createdAt, now, window);
    }

    private long count(RelevanceMark mark) {
        return reactions.stream().filter(reaction -> reaction.getKind() == mark).count();
    }

    private void decide(ProposalStage decision, Instant now) {
        requireVotingOpen();
        Objects.requireNonNull(now, "момент решения обязателен");
        this.stage = decision;
        this.decidedAt = now;
    }

    /**
     * Когда открылось текущее голосование ({@code BR-VOTE-9}).
     *
     * @return момент открытия; у старых строк совпадает с датой внесения
     */
    public Instant getVotingOpenedAt() {
        return votingOpenedAt == null ? createdAt : votingOpenedAt;
    }

    /**
     * Метки «по делу» только для чтения: менять их можно лишь через
     * {@link #react(User, RelevanceMark)}.
     *
     * @return неизменяемое представление меток
     */
    public Set<ProposalReaction> getReactions() {
        return Collections.unmodifiableSet(reactions);
    }

    /**
     * Голоса только для чтения: менять их можно лишь через
     * {@link #castVote(User, boolean)}, чтобы не обойти проверки домена.
     *
     * @return неизменяемое представление голосов
     */
    public Set<DecisionVote> getVotes() {
        return Collections.unmodifiableSet(votes);
    }

    /**
     * Привязывает к описанию загруженные картинки ({@code BR-FORMAT-3}).
     *
     * <p>Приходят только те файлы, которые автор загрузил сам, и только те, на
     * которые ссылается текст: проверку соответствия якорей выполняет
     * {@link DescriptionAnchors} до вызова. Картинка, загруженная другим
     * человеком, сюда не попадает — её отсекает сервис по владельцу файла.
     *
     * @param uploaded картинки автора, упомянутые в описании
     * @throws IllegalStateException если картинка уже принадлежит другому
     *                               предложению
     */
    public void attachImages(java.util.Collection<ProposalImage> uploaded) {
        Objects.requireNonNull(uploaded, "картинки обязательны");
        for (ProposalImage image : uploaded) {
            image.attachTo(this);
            images.add(image);
        }
    }

    /**
     * Добавляет опрос в описание ({@code BR-POLL-2}).
     *
     * <p>Проверки вопроса и вариантов делает {@link ProposalPoll#create}: одно
     * место на все входы, иначе сообщение об отказе разъехалось бы между
     * доменом и запросом.
     *
     * @param key      ключ из якоря
     * @param question вопрос
     * @param options  варианты по порядку
     * @param now      момент создания
     * @return добавленный опрос
     * @throws IllegalArgumentException если ключ повторяется или опрос
     *                                  противоречит {@code BR-POLL-2}
     */
    public ProposalPoll addPoll(String key, String question, java.util.List<String> options,
                                Instant now) {
        if (pollOf(key) != null) {
            throw new IllegalArgumentException("опрос с ключом " + key + " уже есть");
        }
        ProposalPoll poll = ProposalPoll.create(this, key, question, options, now);
        polls.add(poll);
        return poll;
    }

    /**
     * Опрос по ключу из якоря.
     *
     * @param key ключ
     * @return опрос или {@code null}, если его нет
     */
    public ProposalPoll pollOf(String key) {
        return polls.stream()
                .filter(poll -> Objects.equals(poll.getPollKey(), key))
                .findFirst()
                .orElse(null);
    }

    /**
     * Отвечает на опрос или меняет выбор ({@code BR-POLL-3}).
     *
     * @param key      ключ опроса
     * @param member   отвечающий
     * @param optionId выбранный вариант
     * @param now      момент ответа
     * @return опрос после ответа
     * @throws IllegalArgumentException если опроса с таким ключом нет
     * @throws IllegalStateException    если обсуждение закрыто ({@code BR-POLL-5})
     */
    public ProposalPoll answerPoll(String key, User member, UUID optionId, Instant now) {
        ProposalPoll poll = pollOf(key);
        if (poll == null) {
            throw new IllegalArgumentException("в этом предложении нет такого опроса");
        }
        poll.answer(member, optionId, now);
        return poll;
    }

    /**
     * Изображения описания — только для чтения.
     *
     * @return неизменяемое представление картинок
     */
    public Set<ProposalImage> getImages() {
        return Collections.unmodifiableSet(images);
    }

    /**
     * Опросы описания — только для чтения.
     *
     * @return неизменяемое представление опросов
     */
    public Set<ProposalPoll> getPolls() {
        return Collections.unmodifiableSet(polls);
    }

    @Override
    public String toString() {
        return "Proposal{id=" + id + ", stage=" + stage + ", budget=" + budget + "}";
    }
}
