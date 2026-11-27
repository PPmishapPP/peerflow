package ru.peerflow.discussion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.discussion.repo.MessageRepository;
import ru.peerflow.discussion.service.DiscussionService;
import ru.peerflow.discussion.service.MessageSort;
import ru.peerflow.discussion.web.dto.MessageResponse;
import ru.peerflow.discussion.web.dto.PostMessageRequest;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.support.PostgresTestBase;

/**
 * Порядок сообщений по меткам «по делу» ({@code BR-DISC-5}–{@code BR-DISC-7},
 * {@code BR-REL-2}, {@code BR-REL-3}).
 *
 * <p>Главное, что здесь защищается, — две вещи, которые легко перепутать:
 * «нет меток» — это отдельный блок сверху, ограниченный окном ожидания, а
 * внутри оценённых порядок задаёт перевес «вверх минус вниз».
 *
 * <p>Сообщество из пяти человек: чтобы ставить метки от разных людей, нужно
 * несколько независимых аккаунтов, а голосование по предложению при таком
 * составе не должно закрыться само.
 */
@SpringBootTest
class MessageRankingTest extends PostgresTestBase {

    private static final int MEMBERS = 5;

    @Autowired
    private DiscussionService discussionService;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Community community;
    private final java.util.List<User> members = new java.util.ArrayList<>();
    private UUID proposalId;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        members.clear();
        community = communityRepository.save(Community.create("Маяк"));
        for (int i = 0; i < MEMBERS; i++) {
            members.add(member("member" + i, "Член " + i));
        }
        proposalId = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Аренда помещения", "Описание", 12000L)).id();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Неоценённое сообщение выше любого оценённого (BR-REL-3)")
    void unratedMessageGoesAboveRated() {
        UUID supported = postId(members.get(0), "Поддержанное мнение");
        react(members.get(2), supported, RelevanceMark.UP);
        react(members.get(3), supported, RelevanceMark.UP);
        UUID fresh = postId(members.get(1), "Ещё никто не оценил");

        List<MessageResponse> thread = thread(MessageSort.RELEVANT);

        assertThat(thread).extracting(MessageResponse::id)
                .as("пока меток нет, сообщение стоит в очереди на внимание")
                .containsExactly(fresh, supported);
    }

    @Test
    @DisplayName("В блоке ожидания раньше созданное выше (BR-REL-3)")
    void waitingBlockIsOldestFirst() {
        UUID first = postId(members.get(0), "Первое");
        UUID second = postId(members.get(1), "Второе");

        List<MessageResponse> thread = thread(MessageSort.RELEVANT);

        assertThat(thread).extracting(MessageResponse::id)
                .as("очередь внимания: старое неоценённое не должно застревать")
                .containsExactly(first, second);
    }

    @Test
    @DisplayName("Первая метка выводит сообщение из блока ожидания (BR-REL-3)")
    void firstMarkLeavesWaitingBlock() {
        UUID marked = postId(members.get(0), "Оценённое вниз");
        UUID waiting = postId(members.get(1), "Ждёт оценки");

        react(members.get(2), marked, RelevanceMark.DOWN);

        List<MessageResponse> thread = thread(MessageSort.RELEVANT);

        assertThat(thread).extracting(MessageResponse::id)
                .as("оценённое вниз уходит из очереди вниз, даже если оно создано раньше")
                .containsExactly(waiting, marked);
    }

    @Test
    @DisplayName("«Вверх» поднимает выше, чем «вниз» (BR-REL-2)")
    void upOutranksDown() {
        UUID downvoted = postId(members.get(0), "Не по делу");
        UUID upvoted = postId(members.get(1), "По делу");

        react(members.get(2), downvoted, RelevanceMark.DOWN);
        react(members.get(3), upvoted, RelevanceMark.UP);

        List<MessageResponse> thread = thread(MessageSort.RELEVANT);

        assertThat(thread).extracting(MessageResponse::id)
                .containsExactly(upvoted, downvoted);
    }

    @Test
    @DisplayName("При равной значимости выше созданное раньше (BR-REL-3)")
    void equalScoreBreaksByEarlierDate() {
        UUID first = postId(members.get(0), "Раннее");
        UUID second = postId(members.get(1), "Позднее");

        react(members.get(2), first, RelevanceMark.UP);
        react(members.get(3), second, RelevanceMark.UP);

        List<MessageResponse> thread = thread(MessageSort.RELEVANT);

        assertThat(thread).extracting(MessageResponse::id)
                .as("при равном перевесе выигрывает довод, проверенный временем")
                .containsExactly(first, second);
    }

    @Test
    @DisplayName("Спорное +2/−2 не считается неоценённым и уходит вниз (BR-REL-2)")
    void zeroScoreIsNotWaiting() {
        UUID neutral = postId(members.get(0), "Ровно ноль");
        UUID waiting = postId(members.get(1), "Без меток");

        react(members.get(2), neutral, RelevanceMark.UP);
        react(members.get(3), neutral, RelevanceMark.UP);
        react(members.get(4), neutral, RelevanceMark.DOWN);
        react(members.get(1), neutral, RelevanceMark.DOWN);

        List<MessageResponse> thread = thread(MessageSort.RELEVANT);

        assertThat(thread).extracting(MessageResponse::id)
                .as("ноль меток и нулевой перевес — разные состояния")
                .containsExactly(waiting, neutral);
        assertThat(thread.get(1).relevance()).isZero();
        assertThat(thread.get(1).waitingForReview()).isFalse();
    }

    @Test
    @DisplayName("Истекшее окно ожидания отправляет неоценённое в общий порядок (BR-REL-3)")
    void expiredWindowLeavesWaitingBlock() {
        UUID stale = postId(members.get(0), "Давно неоценённое");
        react(members.get(2), stale, RelevanceMark.UP);
        // Сообщение создано шесть часов назад — окно в пять часов истекло.
        ageMessage(stale, 6);
        UUID fresh = postId(members.get(1), "Свежее без меток");

        List<MessageResponse> thread = thread(MessageSort.RELEVANT);

        assertThat(thread).extracting(MessageResponse::id)
                .as("неоценённое всплывает только в пределах окна ожидания")
                .containsExactly(fresh, stale);
    }

    @Test
    @DisplayName("Метка «вниз» не скрывает сообщение (BR-REL-1)")
    void downMarkDoesNotHideMessage() {
        UUID noisy = postId(members.get(0), "Шум");

        react(members.get(1), noisy, RelevanceMark.DOWN);
        react(members.get(2), noisy, RelevanceMark.DOWN);
        List<MessageResponse> thread = react(members.get(3), noisy, RelevanceMark.DOWN);

        assertThat(thread)
                .as("опущенное вниз остаётся в ветке и читается")
                .hasSize(1);
        assertThat(thread.get(0).down()).isEqualTo(3);
        assertThat(thread.get(0).relevance()).isEqualTo(-3);
    }

    @Test
    @DisplayName("«Новые»: свежее сверху, метки не влияют (BR-DISC-5)")
    void newestSortPutsFreshFirst() {
        UUID old = postId(members.get(0), "Старое");
        UUID fresh = postId(members.get(1), "Новое");
        react(members.get(2), old, RelevanceMark.UP);

        List<MessageResponse> thread = thread(MessageSort.NEW);

        assertThat(thread).extracting(MessageResponse::id)
                .as("в «Новых» значимость не влияет: свежее не тонет")
                .containsExactly(fresh, old);
    }

    @Test
    @DisplayName("Порядок внутри ветки — по тому же правилу, что и в корне (BR-DISC-6)")
    void sortsRepliesInsideThread() {
        UUID rootId = postId(members.get(0), "Корень");
        UUID plainReply = replyId(members.get(1), "Обычный ответ", rootId);
        UUID supportedReply = replyId(members.get(2), "Поддержанный ответ", rootId);
        react(members.get(3), supportedReply, RelevanceMark.UP);

        List<MessageResponse> thread = thread(MessageSort.RELEVANT);

        assertThat(thread.get(0).replies()).extracting(MessageResponse::id)
                .as("внутри ветки неоценённый ответ выше оценённого")
                .containsExactly(plainReply, supportedReply);
    }

    @Test
    @DisplayName("Сортировка по умолчанию — «По делу» (BR-DISC-7)")
    void defaultSortIsRelevant() {
        assertThat(MessageSort.parse(null)).isEqualTo(MessageSort.RELEVANT);
        assertThat(MessageSort.parse("  ")).isEqualTo(MessageSort.RELEVANT);
        assertThat(MessageSort.parse("new")).isEqualTo(MessageSort.NEW);
        assertThat(MessageSort.parse("relevant")).isEqualTo(MessageSort.RELEVANT);
    }

    @Test
    @DisplayName("Прежнее «popular» — ошибка клиента, а не молчаливая подмена (BR-DISC-7)")
    void rejectsUnknownSort() {
        assertThatThrownBy(() -> MessageSort.parse("popular"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("неизвестная сортировка сообщений");
        assertThatThrownBy(() -> MessageSort.parse("oldest"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private List<MessageResponse> thread(MessageSort sort) {
        return discussionService.thread(members.get(0).getId(), proposalId, sort).messages();
    }

    /**
     * Отодвигает сообщение в прошлое на {@code hours} часов.
     *
     * <p>Через SQL, а не через домен: {@code created_at} неизменяем после
     * создания, и это правильно — иначе окно ожидания можно было бы обнулить
     * правкой сущности.
     */
    private void ageMessage(UUID messageId, int hours) {
        jdbcTemplate.update(
                "update message set created_at = created_at - interval '1 hour' * ? where id = ?::uuid",
                hours, messageId.toString());
    }

    private List<MessageResponse> post(User author, String body) {
        return post(author, body, null);
    }

    private List<MessageResponse> post(User author, String body, UUID parentId) {
        return discussionService.post(author.getId(), proposalId,
                new PostMessageRequest(body, parentId == null ? null : parentId.toString()))
                .messages();
    }

    /**
     * Идентификатор только что написанного сообщения.
     *
     * <p>Ищем по тексту, а не берём первый элемент: порядок в ветке —
     * «По делу», и только что написанное сообщение не обязано оказаться
     * первым. Текст в каждом тесте уникален.
     */
    private UUID postId(User author, String body) {
        post(author, body);
        return find(body);
    }

    private UUID replyId(User author, String body, UUID parentId) {
        post(author, body, parentId);
        return find(body);
    }

    private UUID find(String body) {
        return flatten(thread(MessageSort.NEW)).stream()
                .filter(message -> message.body().equals(body))
                .findFirst()
                .orElseThrow(() -> new AssertionError("сообщение не найдено: " + body))
                .id();
    }

    private List<MessageResponse> flatten(List<MessageResponse> thread) {
        List<MessageResponse> all = new java.util.ArrayList<>();
        for (MessageResponse message : thread) {
            all.add(message);
            all.addAll(flatten(message.replies()));
        }
        return all;
    }

    private List<MessageResponse> react(User member, UUID messageId, RelevanceMark mark) {
        return discussionService.react(member.getId(), messageId, mark).messages();
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return userRepository.save(user);
    }

    private void cleanDatabase() {
        messageRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
