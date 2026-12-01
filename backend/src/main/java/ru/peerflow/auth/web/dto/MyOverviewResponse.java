package ru.peerflow.auth.web.dto;

import java.util.List;

import ru.peerflow.legitimacy.web.dto.DelegationResponse;
import ru.peerflow.legitimacy.web.dto.MyLeaderTaskResponse;
import ru.peerflow.proposal.web.dto.MyOpenVoteResponse;

/**
 * Всё, что показывает страница профиля, одним ответом ({@code BR-WEB-11}).
 *
 * <p>Один ответ, а не пять запросов: профиль — это один экран, и разные
 * моменты времени на нём дали бы расхождение. Например, голосование, которое
 * закрылось между запросами, осталось бы в блоке «мои голоса» и одновременно
 * отсутствовало в блоках задач.
 *
 * <p>Блоки не пересекаются по смыслу и не дублируют друг друга:
 * <ul>
 *   <li>{@code profile} — кто я и принят ли я в сообщество;</li>
 *   <li>{@code reputation} — накопленный вес ({@code BR-REP-2});</li>
 *   <li>{@code delegations} — кому я передал доверие и что сейчас с этим
 *       предметом ({@code BR-LEGIT-2}, {@code BR-LEGIT-7}) — пункт «кому
 *       передано доверие» со стадией задачи;</li>
 *   <li>{@code openVotes} — предложения, где я уже голосовал и решение ещё не
 *       принято ({@code BR-VOTE-14}, {@code BR-VOTE-15});</li>
 *   <li>{@code leaderTasks} — задачи, где мандат лидера сейчас мой
 *       ({@code BR-LEADER-12}), с легитимностью и бюджетом.</li>
 * </ul>
 *
 * <p>Человек, которого ещё не приняли в сообщество, получает свой профиль и
 * пустые блоки: экран ожидания ({@code BR-JOIN-4}) — не ошибка доступа, и
 * отвечать отказом на собственный профиль было бы неверно.
 *
 * @param profile     профиль аккаунта
 * @param reputation  репутация; {@code 0}, пока человек не член сообщества
 * @param delegations передачи доверия; пустой список, если членства нет
 * @param openVotes   свои голоса по нерешённым предложениям; возможно пусто
 * @param leaderTasks задачи под моим мандатом лидера; возможно пусто
 */
public record MyOverviewResponse(
        ProfileResponse profile,
        long reputation,
        List<DelegationResponse> delegations,
        List<MyOpenVoteResponse> openVotes,
        List<MyLeaderTaskResponse> leaderTasks
) {
}
