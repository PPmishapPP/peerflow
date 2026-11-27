package ru.peerflow.proposal.web.dto;

import jakarta.validation.constraints.NotNull;

import ru.peerflow.relevance.domain.RelevanceMark;

/**
 * Метка «по делу» на предложение ({@code BR-REL-1}, {@code BR-RANK-6}).
 *
 * <p>{@code @NotNull}: отсутствие метки — ошибка клиента, а не молчаливый
 * выбор «вверх». Иначе опечатка в теле запроса поднимала бы предложение
 * вместо того, чтобы быть замеченной.
 *
 * @param kind {@code UP} — стоит прочитать первым, {@code DOWN} — не по делу
 */
public record ProposalMarkRequest(

        @NotNull(message = "метка обязательна")
        RelevanceMark kind
) {
}
