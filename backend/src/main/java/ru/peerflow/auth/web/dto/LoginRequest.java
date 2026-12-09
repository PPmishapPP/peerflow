package ru.peerflow.auth.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Данные для входа ({@code BR-JOIN-1}).
 *
 * <p>{@code rememberMe} — выбор «запомнить меня» ({@code BR-WEB-4}): при
 * {@code true} токен выпускается без срока жизни. Поле необязательное:
 * отсутствие означает «не запоминать», поэтому старый клиент без выбора
 * сохраняет прежнее поведение.
 *
 * @param login      логин
 * @param password   пароль в открытом виде, сверяется с хэшем в базе
 * @param rememberMe выдавать ли токен без срока жизни; {@code null} — нет
 */
public record LoginRequest(

        @NotBlank(message = "логин обязателен")
        @Size(max = 64, message = "логин не длиннее 64 символов")
        String login,

        @NotBlank(message = "пароль обязателен")
        @Size(max = 72, message = "пароль не длиннее 72 символов")
        String password,

        Boolean rememberMe
) {

    /** Вход без выбора: токен получает конечный срок жизни. */
    public LoginRequest(String login, String password) {
        this(login, password, false);
    }

    /** Выбор человека как значение: {@code null} читается как «не запоминать». */
    public boolean remembers() {
        return Boolean.TRUE.equals(rememberMe);
    }
}
