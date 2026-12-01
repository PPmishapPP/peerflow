package ru.peerflow.proposal.web.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Голос члена сообщества по предложению — как его видит сообщество
 * ({@code BR-VOTE-16}).
 *
 * <p>Отличие от {@link MyOpenVoteResponse}: здесь не «мои голоса, по которым ещё
 * не решено», а все голоса человека, включая поданные по уже решённым
 * предложениям ({@code BR-VOTE-16}). Поэтому нет остатка срока — по решённому
 * голосованию его не существует, — но есть ссылка на задачу, чтобы профиль мог
 * отправить человека туда, где решение живёт дальше ({@code BR-TASK-1}).
 *
 * <p>Сторона одна: голос меняется на месте ({@code BR-VOTE-13}), истории смен не
 * ведётся, и сообществу показывается последняя сторона. Причина исхода и стадия
 * приходят подписями с сервера ({@code BR-WEB-5}): клиент не выводит их из
 * счётчиков и дат.
 *
 * @param proposalId   предложение
 * @param title        тема предложения
 * @param stage        подпись стадии предложения
 * @param inFavor      {@code true} — «делаем», {@code false} — «не делаем»
 * @param castAt       когда голос подан или последний раз изменён
 * @param votesFor     сколько голосов «за» сейчас
 * @param votesAgainst сколько голосов «против» сейчас
 * @param votingStatus почему голосование идёт или чем оно закончилось
 * @param taskId       задача, созданная решением «делаем»; иначе {@code null}
 */
public record MemberVoteResponse(
        UUID proposalId,
        String title,
        String stage,
        boolean inFavor,
        Instant castAt,
        long votesFor,
        long votesAgainst,
        String votingStatus,
        UUID taskId
) {
}
