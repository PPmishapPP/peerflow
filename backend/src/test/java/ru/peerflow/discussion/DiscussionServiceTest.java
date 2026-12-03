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

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.discussion.repo.MessageRepository;
import ru.peerflow.discussion.service.DiscussionService;
import ru.peerflow.discussion.service.MessageNotFoundException;
import ru.peerflow.discussion.web.dto.MessageResponse;
import ru.peerflow.discussion.web.dto.PostMessageRequest;
import ru.peerflow.discussion.web.dto.ThreadResponse;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalNotFoundException;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.repo.TaskRepository;

/**
 * Сообщения, ответы и метки «по делу» ({@code BR-DISC-1}–{@code BR-DISC-3},
 * {@code BR-REL-1}, {@code BR-VOTE-6}, {@code BR-PRIV-1}).
 *
 * <p>Ранжирование проверяется отдельно — в {@link MessageRankingTest}: это
 * другое правило, и смешивать его с «написать и ответить» значило бы, что
 * падение одного теста не говорит, что именно сломалось.
 *
 * <p>Сообщество намеренно небольшое: предложение остаётся «на обсуждении»,
 * пока его никто не поддержал, — иначе голосование закрылось бы досрочно и
 * предложение уехало бы в секцию «В работе».
 */
@SpringBootTest
class DiscussionServiceTest extends PostgresTestBase {

    @Autowired
    private DiscussionService discussionService;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private org.springframework.transaction.support.TransactionTemplate transactionTemplate;

    private Community community;
    private User anna;
    private User boris;
    private User vera;
    private UUID proposalId;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        community = communityRepository.save(Community.create("Маяк"));
        anna = member("anna", "Анна");
        boris = member("boris", "Борис");
        vera = member("vera", "Вера");
        proposalId = proposalService.create(anna.getId(),
                new CreateProposalRequest("Закупить проектор", "Описание", 35000L)).id();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Сообщение появляется в ветке обсуждения (BR-DISC-1)")
    void postsMessage() {
        List<MessageResponse> thread = post(anna, "Предлагаю взять в аренду");

        assertThat(thread).hasSize(1);
        MessageResponse message = thread.get(0);
        assertThat(message.body()).isEqualTo("Предлагаю взять в аренду");
        assertThat(message.authorName()).isEqualTo("Анна");
        assertThat(message.up()).isZero();
        assertThat(message.down()).isZero();
        assertThat(message.myMark()).isNull();
        assertThat(message.replies()).isEmpty();
        assertThat(message.waitingForReview())
                .as("только что созданное и неоценённое ждёт оценки")
                .isTrue();
    }

    @Test
    @DisplayName("Ответ вкладывается в своё сообщение (BR-DISC-3)")
    void repliesAreNested() {
        UUID rootId = post(anna, "Аренда").get(0).id();

        List<MessageResponse> thread = post(boris, "А почему не покупка?", rootId);

        assertThat(thread).hasSize(1);
        assertThat(thread.get(0).replies()).hasSize(1);
        assertThat(thread.get(0).replies().get(0).body()).isEqualTo("А почему не покупка?");
        assertThat(thread.get(0).replies().get(0).authorName()).isEqualTo("Борис");
    }

    @Test
    @DisplayName("Ветка второго уровня тоже вкладывается (BR-DISC-6)")
    void nestedRepliesKeepTheirLevel() {
        UUID rootId = post(anna, "Аренда").get(0).id();
        UUID firstReplyId = post(boris, "Покупка выгоднее", rootId).get(0).replies().get(0).id();

        // Третий уровень пишет автор корня (BR-DISC-9), поэтому отвечает Анна.
        List<MessageResponse> thread = post(anna, "Считали амортизацию?", firstReplyId);

        MessageResponse reply = thread.get(0).replies().get(0);
        assertThat(reply.replies()).hasSize(1);
        assertThat(reply.replies().get(0).body()).isEqualTo("Считали амортизацию?");
    }

