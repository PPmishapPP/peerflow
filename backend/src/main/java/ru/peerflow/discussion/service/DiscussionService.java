package ru.peerflow.discussion.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.config.PeerflowThresholds;
import ru.peerflow.discussion.domain.Message;
import ru.peerflow.discussion.domain.MessageOrder;
import ru.peerflow.discussion.repo.MessageRepository;
import ru.peerflow.discussion.web.dto.MessageResponse;
import ru.peerflow.discussion.web.dto.PostMessageRequest;
import ru.peerflow.discussion.web.dto.ThreadResponse;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalNotFoundException;
import ru.peerflow.realtime.EventPublisher;
import ru.peerflow.realtime.EventType;
import ru.peerflow.relevance.domain.RelevanceMark;

/**
 * Дискуссия под предложением: сообщения, ответы и метки «по делу»
 * ({@code BR-DISC-1}–{@code BR-DISC-3}, {@code BR-DISC-7},
 * {@code BR-VOTE-6}).
 *
 * <p>Что здесь, а что в домене: правила «одна метка на человека», «своё
 * оценивать нельзя», «ответ только в свою ветку», «текст не пустой» живут в
 * {@link Message}; порядок сообщений — в {@link MessageOrder}, а сама формула
 * значимости — в правиле «по делу» ({@code BR-REL-2}, {@code BR-REL-3}).
 * Сервис только загружает данные, проверяет доступ и собирает дерево ответов.
 *
 * <p>Дерево собирает сервер, а не клиент: вложенность и порядок внутри ветки —
 * правило сообщества ({@code BR-DISC-6}).
 *
 * <p>Скрытия в ветке нет: метка «вниз» опускает сообщение, но не прячет его
 * ({@code BR-REL-1}). Поэтому сервис не фильтрует сообщения и не считает
 * «сколько скрыто» — все аргументы остаются читаемыми.
 */
@Service
@RequiredArgsConstructor
public class DiscussionService {

    private final MessageRepository messageRepository;
    private final ProposalRepository proposalRepository;
    private final UserRepository userRepository;
    private final PeerflowThresholds thresholds;
    private final EventPublisher events;
    private final Clock clock;

    /**
     * Пишет сообщение или ответ на сообщение ({@code BR-DISC-1},
     * {@code BR-DISC-3}).
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение, под которым идёт дискуссия
     * @param request    текст и, возможно, родительское сообщение
     * @return ветка обсуждения после добавления
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws ProposalNotFoundException   если предложения нет в этом сообществе
     * @throws MessageNotFoundException    если родителя нет в этом предложении
     */
    @Transactional
    public ThreadResponse post(UUID memberId, UUID proposalId,
                               PostMessageRequest request) {
        User member = loadActiveMember(memberId);
        Proposal proposal = loadProposal(member, proposalId);
        // BR-DISC-3: обсуждение живёт, пока идёт разбор предложения. Принятое
        // или отклонённое предложение — архив, и новые сообщения в нём не
        // появляются, иначе ветка росла бы под уже решённым вопросом.
        proposal.requireDiscussionOpen("писать в обсуждении нельзя");
        Message parent = loadParent(proposal, request.parentId());

        Message message = Message.create(
                proposal, member, parent, request.body(), clock.instant());
        messageRepository.save(message);
        // BR-DISC-1: живая лента. Событие уходит после коммита, иначе клиент
        // перезапросил бы ветку, в которой сообщения ещё нет.
        events.publishAfterCommit(
                proposal.getCommunity(), EventType.MESSAGE_POSTED, proposal.getId());

        return threadFor(member, proposal, MessageSort.RELEVANT);
    }

    /**
     * Ставит или меняет метку «по делу» на сообщении ({@code BR-REL-1},
     * {@code BR-VOTE-6}).
     *
     * <p>Одна метка на человека: повторное нажатие меняет её вид. Поэтому
     * быстрые повторные нажатия на клиенте не создают дублей и не раздувают
     * счётчики.
     *
     * @param memberId  аккаунт из токена
     * @param messageId сообщение
     * @param kind      вид метки
     * @return ветка обсуждения после метки
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws MessageNotFoundException    если сообщения нет в этом сообществе
     */
    @Transactional
    public ThreadResponse react(UUID memberId, UUID messageId, RelevanceMark kind) {
        User member = loadActiveMember(memberId);
        Message message = loadMessage(member, messageId);
        // BR-LIFE-2: после решения предложение — архив. Чтение остаётся, но
        // новая метка изменила бы порядок в уже закрытом обсуждении, поэтому
        // запрещена так же, как новое сообщение.
        message.getProposal().requireDiscussionOpen("оценивать сообщение нельзя");
        message.react(member, kind);
        // BR-REL-1: метки меняют порядок и счётчики — это тоже «горячая»
        // поверхность, и лента должна перерисоваться без ручного обновления.
        events.publishAfterCommit(message.getProposal().getCommunity(),
                EventType.MESSAGE_POSTED, message.getProposal().getId());
        return threadFor(member, message.getProposal(), MessageSort.RELEVANT);
    }

