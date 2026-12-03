package ru.peerflow.discussion.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.relevance.domain.Relevance;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Сообщение дискуссии под предложением ({@code BR-DISC-1}).
 *
 * <p>Сообщение — это аргумент, поэтому текст не может быть пустым. Ответ на
 * другое сообщение — тот же тип с заполненным {@link #getParent()}: так ветки
 * не разъезжаются по двум таблицам ({@code BR-DISC-3}).
 *
 * <p>Отчёт лидера отдельной сущностью не является ({@code BR-LIFE-7}): это
 * тоже сообщение под задачей, просто написанное лидером. Поэтому дискуссия под
 * отчётом работает теми же правилами без второй реализации.
 *
 * <p>Метки — часть агрегата сообщения: они не имеют смысла без него и
 * меняются только через {@link #react(User, RelevanceMark)}, чтобы правило
 * «одна метка на человека» нельзя было обойти.
 *
 * <p>Ветка ограничена тремя уровнями ({@code BR-DISC-9}): корень — это первый
 * уровень, ответ на корень — второй, ответ на второй уровень — третий, и только
 * его пишет автор корня. Глубина считается по цепочке родителей, а не хранится
 * в схеме: цепочка и так есть, а копия глубины разошлась бы с ней при переносе
 * данных.
 */
@Entity
@Table(name = "message")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Message extends BaseEntity {

    /**
     * Сколько уровней может иметь ветка ({@code BR-DISC-9}).
     *
     * <p>Число живёт здесь, а не в конфигурации: это правило поведения, и
     * менять его настройкой среды значило бы менять смысл дискуссии.
     */
    public static final int MAX_DEPTH = 3;

    /** Сообщение, на которое можно ответить ({@code BR-DISC-9}). */
    private static final int MAX_PARENT_DEPTH = MAX_DEPTH - 1;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "proposal_id", nullable = false)
    private Proposal proposal;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;

    /**
     * Сообщение, на которое это отвечает; {@code null} — корень ветки
     * ({@code BR-DISC-3}).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private Message parent;

    @NotBlank
    @Column(name = "body", nullable = false, columnDefinition = "text")
    private String body;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** Геттер пишется руками: наружу отдаётся неизменяемый вид — см. ниже. */
    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "message", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<Reaction> reactions = new LinkedHashSet<>();

    private Message(Proposal proposal, User author, Message parent, String body) {
        this.proposal = proposal;
        this.author = author;
        this.parent = parent;
        this.body = body;
    }

    /**
     * Пишет сообщение или ответ на сообщение ({@code BR-DISC-1},
     * {@code BR-DISC-3}).
     *
     * <p>Ответ обязан относиться к тому же предложению, что и родитель: иначе
     * ветка уехала бы в чужую задачу, а «вложенные ветки» потеряли бы смысл.
     *
     * <p>Глубину и право третьего уровня проверяет {@code BR-DISC-9}: ответ на
     * третий уровень невозможен, а третий уровень пишет только автор первого
     * сообщения ветки.
     *
     * @param proposal предложение, под которым идёт дискуссия
     * @param author   действующий член сообщества
     * @param parent   сообщение, на которое отвечают; {@code null} — корень
     * @param body     текст аргумента
     * @param now      момент написания
     * @return новое сообщение
     * @throws IllegalArgumentException если текст пуст, ответ не к тому
     *                                  предложению или ветка глубже третьего уровня
     * @throws IllegalStateException    если автор не действующий член сообщества
     *                                  или не вправе писать третий уровень
     */
    public static Message create(Proposal proposal, User author, Message parent,
                                 String body, Instant now) {
        Objects.requireNonNull(proposal, "предложение обязательно");
        Objects.requireNonNull(author, "автор обязателен");
        Objects.requireNonNull(now, "момент написания обязателен");
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("сообщение не может быть пустым");
        }
        if (!author.isActiveMember()
                || !Objects.equals(author.getCommunity(), proposal.getCommunity())) {
            throw new IllegalStateException("писать в дискуссии может только член сообщества");
        }
        if (parent != null && !Objects.equals(parent.getProposal(), proposal)) {
            throw new IllegalArgumentException(
                    "ответ должен относиться к тому же предложению, что и родитель");
        }
        requireReplyAllowed(parent, author);
        Message message = new Message(proposal, author, parent, body.trim());
        message.createdAt = now;
        return message;
    }

    /**
     * Проверяет право ответа на сообщение ({@code BR-DISC-9}).
     *
     * <p>Два разных запрета — два разных текста: человек должен понимать, что
     * ветка закончилась, а не что у него лично нет прав вообще.
     *
     * @param parent сообщение, на которое отвечают; {@code null} — корень
     * @param author отвечающий
     * @throws IllegalArgumentException если ответ углубил бы ветку сверх третьего уровня
     * @throws IllegalStateException    если третий уровень пишет не автор корня
     */
    private static void requireReplyAllowed(Message parent, User author) {
        if (parent == null) {
            return;
        }
        if (parent.depth() > MAX_PARENT_DEPTH) {
            throw new IllegalArgumentException(
                    "ветка обсуждения не глубже " + MAX_DEPTH + " уровней");
        }
        if (parent.depth() == MAX_PARENT_DEPTH
                && !Objects.equals(parent.root().getAuthor(), author)) {
            throw new IllegalStateException(
                    "третий уровень ветки пишет только автор первого сообщения");
        }
    }

    /**
     * Глубина сообщения в ветке: корень — 1, ответ — 2, ответ на ответ — 3
     * ({@code BR-DISC-9}).
     *
     * <p>Считается обходом родителей, а не колонкой в схеме: цепочка и так
     * есть, и копия разошлась бы с ней при переносе данных.
     *
     * @return номер уровня, начиная с 1
     */
    public int depth() {
        int depth = 1;
        // Через геттер, а не через поле: родитель — ленивый прокси, и прямое
        // чтение поля на нём дало бы {@code null} вместо загрузки.
        for (Message ancestor = getParent(); ancestor != null; ancestor = ancestor.getParent()) {
            depth++;
        }
        return depth;
    }

    /**
     * Первое сообщение ветки — корень, к которому относится это сообщение
     * ({@code BR-DISC-9}).
     *
     * <p>Именно автор корня, а не автор предыдущего сообщения, получает право
     * третьего уровня: иначе право зависело бы от того, какую ветку человек
     * раскрыл.
     *
     * @return корень ветки; для самого корня — он сам
     */
    public Message root() {
        Message current = this;
        while (current.getParent() != null) {
            current = current.getParent();
        }
        return current;
    }

    /**
     * Может ли этот член ответить на сообщение ({@code BR-DISC-9}).
     *
     * <p>Один вход для сервера и для признака {@code canReply}: два разных
     * ответа на один вопрос разошлись бы между экранами.
     *
     * @param candidate член сообщества
     * @return {@code true}, если ответ не нарушит правило глубины
     */
    public boolean canBeRepliedBy(User candidate) {
        Objects.requireNonNull(candidate, "отвечающий обязателен");
        if (depth() > MAX_PARENT_DEPTH) {
            return false;
        }
        return depth() < MAX_PARENT_DEPTH || Objects.equals(root().getAuthor(), candidate);
    }

    /**
     * Ставит или меняет метку «по делу» этого члена ({@code BR-REL-1},
     * {@code BR-VOTE-6}).
     *
     * <p>Одна метка на человека: повторное нажатие меняет её вид, а не
     * добавляет вторую. Поэтому «одновременно вверх и вниз» невозможно, и
     * значимость нельзя накрутить сменой метки.
     *
     * <p>Своё сообщение оценивать нельзя: иначе автор поднимал бы свой
     * аргумент, то есть ровно то, что правило «поднимают другие» отменяет.
     *
     * @param member член сообщества
     * @param mark   вид метки
     * @throws IllegalStateException если ставит не член сообщества или автор
     */
    public void react(User member, RelevanceMark mark) {
        Objects.requireNonNull(member, "оценивающий обязателен");
        Objects.requireNonNull(mark, "вид метки обязателен");
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(), proposal.getCommunity())) {
            throw new IllegalStateException("оценивать может только член сообщества");
        }
        if (Objects.equals(member, author)) {
            throw new IllegalStateException("своё сообщение оценивать нельзя");
        }
        Reaction existing = reactionOf(member);
        if (existing == null) {
            reactions.add(new Reaction(this, member, mark));
        } else {
            existing.changeTo(mark);
        }
    }

    /**
     * Метка этого члена, если она есть.
     *
     * @param candidate член сообщества
     * @return метка или {@code null}
     */
    public Reaction reactionOf(User candidate) {
        return reactions.stream()
                .filter(reaction -> reaction.isMadeBy(candidate))
                .findFirst()
                .orElse(null);
    }

    /**
     * Сколько раз сообщение отметили «вверх» ({@code BR-REL-2}).
     *
     * @return число меток «вверх»
     */
    public long upCount() {
        return count(RelevanceMark.UP);
    }

    /**
     * Сколько раз сообщение отметили «вниз» ({@code BR-REL-2}).
     *
     * @return число меток «вниз»
     */
    public long downCount() {
        return count(RelevanceMark.DOWN);
    }

    /**
     * Значимость сообщения и место в очереди на внимание ({@code BR-REL-2},
     * {@code BR-REL-3}).
     *
     * <p>Считается при чтении, а не хранится: иначе пришлось бы держать в
     * схеме копию формулы, и она разошлась бы с доменом.
     *
     * @param now    текущий момент
     * @param window окно ожидания оценки
     * @return значимость сообщения
     */
    public Relevance relevance(Instant now, Duration window) {
        return Relevance.of(upCount(), downCount(), createdAt, now, window);
    }

    private long count(RelevanceMark mark) {
        return reactions.stream().filter(reaction -> reaction.getKind() == mark).count();
    }

    /**
     * Метки только для чтения: менять их можно лишь через
     * {@link #react(User, RelevanceMark)}.
     *
     * @return неизменяемое представление меток
     */
    public Set<Reaction> getReactions() {
        return Collections.unmodifiableSet(reactions);
    }

    @Override
    public String toString() {
        return "Message{id=" + id + ", createdAt=" + createdAt + "}";
    }
}
