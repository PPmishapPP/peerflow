package ru.peerflow.proposal.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import lombok.RequiredArgsConstructor;

import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.proposal.domain.DescriptionAnchors;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.domain.ProposalImage;
import ru.peerflow.proposal.domain.ProposalPoll;
import ru.peerflow.proposal.domain.ProposalPollOption;
import ru.peerflow.proposal.domain.ProposalPollVote;
import ru.peerflow.proposal.repo.ProposalImageRepository;
import ru.peerflow.proposal.repo.ProposalPollRepository;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.web.dto.PollResponse;
import ru.peerflow.proposal.web.dto.ProposalImageResponse;

/**
 * Оформление описания: картинки и совещательные опросы
 * ({@code BR-FORMAT-3}, {@code BR-POLL-1}–{@code BR-POLL-6}).
 *
 * <p>Сервис отвечает за три вещи, которые не принадлежат правилам предложения:
 * <ul>
 *   <li>файл картинки принимается и отдаётся только члену сообщества
 *       ({@code BR-PRIV-1}, {@code BR-FORMAT-3});</li>
 *   <li>опрос читается и собирается в ответ ({@code BR-POLL-4});</li>
 *   <li>ответ на опрос проверяет открытость обсуждения и членство
 *       ({@code BR-POLL-3}, {@code BR-POLL-5}).</li>
 * </ul>
 *
 * <p>Решения о предложении здесь не принимаются: ни {@code tally()}, ни
 * значимость, ни стадия опрос не читают и не меняют ({@code BR-POLL-1}).
 */
@Service
@RequiredArgsConstructor
public class ProposalFormatService {

    /** Префикс адреса файла в ответе клиенту. */
    private static final String IMAGE_URL_PREFIX = "/api/proposals/images/";

    private final ProposalRepository proposalRepository;
    private final ProposalImageRepository imageRepository;
    private final ProposalPollRepository pollRepository;
    private final ProposalImageStorage storage;
    private final UserRepository userRepository;
    private final Clock clock;

    /**
     * Принимает картинку описания до внесения предложения
     * ({@code BR-FORMAT-3}).
     *
     * <p>Файл сохраняется сразу, но привязывается к предложению только при его
     * создании: автор должен получить {@code id}, чтобы вставить якорь в текст
     * ({@code design.md}, решение 3).
     *
     * @param memberId аккаунт из токена
     * @param file     загруженный файл
     * @return изображение с адресом, по которому его скачать
     * @throws MembershipRequiredException если загружает не действующий член
     * @throws IllegalArgumentException    если файл пуст, велик или не картинка
     */
    @Transactional
    public ProposalImageResponse upload(UUID memberId, MultipartFile file) {
        User member = loadActiveMember(memberId);
        String path = storage.store(file);
        ProposalImage image = imageRepository.save(ProposalImage.uploaded(
                member, path, contentTypeOf(path), sizeOf(file), clock.instant()));
        return responseOf(image);
    }

    /**
     * Отдаёт файл картинки члену сообщества ({@code BR-PRIV-1}).
     *
     * <p>Картинка доступна тому, кто может читать само предложение. Пока файл
     * не привязан к предложению, его видит только загрузивший: чужой файл без
     * предложения не должен утекать.
     *
     * @param memberId аккаунт из токена
     * @param imageId  изображение
     * @return путь на диске и тип содержимого
     * @throws MembershipRequiredException если смотрит не действующий член
     * @throws ProposalFormatNotFoundException если файла нет или он чужой
     */
    @Transactional(readOnly = true)
    public StoredImage file(UUID memberId, UUID imageId) {
        User member = loadActiveMember(memberId);
        ProposalImage image = imageRepository.findById(imageId)
                .filter(found -> visibleTo(found, member))
                .orElseThrow(() -> new ProposalFormatNotFoundException(imageId));
        Path path = storage.resolve(image.getPath());
        if (!Files.exists(path)) {
            // Файл могли убрать с диска при переносе каталога: запись в базе
            // ещё есть, а показать нечего. Для клиента это «не найдено».
            throw new ProposalFormatNotFoundException(imageId);
        }
        return new StoredImage(path, image.getContentType());
    }