    /**
     * Ветка обсуждения предложения ({@code BR-DISC-1}–{@code BR-DISC-7}).
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение
     * @param sort       порядок сообщений на каждом уровне ветки
     * @return корневые сообщения с вложенными ответами
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws ProposalNotFoundException   если предложения нет в этом сообществе
     */
    @Transactional(readOnly = true)
    public ThreadResponse thread(UUID memberId, UUID proposalId, MessageSort sort) {
        User member = loadActiveMember(memberId);
        Proposal proposal = loadProposal(member, proposalId);
        return threadFor(member, proposal, sort);
    }

    /**
     * Ветка обсуждения в порядке «По делу» — для экранов, где выбора ещё нет.
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение
     * @return корневые сообщения с вложенными ответами
     */
    @Transactional(readOnly = true)
    public ThreadResponse thread(UUID memberId, UUID proposalId) {
        return thread(memberId, proposalId, MessageSort.RELEVANT);
    }

    private ThreadResponse threadFor(User viewer, Proposal proposal, MessageSort sort) {
        List<Message> messages = messageRepository.findAllForProposal(proposal);
        // Момент чтения берём один на всю ветку: иначе два сообщения,
        // прочитанные в разные микросекунды, могли бы попасть в разные блоки
        // и порядок «поехал» бы между запросами (BR-REL-3).
        Instant now = clock.instant();
        Duration window = thresholds.relevanceWindow();
        Comparator<Message> order = sort == MessageSort.NEW
                ? MessageOrder.NEWEST
                : MessageOrder.relevant(now, window);

        Map<UUID, List<Message>> repliesByParent = new LinkedHashMap<>();
        List<Message> roots = new ArrayList<>();
        for (Message message : messages) {
            if (message.getParent() == null) {
                roots.add(message);
            } else {
                repliesByParent
                        .computeIfAbsent(message.getParent().getId(), id -> new ArrayList<>())
                        .add(message);
            }
        }

        roots.sort(order);
        return new ThreadResponse(roots.stream()
                .map(root -> response(root, viewer, repliesByParent, order, now, window))
                .toList());
    }

    private MessageResponse response(Message message, User viewer,
                                     Map<UUID, List<Message>> repliesByParent,
                                     Comparator<Message> order,
                                     Instant now, Duration window) {
        List<Message> replies = new ArrayList<>(
                repliesByParent.getOrDefault(message.getId(), List.of()));
        replies.sort(order);
        var relevance = message.relevance(now, window);

        return new MessageResponse(
                message.getId(),
                message.getAuthor().getId(),
                message.getAuthor().getDisplayName(),
                message.getAuthor().hasAvatar(),
                message.getBody(),
                message.getCreatedAt(),
                message.upCount(),
                message.downCount(),
                relevance.score(),
                relevance.waitingForReview(),
                markOf(message, viewer),
                // BR-REL-1: своё сообщение оценивать нельзя, и кнопки должны
                // быть недоступны, а не отклонять нажатие уже после отправки.
                !Objects.equals(message.getAuthor(), viewer),
                // BR-DISC-9: глубину и право ответа считает домен, клиент их не
                // выводит сам (BR-WEB-5).
                message.depth(),
                canReply(message, viewer),
                // BR-DISC-6: порядок действует и внутри веток, вложенно — на
                // каждом уровне одинаково.
                replies.stream()
                        .map(reply -> response(
                                reply, viewer, repliesByParent, order, now, window))
                        .toList());
    }

    /**
     * Может ли человек ответить на это сообщение ({@code BR-DISC-9}).
     *
     * <p>Право ответа — сумма двух условий: правило ветки и открытость
     * обсуждения. Клиент показывает кнопку только там, где оба выполнены
     * ({@code BR-WEB-15}), поэтому второй проверки на клиенте нет.
     *
     * @param message  сообщение
     * @param viewer   кто смотрит
     * @return {@code true}, если ответ разрешён
     */
    private boolean canReply(Message message, User viewer) {
        return message.getProposal().isDiscussionOpen() && message.canBeRepliedBy(viewer);
    }

    private RelevanceMark markOf(Message message, User viewer) {
        var reaction = message.reactionOf(viewer);
        return reaction == null ? null : reaction.getKind();
    }

    private Message loadParent(Proposal proposal, String parentId) {
        if (parentId == null || parentId.isBlank()) {
            return null;
        }
        UUID id;
        try {
            id = UUID.fromString(parentId.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "некорректный идентификатор родительского сообщения");
        }
        // Родитель обязан быть в этом же предложении: иначе ветка уехала бы
        // в чужую задачу ({@code BR-DISC-3}).
        return messageRepository.findById(id)
                .filter(found -> Objects.equals(found.getProposal(), proposal))
                .orElseThrow(() -> new MessageNotFoundException(id));
    }

    private Message loadMessage(User member, UUID messageId) {
        Objects.requireNonNull(messageId, "сообщение обязательно");
        // Ищем только в своём сообществе: чужое сообщение не должно даже
        // подтверждать своё существование ({@code BR-PRIV-1}).
        return messageRepository.findById(messageId)
                .filter(found -> Objects.equals(
                        found.getProposal().getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new MessageNotFoundException(messageId));
    }

    private Proposal loadProposal(User member, UUID proposalId) {
        Objects.requireNonNull(proposalId, "предложение обязательно");
        return proposalRepository.findById(proposalId)
                .filter(proposal -> Objects.equals(proposal.getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new ProposalNotFoundException(proposalId));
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
}
