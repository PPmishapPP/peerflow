package ru.peerflow.community.domain;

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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import ru.peerflow.shared.domain.BaseEntity;

/**
 * Аккаунт человека в системе.
 *
 * <p>Вход — по логину и паролю ({@code BR-JOIN-1}), поэтому логин уникален,
 * а пароль хранится только в виде хэша. Первый зарегистрировавшийся сразу
 * становится членом сообщества ({@code BR-JOIN-3}), следующих принимает
 * сообщество ({@code BR-JOIN-4}, {@code BR-JOIN-5}) — до этого аккаунт
 * существует без сообщества ({@link #getCommunity()} пуст).
 *
 * <p>Удаление — только пометкой статуса: строка остаётся в базе, чтобы не
 * рвать связи с историей сообщества ({@code BR-PRIV-2}).
 */
@Entity
@Table(name = "app_user")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotBlank
    @Size(max = 64)
    @Column(name = "login", nullable = false, length = 64)
    private String login;

    @NotBlank
    @Size(max = 100)
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @NotBlank
    @Size(max = 100)
    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Column(name = "about", columnDefinition = "text")
    private String about;

    @Size(max = 255)
    @Column(name = "avatar_path", length = 255)
    private String avatarPath;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private UserStatus status = UserStatus.ACTIVE;

    /** Момент вступления в сообщество; {@code null} — ещё не принят. */
    @Column(name = "joined_at")
    private Instant joinedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    private Community community;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    private User(String login, String passwordHash, String displayName) {
        this.login = login;
        this.passwordHash = passwordHash;
        this.displayName = displayName;
    }

    /**
     * Создаёт аккаунт. Он ещё не сохранён и не состоит в сообществе.
     *
     * @param login        уникальный логин для входа
     * @param passwordHash хэш пароля (не пароль в открытом виде)
     * @param displayName  отображаемое имя
     * @return новый аккаунт
     */
    public static User register(String login, String passwordHash, String displayName) {
        return new User(login, passwordHash, displayName);
    }

    /**
     * Делает аккаунт членом сообщества ({@code BR-JOIN-3}, {@code BR-JOIN-4}).
     *
     * <p>Человек не может состоять в нескольких сообществах ({@code BR-JOIN-2}),
     * поэтому повторное вступление отклоняется.
     *
     * @param community сообщество, в которое принимают
     * @throws IllegalStateException если аккаунт уже состоит в сообществе
     */
    public void join(Community community) {
        if (this.community != null) {
            throw new IllegalStateException(
                    "аккаунт уже состоит в сообществе: " + this.community.getId());
        }
        this.community = Objects.requireNonNull(community, "сообщество обязательно");
        this.joinedAt = Instant.now();
    }

    /**
     * Проверяет, что аккаунт — действующий член сообщества: его приняли и он
     * не удалён. Именно это условие даёт право голоса ({@code BR-VOTE-1}) и
     * доступ к контенту сообщества ({@code BR-PRIV-1}).
     *
     * @return {@code true}, если аккаунт принят в сообщество и активен
     */
    public boolean isActiveMember() {
        return status == UserStatus.ACTIVE && community != null;
    }

    /**
     * Меняет имя и описание в профиле ({@code BR-JOIN-6}).
     *
     * <p>Логин здесь не меняется намеренно: это идентификатор для входа, а не
     * визитка. Пустое имя запрещено — аккаунт без имени не отличить в списках
     * и голосованиях. Описание можно стереть, передав {@code null}.
     *
     * @param displayName новое отображаемое имя; не пустое
     * @param about       новый рассказ о себе; {@code null} — стереть
     * @throws IllegalArgumentException если имя пустое или слишком длинное
     */
    public void updateProfile(String displayName, String about) {
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("имя не может быть пустым");
        }
        String trimmedName = displayName.trim();
        if (trimmedName.length() > 100) {
            throw new IllegalArgumentException("имя не длиннее 100 символов");
        }
        if (about != null && about.length() > 1000) {
            throw new IllegalArgumentException("описание не длиннее 1000 символов");
        }
        this.displayName = trimmedName;
        this.about = about;
    }

    /**
     * Меняет или убирает своё фото ({@code BR-JOIN-7}).
     *
     * <p>Хранится путь внутри хранилища, а не сам файл: база остаётся маленькой,
     * а замена файла не требует правки схемы. Значение {@code null} означает
     * «фото нет» — клиент покажет инициалы ({@code BR-WEB-12}).
     *
     * @param avatarPath путь к файлу или {@code null}, чтобы убрать фото
     * @throws IllegalArgumentException если путь длиннее колонки
     */
    public void updateAvatarPath(String avatarPath) {
        if (avatarPath != null && avatarPath.length() > 255) {
            throw new IllegalArgumentException("путь к фото не длиннее 255 символов");
        }
        this.avatarPath = avatarPath;
    }

    /**
     * Есть ли у аккаунта фото ({@code BR-WEB-12}).
     *
     * <p>Признак нужен там, где человека показывают в списке: без него клиент
     * запрашивал бы файл у каждого автора и узнавал бы «фото нет» только по
     * ошибке. Пустая строка сюда попасть не может, но проверяем и её: путь
     * приходит из старых данных, а не только из {@link #updateAvatarPath}.
     *
     * @return {@code true}, если фото сохранено
     */
    public boolean hasAvatar() {
        return avatarPath != null && !avatarPath.isBlank();
    }

    /**
     * Помечает аккаунт удалённым. Физического удаления нет ({@code BR-PRIV-2}).
     */
    public void markDeleted() {
        this.status = UserStatus.DELETED;
    }

    @Override
    public String toString() {
        return "User{id=" + id + ", login='" + login + "', status=" + status + "}";
    }
}