    @Test
    @DisplayName("В ответе приходят глубина и признак ответа (BR-DISC-9)")
    void responseCarriesDepthAndReplyPermission() {
        UUID rootId = post(anna, "Он итак красивый").get(0).id();
        UUID secondId = post(boris, "Нет, не красивый", rootId).get(0)
                .replies().get(0).id();
        post(anna, "А я говорю — красивый", secondId);

        MessageResponse root = discussionService.thread(vera.getId(), proposalId)
                .messages().get(0);
        MessageResponse second = root.replies().get(0);
        MessageResponse third = second.replies().get(0);

        assertThat(root.depth()).isEqualTo(1);
        assertThat(second.depth()).isEqualTo(2);
        assertThat(third.depth()).isEqualTo(3);
    }

    @Test
    @DisplayName("Третий уровень продолжает только автор корня (BR-DISC-9)")
    void thirdLevelIsAllowedOnlyForRootAuthor() {
        UUID rootId = post(anna, "Он итак красивый").get(0).id();
        UUID secondId = post(boris, "Нет, не красивый", rootId).get(0)
                .replies().get(0).id();

        assertThat(discussionService.thread(anna.getId(), proposalId)
                .messages().get(0).replies().get(0).canReply())
                .as("автор корня пишет уточнение")
                .isTrue();
        assertThat(discussionService.thread(vera.getId(), proposalId)
                .messages().get(0).replies().get(0).canReply())
                .as("на втором уровне третий уровень чужому недоступен")
                .isFalse();
        assertThatThrownBy(() -> post(vera, "Ещё довод", secondId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("только автор первого сообщения");
    }

    @Test
    @DisplayName("Четвёртый уровень не создаётся и на сервисе (BR-DISC-9)")
    void rejectsFourthLevelInService() {
        UUID rootId = post(anna, "Корень").get(0).id();
        UUID secondId = post(boris, "Ответ", rootId).get(0).replies().get(0).id();
        UUID thirdId = post(anna, "Уточнение", secondId).get(0)
                .replies().get(0).replies().get(0).id();

        assertThatThrownBy(() -> post(anna, "Ещё", thirdId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("не глубже");
    }

    @Test
    @DisplayName("В решённом предложении ответить нельзя никому (BR-LIFE-2, BR-DISC-9)")
    void decidedProposalHasNoReplyAtAll() {
        UUID rootId = post(anna, "Корень").get(0).id();
        decide();

        MessageResponse root = discussionService.thread(vera.getId(), proposalId)
                .messages().get(0);

        assertThat(root.canReply())
                .as("кнопки ответа в архиве нет ни у кого")
                .isFalse();
    }

    @Test
    @DisplayName("Пустое сообщение отклоняется (BR-DISC-1: это аргумент)")
    void rejectsBlankMessage() {
        assertThatThrownBy(() -> post(anna, "   "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("пустым");
    }

    @Test
    @DisplayName("Сообщение обрезается по краям")
    void trimsBody() {
        List<MessageResponse> thread = post(anna, "  Аренда  ");

        assertThat(thread.get(0).body()).isEqualTo("Аренда");
    }

    @Test
    @DisplayName("Метка «вверх» считается в счётчиках (BR-REL-1)")
    void markIsCounted() {
        UUID messageId = post(anna, "Аренда").get(0).id();

        List<MessageResponse> thread = react(boris, messageId, RelevanceMark.UP);

        assertThat(thread.get(0).up()).isEqualTo(1);
        assertThat(thread.get(0).down()).isZero();
        assertThat(thread.get(0).relevance()).isEqualTo(1);
    }

    @Test
    @DisplayName("У человека одна метка: повторное нажатие меняет её, а не добавляет (BR-REL-1)")
    void markIsSinglePerMember() {
        UUID messageId = post(anna, "Аренда").get(0).id();

        react(boris, messageId, RelevanceMark.UP);
        List<MessageResponse> thread = react(boris, messageId, RelevanceMark.DOWN);

        assertThat(thread.get(0).up())
                .as("старая метка сменилась, а не осталась рядом")
                .isZero();
        assertThat(thread.get(0).down()).isEqualTo(1);
    }

    @Test
    @DisplayName("Повторная та же метка не создаёт дубль")
    void repeatedSameMarkIsIdempotent() {
        UUID messageId = post(anna, "Аренда").get(0).id();

        react(boris, messageId, RelevanceMark.UP);
        react(boris, messageId, RelevanceMark.UP);
        List<MessageResponse> thread = react(boris, messageId, RelevanceMark.UP);

        assertThat(thread.get(0).up()).isEqualTo(1);
        assertThat(reactionRows(messageId))
                .as("в базе одна строка метки, а не три")
                .hasSize(1);
    }

    @Test
    @DisplayName("Своя метка видна человеку, чужая — нет (BR-REL-1)")
    void showsOwnMarkOnly() {
        UUID messageId = post(anna, "Аренда").get(0).id();
        react(boris, messageId, RelevanceMark.DOWN);

        List<MessageResponse> seenByBoris =
                discussionService.thread(boris.getId(), proposalId).messages();
        List<MessageResponse> seenByVera =
                discussionService.thread(vera.getId(), proposalId).messages();

        assertThat(seenByBoris.get(0).myMark()).isEqualTo(RelevanceMark.DOWN);
        assertThat(seenByVera.get(0).myMark())
                .as("чужая метка не должна выглядеть своей")
                .isNull();
    }

    @Test
    @DisplayName("Метки разных людей складываются (BR-REL-2)")
    void marksOfDifferentMembersAddUp() {
        UUID messageId = post(anna, "Аренда").get(0).id();

        react(boris, messageId, RelevanceMark.UP);
        List<MessageResponse> thread = react(vera, messageId, RelevanceMark.UP);

        assertThat(thread.get(0).up()).isEqualTo(2);
        assertThat(thread.get(0).relevance()).isEqualTo(2);
    }

    @Test
    @DisplayName("Своё сообщение оценивать нельзя (BR-REL-1)")
    void authorCannotMarkOwnMessage() {
        UUID messageId = post(anna, "Аренда").get(0).id();

        assertThatThrownBy(() -> react(anna, messageId, RelevanceMark.UP))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("своё сообщение");
        assertThat(discussionService.thread(vera.getId(), proposalId).messages().get(0).up())
                .as("значимость не изменилась")
                .isZero();
    }

    @Test
    @DisplayName("Своё сообщение помечено недоступным для метки (BR-REL-1)")
    void ownMessageHasNoMarkButtons() {
        post(anna, "Аренда");

        assertThat(discussionService.thread(anna.getId(), proposalId).messages().get(0).canMark())
                .as("клиент рисует кнопки недоступными, а не ловит отказ после нажатия")
                .isFalse();
        assertThat(discussionService.thread(boris.getId(), proposalId).messages().get(0).canMark())
                .isTrue();
    }

    @Test
    @DisplayName("Писать может только член сообщества (BR-PRIV-1)")
    void rejectsMessageFromNonMember() {
        User outsider = userRepository.save(User.register("petr", "hash", "Пётр"));

        assertThatThrownBy(() -> post(outsider, "Я мимо проходил"))
                .isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    @DisplayName("Чужое предложение и его обсуждение не видны (BR-PRIV-1)")
    void hidesDiscussionOfOtherCommunity() {
        post(anna, "Аренда");

        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);

        assertThatThrownBy(() -> discussionService.thread(stranger.getId(), proposalId))
                .isInstanceOf(ProposalNotFoundException.class);
    }

    @Test
    @DisplayName("Ответ на сообщение из другого предложения отклоняется (BR-DISC-3)")
    void rejectsReplyToForeignMessage() {
        UUID otherProposal = proposalService.create(boris.getId(),
                new CreateProposalRequest("Другое", "Описание", 1000L)).id();
        UUID foreignMessageId = postIn(vera, otherProposal, "Чужое обсуждение")
                .messages().get(0).id();

        assertThatThrownBy(() -> post(anna, "Ответ не туда", foreignMessageId))
                .as("ветка не должна уезжать в чужую задачу")
                .isInstanceOf(MessageNotFoundException.class);
    }

    @Test
    @DisplayName("Метка на несуществующее сообщение — 404-исключение")
    void rejectsMarkOnUnknownMessage() {
        assertThatThrownBy(() -> react(anna, UUID.randomUUID(), RelevanceMark.UP))
                .isInstanceOf(MessageNotFoundException.class);
    }

    @Test
    @DisplayName("После решения обсуждение только читается (BR-LIFE-2)")
    void decidedProposalIsReadOnly() {
        post(anna, "Аренда");
        decide();

        assertThatThrownBy(() -> post(anna, "Ещё довод"))
                .as("новое сообщение в принятом предложении не принимается")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("обсуждение закрыто");
        assertThat(discussionService.thread(boris.getId(), proposalId).messages())
                .as("прочитать обсуждение по-прежнему можно")
                .hasSize(1);
    }

    @Test
    @DisplayName("В решённом предложении метки не ставятся (BR-LIFE-2)")
    void decidedProposalRejectsMarks() {
        UUID messageId = post(anna, "Аренда").get(0).id();
        decide();

        assertThatThrownBy(() -> react(boris, messageId, RelevanceMark.UP))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("обсуждение закрыто");
        assertThat(discussionService.thread(vera.getId(), proposalId).messages().get(0).up())
                .as("значимость не изменилась")
                .isZero();
    }

    @Test
    @DisplayName("Порядок в ветке — по «По делу»: неоценённое сверху")
    void ordersThreadByRelevance() {
        post(anna, "Первое");
        post(boris, "Второе");

        List<MessageResponse> thread =
                discussionService.thread(vera.getId(), proposalId).messages();

        assertThat(thread).extracting(MessageResponse::body)
                .as("блок ожидания читается как очередь: раньше созданное выше")
                .containsExactly("Первое", "Второе");
    }

    @Test
    @DisplayName("В ответе нет счётчика скрытых: скрывать больше нечего (BR-REL-1)")
    void threadHasNoHiddenCount() {
        post(anna, "Единственное сообщение");

        ThreadResponse thread = discussionService.thread(vera.getId(), proposalId);

        assertThat(thread.messages()).hasSize(1);
        assertThat(ThreadResponse.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("messages");
    }

    private List<MessageResponse> post(User author, String body) {
        return post(author, body, null);
    }

    private List<MessageResponse> post(User author, String body, UUID parentId) {
        return postIn(author, proposalId,
                body, parentId == null ? null : parentId.toString()).messages();
    }

    private ThreadResponse postIn(User author, UUID targetProposalId, String body) {
        return postIn(author, targetProposalId, body, null);
    }

    private ThreadResponse postIn(User author, UUID targetProposalId,
                                  String body, String parentId) {
        return discussionService.post(author.getId(), targetProposalId,
                new PostMessageRequest(body, parentId));
    }

    /**
     * Строки метки сообщения — отдельным запросом.
     *
     * <p>Читаем в своей транзакции, а не через {@code getReactions()}: после
     * выхода из сервиса коллекция уже отсоединена, и её размер нельзя получить
     * без ленивой загрузки. Число строк — то, что действительно проверяем.
     */
    private List<UUID> reactionRows(UUID messageId) {
        return transactionTemplate.execute(status -> messageRepository.findById(messageId)
                .orElseThrow()
                .getReactions()
                .stream()
                .map(reaction -> reaction.getId())
                .toList());
    }

    private List<MessageResponse> react(User member, UUID messageId, RelevanceMark mark) {
        return discussionService.react(member.getId(), messageId, mark).messages();
    }

    /**
     * Проводит предложение в работу: два голоса «за» из трёх дают досрочное
     * решение ({@code BR-LIFE-4}). Вместе с решением создаётся задача.
     */
    private void decide() {
        proposalService.vote(anna.getId(), proposalId, true);
        proposalService.vote(boris.getId(), proposalId, true);
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return userRepository.save(user);
    }

    private void cleanDatabase() {
        messageRepository.deleteAll();
        taskRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