    /**
     * Итог опроса после ответа ({@code BR-POLL-3}, {@code BR-POLL-5}).
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение
     * @param pollKey    ключ опроса
     * @param optionId   выбранный вариант
     * @return опрос с обновлённым итогом
     * @throws MembershipRequiredException если отвечает не действующий член
     * @throws ProposalNotFoundException   если предложения нет в сообществе
     * @throws ProposalFormatNotFoundException если опроса с таким ключом нет
     * @throws IllegalStateException       если обсуждение уже закрыто
     */
    @Transactional
    public PollResponse answer(UUID memberId, UUID proposalId, String pollKey, UUID optionId) {
        User member = loadActiveMember(memberId);
        Proposal proposal = proposalRepository.findByIdWithVotes(proposalId)
                .filter(found -> Objects.equals(found.getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new ProposalNotFoundException(proposalId));
        ProposalPoll poll = proposal.answerPoll(pollKey, member, optionId, clock.instant());
        return responseOf(poll, member, proposal.isDiscussionOpen());
    }

    /**
     * Опросы предложения для карточки ({@code BR-POLL-4}, {@code BR-POLL-6}).
     *
     * <p>Два запроса на все опросы: варианты и ответы. По одному запросу на
     * опрос был бы N+1, а в списке опросы не нужны вовсе.
     *
     * @param proposalId предложение
     * @param viewer     тот, кто смотрит
     * @param canAnswer  открыто ли обсуждение — ответить можно только тогда
     * @return опросы по порядку создания
     */
    @Transactional(readOnly = true)
    public List<PollResponse> polls(UUID proposalId, User viewer, boolean canAnswer) {
        List<ProposalPoll> polls = pollRepository.findAllForProposal(proposalId);
        if (polls.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = polls.stream().map(ProposalPoll::getId).toList();
        List<ProposalPollVote> votes = pollRepository.votesOf(ids);
        List<PollResponse> responses = new ArrayList<>(polls.size());
        for (ProposalPoll poll : polls) {
            List<ProposalPollVote> own = votes.stream()
                    .filter(vote -> Objects.equals(vote.getPoll().getId(), poll.getId()))
                    .toList();
            responses.add(responseOf(poll, viewer, canAnswer, own));
        }
        return responses;
    }

    /**
     * Изображения предложения для карточки ({@code BR-FORMAT-3}).
     *
     * @param proposalId предложение
     * @return изображения в порядке загрузки
     */
    @Transactional(readOnly = true)
    public List<ProposalImageResponse> images(UUID proposalId) {
        return imageRepository.findByProposalIdOrderByCreatedAtAsc(proposalId).stream()
                .map(this::responseOf)
                .toList();
    }

    /**
     * Привязывает к предложению картинки из якорей описания
     * ({@code BR-FORMAT-3}).
     *
     * <p>Проверок три и все обязательны: якорь указывает на существующую
     * запись, запись загрузил сам автор, и каждая загруженная картинка вставлена
     * в текст. Иначе читатель увидел бы пустое место либо файл, который никто
     * не сможет найти.
     *
     * @param proposal    созданное предложение
     * @param author      автор предложения
     * @param description описание с якорями
     * @throws IllegalArgumentException если якорь и загрузки не совпадают
     */
    @Transactional
    public void attachImages(Proposal proposal, User author, String description) {
        DescriptionAnchors anchors = DescriptionAnchors.parse(description);
        if (anchors.imageIds().isEmpty()) {
            return;
        }
        List<ProposalImage> images = imageRepository.findAllByIdIn(anchors.imageIds());
        Set<UUID> found = new LinkedHashSet<>();
        for (ProposalImage image : images) {
            if (!image.isUploadedBy(author)) {
                throw new IllegalArgumentException("картинка загружена другим человеком");
            }
            found.add(image.getId());
        }
        anchors.requireImagesKnown(found);
        proposal.attachImages(images);
    }

    private boolean visibleTo(ProposalImage image, User member) {
        if (image.getProposal() == null) {
            // Файл ещё не привязан: его видит только загрузивший.
            return image.isUploadedBy(member);
        }
        return Objects.equals(image.getProposal().getCommunity(), member.getCommunity());
    }

    private PollResponse responseOf(ProposalPoll poll, User viewer, boolean canAnswer) {
        // После ответа считаем по самому опросу: его коллекция уже загружена
        // этим же вызовом, и второй запрос за голосами был бы лишним.
        List<PollResponse.Option> options = poll.tally().stream()
                .map(tally -> new PollResponse.Option(
                        tally.option().getId(), tally.option().getLabel(), tally.votes()))
                .toList();
        ProposalPollVote mine = poll.voteOf(viewer);
        return new PollResponse(poll.getPollKey(), poll.getQuestion(), options,
                poll.answers(), mine == null ? null : mine.getOption().getId(), canAnswer);
    }

    private PollResponse responseOf(ProposalPoll poll, User viewer, boolean canAnswer,
                                    List<ProposalPollVote> votes) {
        List<PollResponse.Option> options = new ArrayList<>();
        for (ProposalPollOption option : poll.getOptions()) {
            long count = votes.stream().filter(vote -> vote.isFor(option)).count();
            options.add(new PollResponse.Option(option.getId(), option.getLabel(), count));
        }
        // Свой выбор берём из уже прочитанных ответов: это единственный выбор
        // человека в опросе (BR-POLL-3), и второго запроса не нужно.
        UUID mine = votes.stream()
                .filter(vote -> vote.isCastBy(viewer))
                .map(vote -> vote.getOption().getId())
                .findFirst()
                .orElse(null);
        return new PollResponse(poll.getPollKey(), poll.getQuestion(), options,
                votes.size(), mine, canAnswer);
    }

    private ProposalImageResponse responseOf(ProposalImage image) {
        return new ProposalImageResponse(image.getId(),
                IMAGE_URL_PREFIX + image.getId(), image.getContentType());
    }

    private static String contentTypeOf(String path) {
        return MediaTypeFactory.getMediaType(path)
                .map(MediaType::toString)
                .orElse(MediaType.APPLICATION_OCTET_STREAM_VALUE);
    }

    private static long sizeOf(MultipartFile file) {
        return file.getSize();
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
     * Файл картинки, готовый к отдаче клиенту.
     *
     * @param path        путь на диске
     * @param contentType тип содержимого из записи
     */
    public record StoredImage(Path path, String contentType) {
    }
}
