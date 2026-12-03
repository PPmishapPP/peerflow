package ru.peerflow.discussion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.discussion.domain.Message;
import ru.peerflow.proposal.domain.Proposal;

/**
 * Глубина ветки обсуждения ({@code BR-DISC-9}) без базы данных.
 *
 * <p>Правило трёх уровней проверяется на домене, а не через сервис: так оно
 * остаётся проверяемым без транзакции и не тонет в подготовке сообщества. Сценарии
 * сервиса и API проверяются отдельно — здесь только «кто родитель, то и глубина».
 */
class MessageDepthTest {

    private static final Instant NOW = Instant.parse("2026-12-03T12:00:00Z");

    private Community community;
    private Proposal proposal;
    private User boris;
    private User vera;

    @BeforeEach
    void setUp() {
        community = Community.create("Маяк");
        boris = member("boris", "Борис");
        vera = member("vera", "Вера");
        proposal = Proposal.create(boris, community, "Покрасить потолок",
                "Чтобы было красиво", 10_000L, NOW);
    }

    @Test
    @DisplayName("Глубина считается от корня: 1, 2, 3 (BR-DISC-9)")
    void depthCountsFromRoot() {
        Message first = Message.create(proposal, boris, null, "Он итак красивый", NOW);
        Message second = Message.create(proposal, vera, first, "Нет, не красивый", NOW);
        Message third = Message.create(proposal, boris, second, "А я говорю — красивый", NOW);

        assertThat(first.depth()).isEqualTo(1);
        assertThat(second.depth()).isEqualTo(2);
        assertThat(third.depth()).isEqualTo(3);
    }

    @Test
    @DisplayName("Корень ветки находится с любого уровня (BR-DISC-9)")
    void rootIsFoundFromAnyDepth() {
        Message first = Message.create(proposal, boris, null, "Корень", NOW);
        Message second = Message.create(proposal, vera, first, "Ответ", NOW);
        Message third = Message.create(proposal, boris, second, "Уточнение", NOW);

        assertThat(first.root()).isSameAs(first);
        assertThat(second.root()).isSameAs(first);
        assertThat(third.root()).isSameAs(first);
    }

    @Test
    @DisplayName("Второй уровень пишет любой член (BR-DISC-9)")
    void anyMemberWritesSecondLevel() {
        Message first = Message.create(proposal, boris, null, "Корень", NOW);

        Message second = Message.create(proposal, vera, first, "Ответ", NOW);

        assertThat(second.depth()).isEqualTo(2);
        assertThat(second.root().getAuthor()).isEqualTo(boris);
    }

    @Test
    @DisplayName("Третий уровень пишет автор корня, а не автор ответа (BR-DISC-9)")
    void onlyRootAuthorWritesThirdLevel() {
        Message first = Message.create(proposal, boris, null, "Корень", NOW);
        Message second = Message.create(proposal, vera, first, "Ответ", NOW);

        Message third = Message.create(proposal, boris, second, "Уточнение", NOW);

        assertThat(third.depth()).isEqualTo(3);
    }

    @Test
    @DisplayName("Третий уровень не от автора корня отклоняется (BR-DISC-9)")
    void rejectsThirdLevelFromOtherMember() {
        Message first = Message.create(proposal, boris, null, "Корень", NOW);
        Message second = Message.create(proposal, vera, first, "Ответ", NOW);

        assertThatThrownBy(() -> Message.create(proposal, vera, second, "Ещё довод", NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("только автор первого сообщения");
    }

    @Test
    @DisplayName("Четвёртый уровень не создаётся (BR-DISC-9)")
    void rejectsFourthLevel() {
        Message first = Message.create(proposal, boris, null, "Корень", NOW);
        Message second = Message.create(proposal, vera, first, "Ответ", NOW);
        Message third = Message.create(proposal, boris, second, "Уточнение", NOW);

        assertThatThrownBy(() -> Message.create(proposal, boris, third, "Ещё", NOW))
                .as("даже автор корня не продолжает ветку глубже третьего уровня")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("не глубже");
    }

    @Test
    @DisplayName("Признак ответа: уровни 1–2 любому, уровень 3 — автору корня (BR-DISC-9)")
    void replyPermissionFollowsDepth() {
        Message first = Message.create(proposal, boris, null, "Корень", NOW);
        Message second = Message.create(proposal, vera, first, "Ответ", NOW);
        Message third = Message.create(proposal, boris, second, "Уточнение", NOW);

        assertThat(first.canBeRepliedBy(vera))
                .as("на корень отвечает любой член")
                .isTrue();
        assertThat(second.canBeRepliedBy(vera))
                .as("на втором уровне отвечает только автор корня")
                .isFalse();
        assertThat(second.canBeRepliedBy(boris))
                .as("автор корня продолжает ветку третьим уровнем")
                .isTrue();
        assertThat(third.canBeRepliedBy(boris))
                .as("третий уровень — конец ветки")
                .isFalse();
    }

    @Test
    @DisplayName("Ответ в чужое предложение отклоняется (BR-DISC-3)")
    void rejectsReplyToOtherProposal() {
        Proposal other = Proposal.create(vera, community, "Другое", "Описание", 1_000L, NOW);
        Message foreign = Message.create(other, vera, null, "Чужое", NOW);

        assertThatThrownBy(() -> Message.create(proposal, boris, foreign, "Ответ", NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("тому же предложению");
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return user;
    }
}
