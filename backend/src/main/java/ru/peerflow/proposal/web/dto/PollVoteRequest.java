package ru.peerflow.proposal.web.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/**
 * Ответ на совещательный опрос ({@code BR-POLL-3}).
 *
 * <p>Приходит только вариант: опрос и человек известны из адреса и токена.
 * Повторный вызов с другим вариантом меняет выбор, а не создаёт второй ответ.
 *
 * @param optionId выбранный вариант
 */
public record PollVoteRequest(

        @NotNull(message = "выберите вариант ответа")
        UUID optionId
) {
}
