package ru.peerflow.community.web.dto;

import java.time.Instant;
import java.util.List;

import ru.peerflow.legitimacy.web.dto.DelegationResponse;
import ru.peerflow.proposal.web.dto.MemberVoteResponse;
import ru.peerflow.recognition.web.dto.ReputationEntryResponse;

/**
 * Профиль другого члена сообщества одним ответом ({@code BR-JOIN-8},
 * {@code BR-JOIN-9}, {@code BR-WEB-13}).
 *
 * <p>Один ответ, а не четыре запроса: экран показывает карточку, репутацию,
 * голоса и передачи доверия одновременно, и разные моменты времени дали бы
 * расхождение — голосование, закрытое между запросами, выглядело бы и открытым,
 * и решённым. По той же причине сюда же попадает репутация
 * ({@code BR-REP-2}).
 *
 * <p>Блоки не пересекаются и не дублируют краткую карточку
 * ({@code BR-JOIN-9}):
 * <ul>
 *   <li>{@code member} — кто это: фото, имя, описание, дата вступления;</li>
 *   <li>{@code registeredAt} — когда человек зарегистрировал аккаунт, то есть
 *       когда он появился в системе, а не в сообществе;</li>
 *   <li>{@code reputation} — накопленный вес ({@code BR-REP-2});</li>
 *   <li>{@code reputationEntries} — из чего он сложился: кто и за какую работу
 *       признал ({@code BR-RECOG-4});</li>
 *   <li>{@code votes} — как человек голосовал по предложениям, включая
 *       решённые ({@code BR-VOTE-16});</li>
 *   <li>{@code delegations} — кому он передал доверие по активным предметам
 *       ({@code BR-LEGIT-8}, {@code BR-LEGIT-7}).</li>
 * </ul>
 *
 * <p>Дата регистрации лежит отдельным полем, а не в краткой карточке: строка
 * списка не повторяет профиль ({@code BR-JOIN-9}), и отличать две даты —
 * «когда зарегистрировался» и «когда приняли» — дело профиля, а не списка.
 *
 * <p>Остатка признания здесь нет: он принадлежит человеку, а не его витрине, и
 * показывать чужой запас значило бы приглашать считать чужие траты.
 *
 * @param member       краткая карточка человека
 * @param registeredAt когда зарегистрирован аккаунт; не {@code null}
 * @param reputation   репутация; {@code 0}, если начислений не было
 * @param reputationEntries записи, из которых сложилась репутация
 * @param votes        голоса по предложениям; пустой список — «не голосовал»
 * @param delegations  передачи доверия по активным задачам и обсуждениям
 */
public record MemberProfileResponse(
        MemberSummaryResponse member,
        Instant registeredAt,
        long reputation,
        List<ReputationEntryResponse> reputationEntries,
        List<MemberVoteResponse> votes,
        List<DelegationResponse> delegations
) {
}
