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
import jakarta.validation.constraints.NotBlank;

import org.hibernate.proxy.HibernateProxy;

import ru.peerflow.community.domain.User;
import ru.peerflow.relevance.domain.RelevanceMark;

/**
 * Комментарий под отчётом ({@code BR-REPORT-2}, {@code BR-DISC-8}).
 *
 * <p>Почему не {@link ru.peerflow.discussion.domain.Message}: тот значит
 * «аргумент в обсуждении предложения» и несёт ответы любой глубины. У
 * комментария к отчёту другие правила — ответ даёт только лидер и ровно одним
 * уровнем ({@code BR-DISC-8}), а порядок задаётся метками
 * ({@code BR-DISC-6}, {@code BR-DISC-7}).
 *
 * <p>Один уровень вложенности: {@code parent} допускается только на
 * комментарий верхнего уровня, и у родителя не может быть своего родителя.
 */
@Entity
@Table(name = "report_comment")
public class ReportComment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id", nullable = false, updatable = false)
    private Report report;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false, updatable = false)
    private User author;

    /**
     * Комментарий, на который отвечает лидер; {@code null} — верхний уровень
     * ({@code BR-DISC-8}).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private ReportComment parent;

    @NotBlank
    @Column(name = "body", nullable = false, columnDefinition = "text")
    private String body;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @OneToMany(mappedBy = "comment", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<ReportCommentReaction> reactions = new LinkedHashSet<>();

    protected ReportComment() {
    }

    private ReportComment(Report report, User author, ReportComment parent,
                          String body, Instant now) {
        this.report = report;
        this.author = author;
        this.parent = parent;
        this.body = body;
        this.createdAt = now;
        report.addComment(this);
    }

    /**
     * Пишет комментарий или ответ на комментарий ({@code BR-REPORT-2},
     * {@code BR-DISC-8}).
     *
     * <p>Ответ разрешён только лидеру задачи и только на комментарий верхнего
     * уровня: глубже ветка не растёт, иначе «один уровень» перестал бы быть
     * правилом. Обычный комментарий — любой действующий член сообщества.
     *
     * @param report  отчёт
     * @param author  автор комментария
     * @param parent  комментарий, на который отвечают; {@code null} — верхний уровень
     * @param body    текст; не пустой
     * @param isLeader является ли автор действующим лидером задачи
     * @param now     момент написания
     * @return новый комментарий
     * @throws IllegalArgumentException если текст пуст или ответ глубже одного уровня
     * @throws IllegalStateException    если автор не член сообщества или
     *                                  отвечает не лидер
     */
    public static ReportComment create(Report report, User author, ReportComment parent,
                                       String body, boolean isLeader, Instant now) {
        Objects.requireNonNull(report, "отчёт обязателен");
        Objects.requireNonNull(author, "автор обязателен");
        Objects.requireNonNull(now, "момент написания обязателен");
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("комментарий не может быть пустым");
        }
        if (!author.isActiveMember()
                || !Objects.equals(author.getCommunity(), report.getTask().getCommunity())) {
            throw new IllegalStateException(
                    "комментировать может только член сообщества задачи");
        }
        if (parent != null) {
            if (!isLeader) {
                throw new IllegalStateException(
                        "отвечать на комментарий может только лидер задачи");
            }
            if (parent.getParent() != null) {
                throw new IllegalArgumentException(
                        "ответ допускается только на комментарий верхнего уровня");
            }
            if (!Objects.equals(parent.getReport(), report)) {
                throw new IllegalArgumentException(
                        "ответ должен относиться к тому же отчёту");
            }
        }
        return new ReportComment(report, author, parent, body.trim(), now);
    }
    /**
     * Ставит или меняет метку «по делу» ({@code BR-REL-1}).
     *
     * @param member член сообщества
     * @param mark   вид метки
     * @throws IllegalStateException если ставит не член сообщества или автор
     */
    public void react(User member, RelevanceMark mark) {
        Objects.requireNonNull(member, "оценивающий обязателен");
        Objects.requireNonNull(mark, "вид метки обязателен");
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(),
                        report.getTask().getCommunity())) {
            throw new IllegalStateException("оценивать может только член сообщества");
        }
        if (Objects.equals(member, author)) {
            throw new IllegalStateException("свой комментарий оценивать нельзя");
        }
        ReportCommentReaction existing = reactionOf(member);
        if (existing == null) {
            reactions.add(new ReportCommentReaction(this, member, mark));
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
    public ReportCommentReaction reactionOf(User candidate) {
        return reactions.stream()
                .filter(reaction -> reaction.isMadeBy(candidate))
                .findFirst()
                .orElse(null);
    }

    /**
     * Сколько раз комментарий отметили «вверх».
     *
     * @return число меток «вверх»
     */
    public long upCount() {
        return count(RelevanceMark.UP);
    }

    /**
     * Сколько раз комментарий отметили «вниз».
     *
     * @return число меток «вниз»
     */
    public long downCount() {
        return count(RelevanceMark.DOWN);
    }

    private long count(RelevanceMark mark) {
        return reactions.stream().filter(reaction -> reaction.getKind() == mark).count();
    }

    /**
     * Значимость комментария и место в очереди на внимание
     * ({@code BR-REL-2}, {@code BR-REL-3}).
     *
     * @param now    текущий момент
     * @param window окно ожидания оценки
     * @return значимость
     */
    public ru.peerflow.relevance.domain.Relevance relevance(
            Instant now, java.time.Duration window) {
        return ru.peerflow.relevance.domain.Relevance.of(
                upCount(), downCount(), createdAt, now, window);
    }

    public UUID getId() {
        return id;
    }

    public Report getReport() {
        return report;
    }

    public User getAuthor() {
        return author;
    }

    public ReportComment getParent() {
        return parent;
    }

    public String getBody() {
        return body;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Метки только для чтения.
     *
     * @return неизменяемое представление меток
     */
    public Set<ReportCommentReaction> getReactions() {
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
        ReportComment other = (ReportComment) o;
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
        return "ReportComment{id=" + id + ", createdAt=" + createdAt + "}";
    }
}
