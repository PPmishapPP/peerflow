package ru.peerflow.proposal.web.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Своё голосование по предложению, которое ещё не решено
 * ({@code BR-VOTE-14}, {@code BR-VOTE-15}).
 *
 * <p>Строка существует ровно потому, что человек уже проголосовал: в профиле
 * нужно показать «за что я голосовал и когда это решится», а не весь список
 * обсуждений. После решения голосование уходит из профиля — решение видно в
 * самой задаче ({@code BR-VOTE-14}).
 *
 * <p>Сторона голоса — последняя, а не первая: голос можно менять
 * ({@code BR-VOTE-13}), и профиль обязан показывать то, что человек выбрал
 * сейчас.
 *
 * <p>Причина исхода приходит подписью с сервера ({@code BR-WEB-5}): клиент
 * не выводит её из счётчиков сам, иначе правило большинства пришлось бы
 * повторять на каждом экране. По той же причине сервер считает и остаток срока
 * ({@code BR-VOTE-15}): у клиента могут быть неверные часы.
 *
 * @param proposalId      предложение
 * @param title           тема предложения
 * @param stage           подпись стадии предложения ({@code BR-WEB-5})
 * @param inFavor         {@code true} — «делаем», {@code false} — «не делаем»
 * @param castAt          когда голос подан или последний раз изменён
 * @param votesFor        сколько голосов «за» сейчас
 * @param votesAgainst    сколько голосов «против» сейчас
 * @param votingStatus    почему голосование ещё идёт ({@code BR-VOTE-10},
 *                        {@code BR-VOTE-11}) — текст от сервера
 * @param decideAt        когда голосование закроется само
 * @param secondsRemaining остаток до {@code decideAt}; отрицательным не бывает
 */
public record MyOpenVoteResponse(
        UUID proposalId,
        String title,
        String stage,
        boolean inFavor,
        Instant castAt,
        long votesFor,
        long votesAgainst,
        String votingStatus,
        Instant decideAt,
        long secondsRemaining
) {
}
