package ru.peerflow.proposal.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;

/**
 * Опрос как мнение, а не голос — правила, которые видно без базы
 * ({@code BR-POLL-1}–{@code BR-POLL-5}).
 *
 * <p>Здесь проверяется состав опроса и отказы: без вопроса, с одним вариантом,
 * с лишним вариантом, с повтором ключа, из чужого сообщества или после решения.
 * Ответы, подсчёт итогов и разделение шкал живут в
 * {@link ru.peerflow.proposal.ProposalPollTest}: там нужны настоящие
 * идентификаторы вариантов, а они появляются только после сохранения.
 */
class ProposalPollRulesTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    private final Community community = Community.create("Маяк");
    private final User author = member("anna", "Анна");
    private final User boris = member("boris", "Борис");

    @Test
    @DisplayName("Опрос создаётся с вопросом и вариантами по порядку (BR-POLL-2)")
    void createsPollWithOptionsInOrder() {
        Proposal proposal = proposal();

        ProposalPoll poll = proposal.addPoll("coffee", "Какую машину берём?",
                List.of("Weissgauff", "Другая"), NOW);

        assertThat(poll.getPollKey()).isEqualTo("coffee");
        assertThat(poll.getQuestion()).isEqualTo("Какую машину берём?");
        assertThat(poll.getOptions())
                .extracting(ProposalPollOption::getLabel)
                .containsExactly("Weissgauff", "Другая");
        assertThat(poll.getOptions())
                .extracting(ProposalPollOption::getSortOrder)
                .containsExactly(0, 1);
        assertThat(proposal.getPolls()).hasSize(1);
    }

    @Test
    @DisplayName("Опрос без вопроса, с одним вариантом или больше десяти не создаётся (BR-POLL-2)")
    void rejectsInvalidPoll() {
        Proposal proposal = proposal();

        assertThatThrownBy(() -> proposal.addPoll("key", "  ", List.of("а", "б"), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("вопрос");
        assertThatThrownBy(() -> proposal.addPoll("key", "Вопрос?", List.of("один"), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("не меньше 2");
        assertThatThrownBy(() -> proposal.addPoll("key", "Вопрос?",
                List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11"), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("не больше 10");
        assertThatThrownBy(() -> proposal.addPoll("key", "Вопрос?", List.of("а", " "), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("пустым");
        assertThatThrownBy(() -> proposal.addPoll(" ", "Вопрос?", List.of("а", "б"), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ключ");
        assertThat(proposal.getPolls())
                .as("отклонённый опрос не должен остаться в предложении")
                .isEmpty();
    }

    @Test
    @DisplayName("Повторный ключ опроса отклоняется (design.md, решение 4)")
    void rejectsDuplicateKey() {
        Proposal proposal = proposal();
        proposal.addPoll("coffee", "Первый?", List.of("а", "б"), NOW);

        assertThatThrownBy(() -> proposal.addPoll("coffee", "Второй?", List.of("в", "г"), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("уже есть");
        assertThat(proposal.getPolls()).hasSize(1);
    }

    @Test
    @DisplayName("Ответить может только действующий член сообщества (BR-POLL-3, BR-VOTE-1)")
    void onlyActiveMemberCanAnswer() {
        Proposal proposal = proposal();
        ProposalPoll poll = proposal.addPoll("coffee", "Какую?", List.of("A", "B"), NOW);
        UUID anyOption = UUID.randomUUID();

        User applicant = User.register("petr", "hash", "Пётр");
        assertThatThrownBy(() -> poll.answer(applicant, anyOption, NOW))
                .as("непринятый человек не отвечает")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("член сообщества");

        Community other = Community.create("Другой");
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        assertThatThrownBy(() -> poll.answer(stranger, anyOption, NOW))
                .as("член другого сообщества не отвечает")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("член сообщества");
    }

    @Test
    @DisplayName("После решения предложения опрос не принимает ответ (BR-POLL-5)")
    void closedProposalRejectsAnswer() {
        Proposal proposal = proposal();
        ProposalPoll poll = proposal.addPoll("coffee", "Какую?", List.of("A", "B"), NOW);
        proposal.accept(NOW.plusSeconds(3600));

        assertThatThrownBy(() -> poll.answer(boris, UUID.randomUUID(), NOW.plusSeconds(7200)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("обсуждение закрыто");
    }

    @Test
    @DisplayName("Опрос по ключу находится, а чужой ключ — null (BR-POLL-2)")
    void findsPollByKey() {
        Proposal proposal = proposal();
        proposal.addPoll("coffee", "Какую?", List.of("A", "B"), NOW);

        assertThat(proposal.pollOf("coffee")).isNotNull();
        assertThat(proposal.pollOf("fridge")).isNull();
    }

    @Test
    @DisplayName("Ответ на несуществующий опрос отклоняется (BR-POLL-3)")
    void rejectsUnknownPoll() {
        Proposal proposal = proposal();

        assertThatThrownBy(() -> proposal.answerPoll("nope", boris, UUID.randomUUID(), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("нет такого опроса");
    }

    @Test
    @DisplayName("Опросы неизменяемы снаружи (BR-POLL-2)")
    void pollsAreImmutableOutside() {
        Proposal proposal = proposal();
        proposal.addPoll("coffee", "Какую?", List.of("A", "B"), NOW);

        assertThatThrownBy(() -> proposal.getPolls().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private Proposal proposal() {
        return Proposal.create(author, community, "Кофе для гостей", "Описание",
                WorkTerms.oneOff(42_700L), NOW);
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return user;
    }
}
