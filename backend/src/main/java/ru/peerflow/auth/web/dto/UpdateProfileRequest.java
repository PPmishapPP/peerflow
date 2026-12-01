package ru.peerflow.auth.web.dto;

import jakarta.validation.constraints.Size;

/**
 * Правка своего профиля ({@code BR-JOIN-6}).
 *
 * <p>Тело запроса частичное: {@code null} означает «это поле не менять», чтобы
 * клиент мог отправить только изменённое. Пустая строка у имени — это осознанная
 * попытка стереть имя, поэтому она отклоняется ({@code 400}), а не молча
 * игнорируется. Пустая строка у описания означает «стереть описание».
 *
 * <p>Логина здесь нет: он часть входа ({@code BR-JOIN-1}) и через профиль
 * не меняется.
 *
 * @param displayName новое имя; {@code null} — не менять
 * @param about       новое описание; {@code null} — не менять, пустая строка — стереть
 */
public record UpdateProfileRequest(

        @Size(max = 100, message = "имя не длиннее 100 символов")
        String displayName,

        @Size(max = 1000, message = "«о себе» не длиннее 1000 символов")
        String about
) {
}
