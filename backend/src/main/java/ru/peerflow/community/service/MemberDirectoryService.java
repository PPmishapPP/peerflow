package ru.peerflow.community.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.domain.UserStatus;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.web.dto.MemberProfileResponse;
import ru.peerflow.community.web.dto.MemberSummaryResponse;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.legitimacy.web.dto.MyLegitimacyResponse;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.MemberVoteResponse;
import ru.peerflow.reputation.service.ReputationService;

/**
 * Раздел «Члены»: список состава и чужой профиль ({@code BR-JOIN-8},
 * {@code BR-JOIN-9}, {@code BR-WEB-13}).
 *
 * <p>Сервис намеренно тонкий. Он не считает ни репутации, ни голосов, ни
 * передач доверия: каждый блок приходит из сервиса, который владеет правилом.
 * Это не стилистика, а требование корректности — правила легитимности и
 * закрытия голосования применяются при чтении ({@code BR-VOTE-9},
 * {@code BR-LEADER-9}), и приводить данные в актуальное состояние обязан
 * владелец правила. Агрегатор, который делал бы это сам, повторял бы порядок
 * вызовов, и порядок разъехался бы с карточкой предложения или задачи.
 *
 * <p>Поэтому транзакция чужого профиля не {@code readOnly}: блоки досчитывают
 * истёкшие голосования, и запись здесь — та же особенность, что у своего
 * профиля. Иначе человек увидел бы у другого голосование открытым, хотя оно по
 * правилу уже решилось.
 */
@Service
@RequiredArgsConstructor
public class MemberDirectoryService {

    private final UserRepository userRepository;
    private final ReputationService reputationService;
    private final LegitimacyService legitimacyService;
    private final ProposalService proposalService;

    /**
     * Действующие члены сообщества с репутацией ({@code BR-JOIN-8}).
     *
     * <p>Люди и репутации читаются двумя запросами, а не запросом на каждого
     * человека: список открывается часто, и N+1 здесь заметен. Для человека без
     * начислений сумма равна нулю — это состояние, а не отсутствие строки.
     *
     * @param memberId аккаунт из токена
     * @return краткие карточки в порядке, пришедшем из базы
     * @throws MembershipRequiredException если аккаунт не действующий член
     */
    @Transactional(readOnly = true)
    public List<MemberSummaryResponse> members(UUID memberId) {
        User member = loadActiveMember(memberId);
        List<User> members =
                userRepository.findAllForCommunity(member.getCommunity(), UserStatus.ACTIVE);

        Map<UUID, Long> reputation = reputationService.reputationOf(
                members.stream().map(User::getId).toList());

        List<MemberSummaryResponse> summaries = new ArrayList<>(members.size());
        for (User found : members) {
            summaries.add(summary(found, reputation.getOrDefault(found.getId(), 0L)));
        }
        return summaries;
    }

    /**
     * Профиль другого члена сообщества одним ответом ({@code BR-JOIN-9},
     * {@code BR-WEB-13}).
     *
     * <p>Блоки собираются в одной транзакции и в одном порядке у владельцев
     * правил: репутация и передачи — из легитимности, голоса — из предложений.
     * Так экран показывает один момент времени, а не четыре. Видимость голосов
     * и передач постоянна: настройки «скрыть» нет ({@code BR-LIMIT-8}).
     *
     * @param memberId       аккаунт из токена
     * @param targetMemberId чей профиль смотрят
     * @return профиль с репутацией, голосами и передачами доверия
     * @throws MembershipRequiredException если спрашивающий не действующий член
     * @throws MemberNotFoundException     если названный аккаунт не действующий
     *                                     член этого сообщества
     */
    @Transactional
    public MemberProfileResponse overview(UUID memberId, UUID targetMemberId) {
        User member = loadActiveMember(memberId);
        User target = loadVisibleMember(member, targetMemberId);

        // Репутация и передачи приходят вместе (BR-LEGIT-8, BR-REP-2): это один
        // блок экрана, и два запроса дали бы два момента времени в одной рамке.
        MyLegitimacyResponse legitimacy =
                legitimacyService.legitimacyOf(memberId, targetMemberId);
        List<MemberVoteResponse> votes =
                proposalService.memberVotes(memberId, targetMemberId);

        return new MemberProfileResponse(
                summary(target, legitimacy.reputation()),
                target.getCreatedAt(),
                legitimacy.reputation(),
                // BR-RECOG-4: записи рядом с суммой — в чужом профиле так же,
                // как в своём: витрина достижений открыта сообществу.
                reputationService.entriesOf(targetMemberId),
                votes,
                legitimacy.delegations());
    }

    private MemberSummaryResponse summary(User user, long reputation) {
        return new MemberSummaryResponse(
                user.getId(),
                user.getDisplayName(),
                user.getAbout(),
                user.getAvatarPath(),
                user.hasAvatar(),
                user.getJoinedAt(),
                reputation);
    }

    private User loadActiveMember(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountNotFoundException(userId));
        if (!user.isActiveMember()) {
            throw new MembershipRequiredException(
                    "действие доступно только действующему члену сообщества");
        }
        return user;
    }

    /**
     * Аккаунт, о котором можно рассказывать: только действующий член этого же
     * сообщества ({@code BR-JOIN-8}, {@code BR-PRIV-1}).
     *
     * <p>Непринятый, удалённый и чужой неотличимы от несуществующего: сервер не
     * подтверждает даже существование человека из другого сообщества.
     */
    private User loadVisibleMember(User viewer, UUID targetId) {
        Objects.requireNonNull(targetId, "член сообщества обязателен");
        return userRepository.findById(targetId)
                .filter(target -> target.isActiveMember()
                        && Objects.equals(target.getCommunity(), viewer.getCommunity()))
                .orElseThrow(() -> new MemberNotFoundException(targetId));
    }
}
