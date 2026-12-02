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

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;
import ru.peerflow.subtask.domain.Subtask;
import ru.peerflow.task.domain.Task;

/**
 * Отчёт под задачей или подзадачей ({@code BR-LIFE-7}, {@code BR-SUB-4},
 * {@code BR-REPORT-1}, {@code BR-OVER-7}).
 *
 * <p>Отчёт — отдельная запись, а не сообщение обсуждения: у него свой автор,
 * своё время, свои файлы и свои комментарии. Раньше текст отчёта был обычным
 * сообщением под задачей, и сообщество не могло отличить исполнителя от
 * комментатора ({@code BR-LIFE-7}).
 *
 * <p>Владельцев два и ровно один за раз: {@code task} или {@code subtask}. Это
 * правило схемы ({@code CHECK ((task_id IS NULL) <> (subtask_id IS NULL))}), а
 * не проверка в сервисе. Второй владелец появился вместо второй таблицы
 * отчётов: правила текста, файлов, комментариев и меток идентичны, различается
 * только владелец ({@code design.md}, решение 2).
 *
 * <p>Порядок отчётов фиксирован по дате создания ({@code BR-REPORT-1}) и не
 * зависит от меток ({@code BR-REL-4}). Поэтому метки — часть агрегата, но не
 * часть ключа порядка.
 */
@Entity
@Table(name = "report")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Report extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /**
     * Владелец-задача; {@code null}, если отчёт принадлежит подзадаче.
     *
     * <p>Колонка стала nullable в миграции {@code V20}: отчёт всегда имеет
     * ровно одного владельца, но какого — решает пара полей.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_id", updatable = false)
    private Task task;

    /** Владелец-подзадача; {@code null}, если отчёт принадлежит задаче. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subtask_id", updatable = false)
    private Subtask subtask;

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

    /**
     * Кем автор был в момент публикации ({@code BR-SUB-4}).
     *
     * <p>Снимок, а не текущая должность: после обгона лидера его старый отчёт
     * не должен превращаться в отчёт исполнителя. Под задачей всегда
     * {@link ReportAuthorRole#LEADER}.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "author_role", nullable = false, length = 16)
    private ReportAuthorRole authorRole = ReportAuthorRole.LEADER;

    /** Геттеры пишутся руками: наружу отдаётся неизменяемый вид — см. ниже. */
    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "report", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<ReportReaction> reactions = new LinkedHashSet<>();

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "report", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<ReportComment> comments = new LinkedHashSet<>();

    private Report(Task task, Subtask subtask, User author, String body,
                  ReportAuthorRole authorRole, Instant now) {
        this.task = task;
        this.subtask = subtask;
        this.author = author;
        this.body = body;
        this.authorRole = authorRole;
        this.createdAt = now;
    }

    /**
     * Создаёт отчёт под задачей ({@code BR-LIFE-7}).
     *
     * <p>Отчёт без текста создаётся сервисом, когда есть файл: здесь
     * проверяется только то, что автор — действующий член сообщества задачи.
     * Роль у отчёта под задачей всегда «лидер»: писать его вправе только
     * действующий лидер.
     *
     * @param task   задача
     * @param author лидер задачи
     * @param body   текст отчёта; может быть пустым
     * @param now    момент публикации
     * @return новый отчёт
     * @throws IllegalStateException если автор не член сообщества задачи
     */
    public static Report create(Task task, User author, String body, Instant now) {
        return create(task, author, body, ReportAuthorRole.LEADER, now);
    }

    /**
     * Создаёт отчёт под задачей с явной ролью автора ({@code BR-LIFE-7}).
     *
     * @param task       задача
     * @param author     лидер задачи
     * @param body       текст отчёта; может быть пустым
     * @param authorRole роль автора в момент публикации
     * @param now        момент публикации
     * @return новый отчёт
     * @throws IllegalStateException если автор не член сообщества задачи
     */
    public static Report create(Task task, User author, String body,
                                ReportAuthorRole authorRole, Instant now) {
        Objects.requireNonNull(task, "задача обязательна");
        Objects.requireNonNull(author, "автор обязателен");
        Objects.requireNonNull(authorRole, "роль автора обязательна");
        Objects.requireNonNull(now, "момент публикации обязателен");
        if (!author.isActiveMember()
                || !Objects.equals(author.getCommunity(), task.getCommunity())) {
            throw new IllegalStateException(
                    "публиковать отчёт может только член сообщества задачи");
        }
        return new Report(task, null, author, body == null ? "" : body.trim(),
                authorRole, now);
    }

    /**
     * Создаёт отчёт под подзадачей ({@code BR-SUB-4}).
     *
     * <p>Кто вправе — исполнитель подзадачи или лидер задачи — проверяет
     * {@link ru.peerflow.subtask.service.SubtaskAccess}: у отчёта нет мандата, и
     * вопрос «кто ведущий» — не его.
     *
     * @param subtask    подзадача
     * @param author     исполнитель подзадачи или действующий лидер задачи
     * @param body       текст отчёта; может быть пустым
     * @param authorRole роль автора в момент публикации
     * @param now        момент публикации
     * @return новый отчёт
     * @throws IllegalStateException если автор не член сообщества задачи
     */
    public static Report create(Subtask subtask, User author, String body,
                                ReportAuthorRole authorRole, Instant now) {
        Objects.requireNonNull(subtask, "подзадача обязательна");
        Objects.requireNonNull(author, "автор обязателен");
        Objects.requireNonNull(authorRole, "роль автора обязательна");
        Objects.requireNonNull(now, "момент публикации обязателен");
        if (!author.isActiveMember()
                || !Objects.equals(author.getCommunity(), subtask.getTask().getCommunity())) {
            throw new IllegalStateException(
                    "публиковать отчёт может только член сообщества задачи");
        }
        return new Report(null, subtask, author, body == null ? "" : body.trim(),
                authorRole, now);
    }

    /**
     * Корневая задача отчёта — для обоих владельцев ({@code design.md},
     * решение 2).
     *
     * <p>У подзадачи нет ни бюджета, ни мандата, ни легитимности
     * ({@code BR-SUB-6}, {@code BR-SUB-7}), поэтому все эти правила читают
     * корень. Один метод вместо двух веток в каждом месте, где спрашивают
     * сообщество или стадию.
     *
     * @return задача: своя или родительская для подзадачи
     */
    public Task ownerTask() {
        return task != null ? task : subtask.getTask();
    }

    /**
     * Владеет ли отчёт этой задачей.
     *
     * @param candidate задача
     * @return {@code true}, если отчёт принадлежит задаче напрямую
     */
    public boolean isUnderTask(Task candidate) {
        return task != null && Objects.equals(task, candidate);
    }

    /**
     * Владеет ли отчёт этой подзадачей.
     *
     * @param candidate подзадача
     * @return {@code true}, если отчёт принадлежит подзадаче
     */
    public boolean isUnderSubtask(Subtask candidate) {
        return subtask != null && Objects.equals(subtask, candidate);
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
                || !Objects.equals(member.getCommunity(), ownerTask().getCommunity())) {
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
    public String toString() {
        return "Report{id=" + id + ", createdAt=" + createdAt + "}";
    }
}
