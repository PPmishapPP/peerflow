package ru.peerflow.proposal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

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
import ru.peerflow.proposal.domain.ProposalPoll;
import ru.peerflow.proposal.domain.ProposalPollOption;
import ru.peerflow.proposal.domain.ProposalStage;
import ru.peerflow.proposal.domain.WorkKind;
import ru.peerflow.proposal.repo.ProposalPollRepository;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalFormatService;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.service.ProposalSort;
import ru.peerflow.proposal.web.dto.CreatePollRequest;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.proposal.web.dto.PollResponse;
import ru.peerflow.proposal.web.dto.ProposalResponse;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.support.PostgresTestBase;

/**
 * Опрос на настоящей базе: ответы, итоги и разделение шкал
 * ({@code BR-POLL-1}–{@code BR-POLL-5}).
 *
 * <p>Идентификатор варианта появляется только после сохранения, поэтому проверки
 * «выбран именно этот вариант» и «вариант чужого опроса отклонён» живут здесь, а
 * не в чистом домене. Главный тест — разделение шкал: ответы в опросе не меняют
 * ни {@code tally()}, ни значимость, ни стадию. Без него правило проживёт до
 * первого рефакторинга, где «раз опросы есть, давайте их учтём».
 */
@SpringBootTest
class ProposalPollTest extends PostgresTestBase {

    private static final Duration RELEVANCE_WINDOW = Duration.ofHours(5);

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private ProposalFormatService formatService;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private ProposalPollRepository pollRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    private Community community;
    private User anna;
    private User boris;
    private User vera;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        community = communityRepository.save(Community.create("Маяк"));
        anna = member("anna", "Анна");
        boris = member("boris", "Борис");
        vera = member("vera", "Вера");
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Первый ответ виден как выбранный, повторный меняет выбор (BR-POLL-3)")
    void answerIsSingleAndChanges() {
        ProposalResponse created = create(anna, poll("coffee", "Какую?", "A", "B"));
        PollResponse poll = created.polls().get(0);
        var first = poll.options().get(0);
        var second = poll.options().get(1);

        PollResponse afterFirst = formatService.answer(
                boris.getId(), created.id(), "coffee", first.id());

        assertThat(afterFirst.myOptionId()).isEqualTo(first.id());
        assertThat(afterFirst.answers()).isEqualTo(1);
        assertThat(afterFirst.options())
                .extracting(PollResponse.Option::votes)
                .containsExactly(1L, 0L);

        PollResponse afterSecond = formatService.answer(
                boris.getId(), created.id(), "coffee", second.id());

        assertThat(afterSecond.myOptionId())
                .as("смена выбора не добавляет второй ответ")
                .isEqualTo(second.id());
        assertThat(afterSecond.answers()).isEqualTo(1);
        assertThat(afterSecond.options())
                .extracting(PollResponse.Option::votes)
                .containsExactly(0L, 1L);
    }

    @Test
    @DisplayName("Итог опроса виден до ответа, а свой выбор отличим (BR-POLL-4)")
    void tallyIsVisibleBeforeAnswering() {
        ProposalResponse created = create(anna, poll("coffee", "Какую?", "A", "B"));
        var first = created.polls().get(0).options().get(0);

        formatService.answer(boris.getId(), created.id(), "coffee", first.id());
        formatService.answer(vera.getId(), created.id(), "coffee", first.id());

        PollResponse poll = proposalService.get(anna.getId(), created.id()).polls().get(0);

        assertThat(poll.answers())
                .as("итог не скрывается до ответа (BR-POLL-4)")
                .isEqualTo(2);
        assertThat(poll.options().get(0).votes()).isEqualTo(2);
        assertThat(poll.myOptionId())
                .as("автор не отвечал — своего выбора нет")
                .isNull();
        assertThat(poll.canAnswer()).isTrue();
    }

