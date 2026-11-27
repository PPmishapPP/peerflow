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

import org.hibernate.proxy.HibernateProxy;

import ru.peerflow.community.domain.User;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.relevance.domain.Relevance;
import ru.peerflow.relevance.domain.RelevanceMark;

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
 */
@Entity
@Table(name = "message")
public class Message {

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

    @OneToMany(mappedBy = "message", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<Reaction> reactions = new LinkedHashSet<>();

    protected Message() {
    }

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
     * @param proposal предложение, под которым идёт дискуссия
     * @param author   действующий член сообщества
     * @param parent   сообщение, на которое отвечают; {@code null} — корень
     * @param body     текст аргумента
     * @param now      момент написания
     * @return новое сообщение
     * @throws IllegalArgumentException если текст пуст или ответ не к тому предложению
     * @throws IllegalStateException    если автор не действующий член сообщества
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
        Message message = new Message(proposal, author, parent, body.trim());
        message.createdAt = now;
        return message;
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

    public UUID getId() {
        return id;
    }

    public Proposal getProposal() {
        return proposal;
    }

    public User getAuthor() {
        return author;
    }

    public Message getParent() {
        return parent;
    }

    public String getBody() {
        return body;
    }

    public Instant getCreatedAt() {
        return createdAt;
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
        Message other = (Message) o;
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
        return "Message{id=" + id + ", createdAt=" + createdAt + "}";
    }
}
