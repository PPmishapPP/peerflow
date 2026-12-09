package ru.peerflow.proposal.web.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/**
 * Опрос, который автор присылает вместе с описанием ({@code BR-POLL-2}).
 *
 * <p>{@code key} — тот самый ключ из якоря {@code [[poll:<key>]]}: автор уже
 * вставил его в текст, поэтому клиент присылает его готовым
 * ({@code design.md}, решение 3). Согласованность «якорь ↔ опрос» проверяет
 * {@link ru.peerflow.proposal.domain.DescriptionAnchors}, а не эта запись.
 *
 * <p>Проверки размера стоят здесь, чтобы человек увидел причину отказа до того,
 * как предложение уйдёт целиком; сами правила (от двух до десяти вариантов)
 * живут в домене и здесь не дублируются.
 *
 * @param key      ключ из якоря
 * @param question вопрос
 * @param options  варианты ответа по порядку
 */
public record CreatePollRequest(

        @NotBlank(message = "у опроса должен быть ключ")
        @Size(max = 64, message = "ключ опроса длиннее 64 символов")
        String key,

        @NotBlank(message = "у опроса должен быть вопрос")
        @Size(max = 300, message = "вопрос опроса длиннее 300 символов")
        String question,

        @NotEmpty(message = "у опроса должны быть варианты ответа")
        @Size(max = 10, message = "у опроса должно быть не больше 10 вариантов")
        List<@NotBlank(message = "вариант ответа не может быть пустым")
             @Size(max = 200, message = "вариант ответа длиннее 200 символов")
             String> options
) {
}