    @Test
    @DisplayName("Вариант чужого опроса отклоняется (BR-POLL-3)")
    void rejectsOptionOfAnotherPoll() {
        ProposalResponse created = create(anna,
                poll("coffee", "Какую?", "A", "B"),
                poll("fridge", "Нужен?", "Да", "Нет"));
        var foreignOption = pollOf(created, "fridge").options().get(0).id();

        assertThatThrownBy(() -> formatService.answer(
                boris.getId(), created.id(), "coffee", foreignOption))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Не-член ответить не может (BR-POLL-3)")
    void nonMemberCannotAnswer() {
        ProposalResponse created = create(anna, poll("coffee", "Какую?", "A", "B"));
        var option = created.polls().get(0).options().get(0).id();
        User applicant = userRepository.save(User.register("petr", "hash", "Пётр"));

        assertThatThrownBy(() -> formatService.answer(
                applicant.getId(), created.id(), "coffee", option))
                .isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    @DisplayName("После «делаем» ответить и сменить выбор нельзя, итог читается (BR-POLL-5)")
    void closedProposalKeepsReadOnlyPolls() {
        ProposalResponse created = create(anna, poll("coffee", "Какую?", "A", "B"));
        var option = created.polls().get(0).options().get(0).id();
        formatService.answer(boris.getId(), created.id(), "coffee", option);

        // Досрочка требует минимум два голоса (BR-VOTE-11), поэтому голосуют двое.
        proposalService.vote(anna.getId(), created.id(), true);
        ProposalResponse decided = proposalService.vote(boris.getId(), created.id(), true);

        assertThat(decided.stage())
                .as("сообщество решило — предложение ушло в работу")
                .isEqualTo(ProposalStage.ACCEPTED);
        PollResponse poll = decided.polls().get(0);
        assertThat(poll.canAnswer())
                .as("у решённого предложения формы ответа нет")
                .isFalse();
        assertThat(poll.answers())
                .as("итог не стирается после решения")
                .isEqualTo(1);

        assertThatThrownBy(() -> formatService.answer(
                vera.getId(), created.id(), "coffee", option))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("обсуждение закрыто");
    }

    @Test
    @DisplayName("Ответы в опросе не меняют tally, значимость и стадию (BR-POLL-1, BR-VOTE-6, BR-RANK-6)")
    void pollDoesNotLeakIntoDecisionScales() {
        ProposalResponse created = create(anna, poll("coffee", "Какую?", "A", "B"));
        var option = created.polls().get(0).options().get(0).id();

        var proposal = proposalRepository.findByIdWithVotes(created.id()).orElseThrow();
        long relevanceBefore = proposal.relevance(Instant.now(), RELEVANCE_WINDOW).score();

        formatService.answer(boris.getId(), created.id(), "coffee", option);
        formatService.answer(vera.getId(), created.id(), "coffee", option);

        ProposalResponse read = proposalService.get(anna.getId(), created.id());
        assertThat(read.votesFor())
                .as("опрос — не голос «делаем / не делаем» (BR-VOTE-6)")
                .isZero();
        assertThat(read.votesAgainst()).isZero();
        assertThat(read.stage()).isEqualTo(ProposalStage.DISCUSSION);
        assertThat(read.relevance())
                .as("мнение в опросе не поднимает предложение (BR-RANK-6)")
                .isEqualTo(relevanceBefore);
        assertThat(read.up()).isZero();
        assertThat(read.polls().get(0).answers()).isEqualTo(2);
    }

    @Test
    @DisplayName("Метка поднимает значимость, ответ в опросе — нет (BR-RANK-6)")
    void onlyMarksRaiseRelevance() {
        ProposalResponse created = create(anna, poll("coffee", "Какую?", "A", "B"));
        var option = created.polls().get(0).options().get(0).id();

        long before = proposalService.get(anna.getId(), created.id()).relevance();
        formatService.answer(boris.getId(), created.id(), "coffee", option);
        long afterPoll = proposalService.get(anna.getId(), created.id()).relevance();
        proposalService.react(boris.getId(), created.id(), RelevanceMark.UP);
        long afterMark = proposalService.get(anna.getId(), created.id()).relevance();

        assertThat(afterPoll).isEqualTo(before);
        assertThat(afterMark).isGreaterThan(afterPoll);
    }

    @Test
    @DisplayName("Список не тянет опросы, карточка — тянет (design.md, решение 6)")
    void listDoesNotCarryPolls() {
        ProposalResponse created = create(anna, poll("coffee", "Какую?", "A", "B"));

        ProposalResponse listed = proposalService.list(anna.getId(), ProposalSort.NEW)
                .stream()
                .filter(item -> item.id().equals(created.id()))
                .findFirst()
                .orElseThrow();
        ProposalResponse card = proposalService.get(anna.getId(), created.id());

        assertThat(listed.polls()).isEmpty();
        assertThat(listed.images()).isEmpty();
        assertThat(card.polls()).hasSize(1);
    }

    @Test
    @DisplayName("Опрос хранится с вариантами и отвечает по ключу (BR-POLL-2)")
    void pollIsStoredWithOptions() {
        ProposalResponse created = create(anna, poll("coffee", "Какую?", "A", "B"));

        ProposalPoll stored = pollRepository
                .findByProposalAndKey(created.id(), "coffee")
                .orElseThrow();

        assertThat(stored.getQuestion()).isEqualTo("Какую?");
        assertThat(stored.getOptions())
                .extracting(ProposalPollOption::getLabel)
                .containsExactly("A", "B");
    }

    /**
     * Вносит предложение, в описании которого стоят якоря всех опросов.
     */
    private ProposalResponse create(User author, CreatePollRequest... polls) {
        List<String> anchors = new ArrayList<>();
        for (CreatePollRequest poll : polls) {
            anchors.add("[[poll:" + poll.key() + "]]");
        }
        String description = "Описание предложения\n\n" + String.join("\n\n", anchors);
        return proposalService.create(author.getId(), new CreateProposalRequest(
                WorkKind.ONE_OFF, "Кофе для гостей", description,
                null, null, null, null, null, List.of(polls)));
    }

    private static CreatePollRequest poll(String key, String question, String... options) {
        return new CreatePollRequest(key, question, List.of(options));
    }

    /** Опрос по ключу из ответа: порядок двух опросов одного момента не задан. */
    private static PollResponse pollOf(ProposalResponse proposal, String key) {
        return proposal.polls().stream()
                .filter(poll -> key.equals(poll.key()))
                .findFirst()
                .orElseThrow();
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return userRepository.save(user);
    }

    private void cleanDatabase() {
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
