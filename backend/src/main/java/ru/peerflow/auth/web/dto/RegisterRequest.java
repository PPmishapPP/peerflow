package ru.peerflow.auth.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Данные для регистрации ({@code BR-JOIN-1}, {@code BR-JOIN-4}).
 *
 * <p>Аватар сюда не входит: он приходит отдельным файлом (multipart) — так
 * в JSON остаются только текстовые поля.
 *
 * <p>{@code rememberMe} — тот же выбор, что и при входе ({@code BR-WEB-4}):
 * при {@code true} токен выпускается без срока жизни. Поле необязательное,
 * отсутствие означает «не запоминать».
 *
 * @param login       логин для входа; латиница, цифры, точка, дефис и подчёркивание
 * @param password    пароль в открытом виде; в БД попадёт только хэш
 * @param displayName имя, которое видят другие члены сообщества
 * @param about       рассказ о себе ({@code BR-JOIN-4})
 * @param rememberMe  выдавать ли токен без срока жизни
 */
public record RegisterRequest(

        @NotBlank(message = "логин обязателен")
        @Size(min = 3, max = 64, message = "логин должен быть от 3 до 64 символов")
        @Pattern(regexp = "[A-Za-z0-9._-]+",
                message = "логин может содержать только латиницу, цифры, точку, дефис и подчёркивание")
        String login,

        @NotBlank(message = "пароль обязателен")
        @Size(min = 8, max = 72, message = "пароль должен быть от 8 до 72 символов")
        String password,

        @NotBlank(message = "имя обязательно")
        @Size(max = 100, message = "имя не длиннее 100 символов")
        String displayName,

        @Size(max = 1000, message = "«о себе» не длиннее 1000 символов")
        String about,

        Boolean rememberMe
) {

    /** Регистрация без выбора: токен получает конечный срок жизни. */
    public RegisterRequest(String login, String password, String displayName, String about) {
        this(login, password, displayName, about, false);
    }

    /** Выбор человека как значение: {@code null} читается как «не запоминать». */
    public boolean remembers() {
        return Boolean.TRUE.equals(rememberMe);
    }
}
