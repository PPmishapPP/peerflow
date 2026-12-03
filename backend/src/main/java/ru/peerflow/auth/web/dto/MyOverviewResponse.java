package ru.peerflow.auth.web.dto;

import java.util.List;

import ru.peerflow.legitimacy.web.dto.DelegationResponse;
import ru.peerflow.legitimacy.web.dto.MyLeaderTaskResponse;
import ru.peerflow.proposal.web.dto.MyOpenVoteResponse;
import ru.peerflow.recognition.web.dto.RecognitionSupplyResponse;
import ru.peerflow.recognition.web.dto.ReputationEntryResponse;
import ru.peerflow.subtask.web.dto.MyExecutingSubtaskResponse;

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
 *   <li>{@code reputationEntries} — из чего он сложился: кто и за какую
 *       работу признал ({@code BR-RECOG-4});</li>
 *   <li>{@code recognition} — мой остаток признания и норма за сутки
 *       ({@code BR-RECOG-2});</li>
 *   <li>{@code delegations} — кому я передал доверие и что сейчас с этим
 *       предметом ({@code BR-LEGIT-2}, {@code BR-LEGIT-7}) — пункт «кому
 *       передано доверие» со стадией задачи;</li>
 *   <li>{@code openVotes} — предложения, где я уже голосовал и решение ещё не
 *       принято ({@code BR-VOTE-14}, {@code BR-VOTE-15});</li>
 *   <li>{@code leaderTasks} — задачи, где мандат лидера сейчас мой
 *       ({@code BR-LEADER-12}), с легитимностью и бюджетом;</li>
 *   <li>{@code executingSubtasks} — подзадачи, где я исполнитель
 *       ({@code BR-SUB-11}), с задачей и стадией.</li>
 * </ul>
 *
 * <p>Человек, которого ещё не приняли в сообщество, получает свой профиль и
 * пустые блоки: экран ожидания ({@code BR-JOIN-4}) — не ошибка доступа, и
 * отвечать отказом на собственный профиль было бы неверно. Признание такому
 * человеку не положено ({@code BR-RECOG-1}), поэтому нулевой запас — не
 * «пусто», а правило.
 *
 * @param profile     профиль аккаунта
 * @param reputation  репутация; {@code 0}, пока человек не член сообщества
 * @param reputationEntries записи, из которых сложилась репутация
 * @param recognition остаток признания и норма; у непринятого — нули
 * @param delegations передачи доверия; пустой список, если членства нет
 * @param openVotes   свои голоса по нерешённым предложениям; возможно пусто
 * @param leaderTasks задачи под моим мандатом лидера; возможно пусто
 * @param executingSubtasks подзадачи, где я исполнитель; возможно пусто
 */
public record MyOverviewResponse(
        ProfileResponse profile,
        long reputation,
        List<ReputationEntryResponse> reputationEntries,
        RecognitionSupplyResponse recognition,
        List<DelegationResponse> delegations,
        List<MyOpenVoteResponse> openVotes,
        List<MyLeaderTaskResponse> leaderTasks,
        List<MyExecutingSubtaskResponse> executingSubtasks
) {
}
