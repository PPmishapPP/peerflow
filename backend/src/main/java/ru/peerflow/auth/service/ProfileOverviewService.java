package ru.peerflow.auth.service;

import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.auth.web.dto.MyOverviewResponse;
import ru.peerflow.auth.web.dto.ProfileResponse;
import ru.peerflow.config.PeerflowThresholds;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.legitimacy.web.dto.MyLegitimacyResponse;
import ru.peerflow.legitimacy.web.dto.DelegationResponse;
import ru.peerflow.legitimacy.web.dto.MyLeaderTaskResponse;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.MyOpenVoteResponse;
import ru.peerflow.recognition.domain.RecognitionSupply;
import ru.peerflow.recognition.service.RecognitionService;
import ru.peerflow.recognition.web.dto.RecognitionSupplyResponse;
import ru.peerflow.reputation.service.ReputationService;
import ru.peerflow.subtask.service.SubtaskService;
import ru.peerflow.subtask.web.dto.MyExecutingSubtaskResponse;
import ru.peerflow.task.service.TaskService;

/**
 * Собирает страницу профиля одним ответом ({@code BR-WEB-11}).
 *
 * <p>Сервис намеренно тонкий: он не считает ни голосов, ни поддержки, ни
 * сроков. Каждый блок приходит из сервиса, который владеет его правилом, —
 * и это не стилистическое предпочтение, а требование корректности. Правила
 * легитимности, закрытия голосования и смены лидера применяются при чтении
 * ({@code BR-LEADER-9}, {@code BR-VOTE-9}), поэтому «привести данные в
 * актуальное состояние» обязан именно владелец правила. Агрегатор, который
 * делал бы это сам, повторял бы порядок вызовов, и порядок разъехался бы с
 * карточкой задачи или предложения.
 *
 * <p>Транзакция здесь не {@code readOnly}: блоки профиля досчитывают истёкшие
 * голосования и завершившиеся мандаты, то есть пишут. Если бы профиль читался
 * в режиме «только чтение», устаревшее голосование оставалось бы в блоке «мои
 * голоса» до первого захода на саму задачу.
 *
 * <p>Человек, ещё не принятый в сообщество, получает свой профиль и пустые
 * блоки. Это не ошибка доступа: экран ожидания ({@code BR-JOIN-4}) — штатное
 * состояние, и отказывать в собственном профиле было бы неверно. Правила
 * сообщества к такому человеку не применяются, поэтому остальные блоки просто
 * не запрашиваются.
 */
@Service
@RequiredArgsConstructor
public class ProfileOverviewService {

    private final AuthService authService;
    private final LegitimacyService legitimacyService;
    private final TaskService taskService;
    private final ProposalService proposalService;
    private final SubtaskService subtaskService;
    private final RecognitionService recognitionService;
    private final ReputationService reputationService;
    private final PeerflowThresholds thresholds;

    /**
     * Профиль, репутация и её записи, признание, передачи доверия, свои
     * открытые голоса, свои задачи под мандатом лидера и подзадачи, где я
     * исполнитель.
     *
     * @param userId аккаунт из токена
     * @return сводка профиля
     * @throws AccountNotFoundException если аккаунт не найден
     */
    @Transactional
    public MyOverviewResponse overview(UUID userId) {
        ProfileResponse profile = authService.currentUser(userId);
        if (!profile.member()) {
            // BR-RECOG-1: признания у непринятого нет, и норма ему не показывается
            // как обещание — иначе экран ждал бы права, которого не будет.
            return new MyOverviewResponse(
                    profile, 0L, List.of(),
                    new RecognitionSupplyResponse(0, 0, 0),
                    List.of(), List.of(), List.of(), List.of());
        }

        // Репутация и передачи приходят вместе (BR-LEGIT-2, BR-REP-2): это один
        // блок экрана, и два запроса дали бы два момента времени в одной рамке.
        MyLegitimacyResponse legitimacy = legitimacyService.myLegitimacy(userId);
        List<MyLeaderTaskResponse> leaderTasks = taskService.myLeaderTasks(userId);
        List<MyOpenVoteResponse> openVotes = proposalService.myOpenVotes(userId);
        // BR-SUB-11: подзадачи исполнителя — отдельный блок того же экрана,
        // поэтому он приходит тем же ответом, а не своим запросом.
        List<MyExecutingSubtaskResponse> executingSubtasks =
                subtaskService.myExecutingSubtasks(userId);
        // BR-RECOG-2, BR-RECOG-4: остаток и происхождение — рядом с суммой, и
        // тоже в этом ответе: иначе витрина показывала бы два момента времени.
        RecognitionSupply supply = recognitionService.supplyOf(userId);

        return new MyOverviewResponse(
                profile,
                legitimacy.reputation(),
                reputationService.entriesOf(userId),
                new RecognitionSupplyResponse(supply.balance(), supply.norm(), supply.cap()),
                legitimacy.delegations(),
                openVotes,
                leaderTasks,
                executingSubtasks);
    }
}
