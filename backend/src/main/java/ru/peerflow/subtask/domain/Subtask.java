package ru.peerflow.subtask.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;
import ru.peerflow.task.domain.Task;

/**
 * Подзадача — внутренняя единица работы внутри задачи ({@code BR-SUB-1} –
 * {@code BR-SUB-11}).
 *
 * <p>Отдельная сущность, а не {@link Task} с {@code parent_id}: у задачи есть
 * мандат, бюджет и голосование сообщества, а у подзадачи их нет и быть не
 * может ({@code BR-SUB-6}, {@code BR-SUB-7}). Отдельная сущность делает этот
 * запрет свойством типа, а не оговоркой в каждом правиле задачи.
 *
 * <p>{@code task} есть у каждой строки независимо от глубины: дерево строится
 * по {@code parent}, а заморозка ветки проверяется по корню без обхода дерева
 * ({@code BR-SUB-9}).
 *
 * <p>{@code executor} пустой означает не «никто», а «тот, кто сейчас ведёт
 * задачу» ({@code BR-SUB-3}). Поэтому смена лидера меняет исполняющего сама, и
 * миграция данных при каждом обгоне не нужна.
 */
@Entity
@Table(name = "subtask")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Subtask extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Корневая задача; она же определяет сообщество и заморозку ветки. */
    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false, updatable = false)
    private Task task;

    /**
     * Родительская подзадача; {@code null} — верхний уровень дерева.
     *
     * <p>Родитель обязан быть в той же задаче: иначе ветка уехала бы в чужую
     * задачу и заморозка считалась бы по чужому корню ({@code BR-SUB-9}).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id", updatable = false)
    private Subtask parent;

    @NotBlank
    @Column(name = "title", nullable = false, columnDefinition = "text")
    private String title;

    @NotBlank
    @Column(name = "description", nullable = false, columnDefinition = "text")
    private String description;

    /**
     * Назначенный исполнитель; {@code null} — исполняет действующий лидер
     * задачи ({@code BR-SUB-3}).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "executor_id")
    private User executor;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "stage", nullable = false, length = 16)
    private SubtaskStage stage = SubtaskStage.IN_WORK;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** Когда исполнитель заявил готовность ({@code BR-SUB-5}); иначе {@code null}. */
    @Column(name = "claimed_at")
    private Instant claimedAt;

    /** Когда лидер подтвердил закрытие ({@code BR-SUB-5}); иначе {@code null}. */
    @Column(name = "closed_at")
    private Instant closedAt;

    private Subtask(Task task, Subtask parent, String title, String description,
                    User executor, Instant now) {
        this.task = task;
        this.parent = parent;
        this.title = title;
        this.description = description;
        this.executor = executor;
        this.createdAt = now;
    }

    /**
     * Создаёт подзадачу ({@code BR-SUB-1}, {@code BR-SUB-2}).
     *
     * <p>Проверку «создаёт лидер задачи и задача в работе» делает сервис: у
     * подзадачи нет мандата, и вопрос «кто вправе» — не её.
     *
     * @param task        корневая задача
     * @param parent      родительская подзадача; {@code null} — верхний уровень
     * @param title       заголовок; не пустой
     * @param description описание; не пустое
     * @param executor    назначенный исполнитель; {@code null} — действующий лидер
     * @param now         момент создания
     * @return подзадача в стадии «в работе»
     * @throws IllegalArgumentException если заголовок или описание пусты
     * @throws IllegalArgumentException если родитель из другой задачи
     */
    public static Subtask create(Task task, Subtask parent, String title, String description,
                                 User executor, Instant now) {
        Objects.requireNonNull(task, "задача обязательна");
        Objects.requireNonNull(now, "момент создания обязателен");
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("заголовок подзадачи обязателен");
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("описание подзадачи обязательно");
        }
        if (parent != null && !Objects.equals(parent.getTask(), task)) {
            throw new IllegalArgumentException(
                    "родительская подзадача должна быть в той же задаче");
        }
        return new Subtask(task, parent, title.trim(), description.trim(), executor, now);
    }

    /**
     * Назначает исполнителя ({@code BR-SUB-2}).
     *
     * <p>Проверку «назначает лидер и человек — действующий член» делает сервис.
     *
     * @param executor новый исполнитель; {@code null} — «следует за лидером»
     */
    public void assignExecutor(User executor) {
        this.executor = executor;
    }

    /**
     * Исполнитель заявляет готовность ({@code BR-SUB-5}).
     *
     * <p>Заявить можно только подзадачу в работе: повторное заявление на
     * проверке не создаёт второй заявки и не меняет состояние.
     *
     * @param now момент заявления
     * @throws IllegalStateException если подзадача уже на проверке или закрыта
     */
    public void claim(Instant now) {
        Objects.requireNonNull(now, "момент заявления обязателен");
        if (stage != SubtaskStage.IN_WORK) {
            throw new IllegalStateException(
                    "заявить готовность можно только у подзадачи в работе: " + stage);
        }
        this.stage = SubtaskStage.ON_REVIEW;
        this.claimedAt = now;
    }

    /**
     * Лидер подтверждает закрытие ({@code BR-SUB-5}).
     *
     * <p>Закрыть можно только заявленную подзадачу: иначе «заявил» и «закрыл»
     * были бы одним действием, и подтверждение лидера ничего не значило бы.
     *
     * @param now момент закрытия
     * @throws IllegalStateException если подзадача не на проверке
     */
    public void confirmClose(Instant now) {
        Objects.requireNonNull(now, "момент закрытия обязателен");
        if (stage != SubtaskStage.ON_REVIEW) {
            throw new IllegalStateException(
                    "закрыть можно только подзадачу на проверке: " + stage);
        }
        this.stage = SubtaskStage.CLOSED;
        this.closedAt = now;
    }

    /**
     * Лидер возвращает заявленную подзадачу в работу ({@code BR-SUB-5}).
     *
     * @param now момент возврата
     * @throws IllegalStateException если подзадача не на проверке
     */
    public void returnToWork(Instant now) {
        Objects.requireNonNull(now, "момент возврата обязателен");
        if (stage != SubtaskStage.ON_REVIEW) {
            throw new IllegalStateException(
                    "вернуть в работу можно только подзадачу на проверке: " + stage);
        }
        this.stage = SubtaskStage.IN_WORK;
        this.claimedAt = null;
    }

    /**
     * Явно назначенный исполнитель ({@code BR-SUB-2}).
     *
     * <p>Пустой ответ значит «исполняет действующий лидер задачи»
     * ({@code BR-SUB-3}), а не «исполнителя нет»: кто именно ведёт задачу,
     * знает {@link ru.peerflow.legitimacy.repo.LeaderMandateRepository}, и
     * складывать это знание в сущность значило бы завести второй источник
     * правды о лидерстве.
     *
     * @return назначенный исполнитель; пусто — следует за лидером
     */
    public Optional<User> executor() {
        return Optional.ofNullable(executor);
    }

    @Override
    public String toString() {
        return "Subtask{id=" + id + ", stage=" + stage + ", title=" + title + "}";
    }
}
