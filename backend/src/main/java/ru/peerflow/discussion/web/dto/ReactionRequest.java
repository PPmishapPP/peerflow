package ru.peerflow.discussion.web.dto;

import jakarta.validation.constraints.NotNull;

import ru.peerflow.relevance.domain.RelevanceMark;

/**
 * Метка «по делу» на сообщение ({@code BR-REL-1}).
 *
 * <p>{@code @NotNull}: отсутствие метки — ошибка клиента, а не молчаливый
 * выбор «вверх». Иначе опечатка в теле запроса поднимала бы сообщение вместо
 * того, чтобы быть замеченной.
 *
 * @param kind {@code UP} — стоит прочитать первым, {@code DOWN} — не по делу
 */
public record ReactionRequest(

        @NotNull(message = "метка обязательна")
        RelevanceMark kind
) {
}
