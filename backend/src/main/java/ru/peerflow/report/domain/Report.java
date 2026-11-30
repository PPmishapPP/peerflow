package ru.peerflow.report.domain;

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
import jakarta.validation.constraints.NotNull;

import org.hibernate.proxy.HibernateProxy;

import ru.peerflow.community.domain.User;
import ru.peerflow.task.domain.Task;

/**
 * Отчёт лидера под задачей ({@code BR-LIFE-7}, {@code BR-REPORT-1},
 * {@code BR-OVER-7}).
 *
 * <p>Отчёт — отдельная запись, а не сообщение обсуждения: у него свой автор,
 * своё время, свои файлы и свои комментарии. Раньше текст отчёта был обычным
 * сообщением под задачей, и сообщество не могло отличить исполнителя от
 * комментатора ({@code BR-LIFE-7}).
 *
 * <p>Отчёт существует только у задачи в работе: закрытая задача только
 * читается ({@code BR-TASK-5}), поэтому публикация проверяет стадию и мандат.
 *
 * <p>Порядок отчётов фиксирован по дате создания ({@code BR-REPORT-1}) и не
 * зависит от меток ({@code BR-REL-4}). Поэтому метки — часть агрегата, но не
 * часть ключа порядка.
 */
@Entity
@Table(name = "report")
public class Report {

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
    @JoinColumn(name = "author_id", nullable = false, updatable = false)
    private User author;

    /**
     * Текст отчёта; может быть пустым, если приложен хотя бы один файл
     * ({@code BR-LIFE-7}).
     *
     * <p>Проверка «текст или файл» — в сервисе: количество вложений агрегат не
     * знает, а {@code CHECK} по соседней таблице не выражается.
     */
    @Column(name = "body", nullable = false, columnDefinition = "text")
    private String body = "";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @OneToMany(mappedBy = "report", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<ReportReaction> reactions = new LinkedHashSet<>();

    @OneToMany(mappedBy = "report", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<ReportComment> comments = new LinkedHashSet<>();

    protected Report() {
    }

    private Report(Task task, User author, String body, Instant now) {
        this.task = task;
        this.author = author;
        this.body = body;
        this.createdAt = now;
    }

    /**
     * Создаёт отчёт с текстом ({@code BR-LIFE-7}).
     *
     * <p>Отчёт без текста создаётся сервисом, когда есть файл: здесь
     * проверяется только то, что автор — действующий член сообщества задачи.
     *
     * @param task   задача
     * @param author лидер задачи
     * @param body   текст отчёта; может быть пустым
     * @param now    момент публикации
     * @return новый отчёт
     * @throws IllegalStateException если автор не член сообщества задачи
     */
    public static Report create(Task task, User author, String body, Instant now) {
        Objects.requireNonNull(task, "задача обязательна");
        Objects.requireNonNull(author, "автор обязателен");
        Objects.requireNonNull(now, "момент публикации обязателен");
        if (!author.isActiveMember()
                || !Objects.equals(author.getCommunity(), task.getCommunity())) {
            throw new IllegalStateException(
                    "публиковать отчёт может только член сообщества задачи");
        }
        return new Report(task, author, body == null ? "" : body.trim(), now);
    }

    /**
     * Ставит или меняет метку «по делу» этого члена ({@code BR-REL-1}).
     *
     * <p>Метка отчёта — только счётчик мнений: порядок отчётов она не меняет
     * ({@code BR-REL-4}), и это осознанно.
     *
     * @param member действующий член сообщества
     * @param mark   вид метки
     * @throws IllegalStateException если ставит не член сообщества или автор
     */
    public void react(User member, ru.peerflow.relevance.domain.RelevanceMark mark) {
        Objects.requireNonNull(member, "оценивающий обязателен");
        Objects.requireNonNull(mark, "вид метки обязателен");
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(), task.getCommunity())) {
            throw new IllegalStateException("оценивать может только член сообщества");
        }
        if (Objects.equals(member, author)) {
            throw new IllegalStateException("свой отчёт оценивать нельзя");
        }
        ReportReaction existing = reactionOf(member);
        if (existing == null) {
            reactions.add(new ReportReaction(this, member, mark));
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
    public ReportReaction reactionOf(User candidate) {
        return reactions.stream()
                .filter(reaction -> reaction.isMadeBy(candidate))
                .findFirst()
                .orElse(null);
    }

    /**
     * Сколько раз отчёт отметили «вверх» ({@code BR-REL-2}).
     *
     * @return число меток «вверх»
     */
    public long upCount() {
        return count(ru.peerflow.relevance.domain.RelevanceMark.UP);
    }

    /**
     * Сколько раз отчёт отметили «вниз» ({@code BR-REL-2}).
     *
     * @return число меток «вниз»
     */
    public long downCount() {
        return count(ru.peerflow.relevance.domain.RelevanceMark.DOWN);
    }

    private long count(ru.peerflow.relevance.domain.RelevanceMark mark) {
        return reactions.stream().filter(reaction -> reaction.getKind() == mark).count();
    }

    public UUID getId() {
        return id;
    }

    public Task getTask() {
        return task;
    }

    public User getAuthor() {
        return author;
    }

    public String getBody() {
        return body;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Метки только для чтения: менять их можно лишь через
     * {@link #react(User, ru.peerflow.relevance.domain.RelevanceMark)}.
     *
     * @return неизменяемое представление меток
     */
    public Set<ReportReaction> getReactions() {
        return Collections.unmodifiableSet(reactions);
    }

    /**
     * Комментарии только для чтения.
     *
     * @return неизменяемое представление комментариев
     */
    public Set<ReportComment> getComments() {
        return Collections.unmodifiableSet(comments);
    }

    /**
     * Присоединяет комментарий к отчёту ({@code BR-REPORT-2}).
     *
     * <p>Нужно для согласованности в одной транзакции: ответ на комментарий
     * возвращает отчёт целиком, и новый комментарий должен быть виден в нём
     * сразу, а не только после перезагрузки из базы.
     *
     * @param comment новый комментарий этого отчёта
     */
    void addComment(ReportComment comment) {
        Objects.requireNonNull(comment, "комментарий обязателен");
        comments.add(comment);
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
        Report other = (Report) o;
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
        return "Report{id=" + id + ", createdAt=" + createdAt + "}";
    }
}
