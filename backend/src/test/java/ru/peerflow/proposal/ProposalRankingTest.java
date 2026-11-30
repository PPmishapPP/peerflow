package ru.peerflow.proposal;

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
import ru.peerflow.discussion.web.dto.PostMessageRequest;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.service.ProposalSort;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.proposal.web.dto.ProposalResponse;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.service.TaskSort;
import ru.peerflow.task.web.dto.TaskResponse;

/**
 * Значимость предложений и сортировки списка ({@code BR-RANK-4}–
 * {@code BR-RANK-6}, {@code BR-REL-2}, {@code BR-REL-3}).
 *
 * <p>Главное, что здесь защищается, — предложение поднимают только явные метки
 * «по делу». Ни число участников, ни объём обсуждения, ни перевес голосов
 * «делаем / не делаем» на порядок не влияют: иначе активность поднимала бы
 * задачу сама по себе ({@code BR-RANK-6}).
 *
 * <p>Сообщество намеренно большое (десять человек): при малом сообществе
 * голосование закрывалось бы досрочно прямо в тесте, и предложение уезжало бы
 * в секцию «В работе», где сортировку уже не проверить.
 */
@SpringBootTest
class ProposalRankingTest extends PostgresTestBase {

    private static final int MEMBERS = 10;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private DiscussionService discussionService;

    @Autowired
    private LegitimacyService legitimacyService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Community community;
    private User anna;
    private User boris;
    private User vera;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        community = communityRepository.save(Community.create("Маяк"));
        for (int i = 0; i < MEMBERS; i++) {
            User member = member("member" + i, "Участник " + i);
            if (i == 0) {
                anna = member;
            } else if (i == 1) {
                boris = member;
            } else if (i == 2) {
                vera = member;
            }
        }
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Значимость предложения — это «вверх» минус «вниз» (BR-REL-2)")
    void relevanceIsUpMinusDown() {
        ProposalResponse proposal = create(anna, "Вода", 2000);

        mark(boris, proposal.id(), RelevanceMark.UP);
        mark(vera, proposal.id(), RelevanceMark.UP);
        ProposalResponse afterDown = mark(fourthMember(), proposal.id(), RelevanceMark.DOWN);

        assertThat(afterDown.up()).isEqualTo(2);
        assertThat(afterDown.down()).isEqualTo(1);
        assertThat(afterDown.relevance()).isEqualTo(1);
    }

    @Test
    @DisplayName("Голоса «делаем / не делаем» значимость не меняют (BR-RANK-6)")
    void votesDoNotAffectRelevance() {
        ProposalResponse proposal = create(anna, "Вода", 2000);

        vote(boris, proposal.id(), true);
        vote(vera, proposal.id(), true);

        ProposalResponse loaded = proposalService.get(anna.getId(), proposal.id());

        assertThat(loaded.votesFor()).isEqualTo(2);
        assertThat(loaded.up()).isZero();
        assertThat(loaded.down()).isZero();
        assertThat(loaded.relevance())
                .as("поднимают метки, а не голоса")
                .isZero();
        assertThat(loaded.waitingForReview())
                .as("меток не было — предложение всё ещё ждёт оценки")
                .isTrue();
    }

    @Test
    @DisplayName("Автор — участник, но участники порядок не задают (BR-RANK-6)")
    void participantsStayReferenceOnly() {
        ProposalResponse quiet = create(anna, "Тихое", 2000);
        ProposalResponse discussed = create(vera, "Обсуждаемое", 2000);

        discussionService.post(anna.getId(), discussed.id(),
                new PostMessageRequest("Первый аргумент", null));
        discussionService.post(boris.getId(), discussed.id(),
                new PostMessageRequest("Второй аргумент", null));

        ProposalResponse loaded = proposalService.get(anna.getId(), discussed.id());
        assertThat(loaded.participants())
                .as("участники остаются справкой о задаче")
                .isEqualTo(3);

        List<ProposalResponse> discussing =
                proposalService.list(anna.getId(), ProposalSort.RELEVANT, TaskSort.PRICE).proposals();

        assertThat(discussing).extracting(ProposalResponse::id)
                .as("объём обсуждения не поднимает: оба ждут оценки, порядок по дате")
                .containsExactly(quiet.id(), discussed.id());
    }

    @Test
    @DisplayName("Неоценённое предложение выше оценённого (BR-REL-3)")
    void unratedGoesAboveRated() {
        ProposalResponse supported = createWithDistinctTime(anna, "Поддержанное");
        mark(boris, supported.id(), RelevanceMark.UP);
        ProposalResponse fresh = createWithDistinctTime(vera, "Свежее без меток");

        List<ProposalResponse> discussing =
                proposalService.list(anna.getId(), ProposalSort.RELEVANT, TaskSort.PRICE).proposals();

        assertThat(discussing).extracting(ProposalResponse::id)
                .as("очередь внимания выше витрины оценённых")
                .containsExactly(fresh.id(), supported.id());
    }

    @Test
    @DisplayName("После окна неоценённое уходит в общий порядок со значимостью 0 (BR-REL-3)")
    void expiredWindowLeavesWaitingBlock() {
        ProposalResponse stale = create(anna, "Давно неоценённое", 2000);
        ageProposal(stale.id(), 6);
        // Спорное: метки есть, перевес ноль. Оно оценено, но значимость та же.
        ProposalResponse neutral = createWithDistinctTime(vera, "Спорное с нулём");
        mark(boris, neutral.id(), RelevanceMark.UP);
        mark(fourthMember(), neutral.id(), RelevanceMark.DOWN);

        ProposalResponse loaded = proposalService.get(anna.getId(), stale.id());
        assertThat(loaded.waitingForReview())
                .as("окно в пять часов истекло — блок ожидания закрыт")
                .isFalse();
        assertThat(loaded.relevance()).isZero();

        List<ProposalResponse> discussing =
                proposalService.list(anna.getId(), ProposalSort.RELEVANT, TaskSort.PRICE).proposals();

        assertThat(discussing).extracting(ProposalResponse::id)
                .as("оба вне блока ожидания, значимость 0 — порядок решает дата создания")
                .containsExactly(stale.id(), neutral.id());
    }

    @Test
    @DisplayName("После окна неоценённое стоит ниже оценённого «вверх» (BR-REL-3)")
    void expiredWindowDoesNotFloatAboveRated() {
        ProposalResponse stale = create(anna, "Давно неоценённое", 2000);
        ageProposal(stale.id(), 6);
        ProposalResponse supported = createWithDistinctTime(vera, "Поддержанное");
        mark(boris, supported.id(), RelevanceMark.UP);

        List<ProposalResponse> discussing =
                proposalService.list(anna.getId(), ProposalSort.RELEVANT, TaskSort.PRICE).proposals();

        assertThat(discussing).extracting(ProposalResponse::id)
                .as("истёкшее окно не даёт второго шанса всплыть без меток")
                .containsExactly(supported.id(), stale.id());
    }

    @Test
    @DisplayName("Спорное +1/−1 считается оценённым (BR-REL-2)")
    void zeroScoreIsNotWaiting() {
        ProposalResponse neutral = create(anna, "Спорное", 2000);
        mark(boris, neutral.id(), RelevanceMark.UP);
        mark(vera, neutral.id(), RelevanceMark.DOWN);

        ProposalResponse loaded = proposalService.get(anna.getId(), neutral.id());

        assertThat(loaded.relevance()).isZero();
        assertThat(loaded.waitingForReview()).isFalse();
    }

    @Test
    @DisplayName("Сортировка «По делу»: «вверх» поднимает выше «вниз» (BR-RANK-6)")
    void relevantSortPutsUpMarkedFirst() {
        ProposalResponse supported = create(anna, "Аренда помещения", 12000);
        ProposalResponse noise = create(vera, "Борьба с 5G", 3000);

        mark(boris, supported.id(), RelevanceMark.UP);
        mark(fourthMember(), noise.id(), RelevanceMark.DOWN);

        List<ProposalResponse> discussing =
                proposalService.list(anna.getId(), ProposalSort.RELEVANT, TaskSort.PRICE).proposals();

        assertThat(discussing).extracting(ProposalResponse::id)
                .containsExactly(supported.id(), noise.id());
    }

    @Test
    @DisplayName("При равной значимости выше созданное раньше (BR-REL-3)")
    void equalScoreBreaksByEarlierDate() {
        ProposalResponse first = createWithDistinctTime(anna, "Раннее");
        ProposalResponse second = createWithDistinctTime(vera, "Позднее");

        mark(boris, first.id(), RelevanceMark.UP);
        mark(fourthMember(), second.id(), RelevanceMark.UP);

        List<ProposalResponse> discussing =
                proposalService.list(anna.getId(), ProposalSort.RELEVANT, TaskSort.PRICE).proposals();

        assertThat(discussing).extracting(ProposalResponse::id)
                .containsExactly(first.id(), second.id());
    }

    @Test
    @DisplayName("Сортировка по бюджету: больше бюджет — выше (BR-RANK-4)")
    void sortsByBudgetDescending() {
        create(anna, "Дешёвое", 1000);
        create(anna, "Дорогое", 50000);
        create(anna, "Среднее", 7000);

        assertThat(proposalService.list(anna.getId(), ProposalSort.BUDGET, TaskSort.PRICE).proposals())
                .extracting(ProposalResponse::title)
                .containsExactly("Дорогое", "Среднее", "Дешёвое");
    }

    @Test
    @DisplayName("Сортировка по новизне: свежее сверху (BR-RANK-4)")
    void sortsByNewest() {
        createWithDistinctTime(anna, "Первое");
        createWithDistinctTime(anna, "Второе");
        createWithDistinctTime(anna, "Третье");

        assertThat(proposalService.list(anna.getId(), ProposalSort.NEW, TaskSort.PRICE).proposals())
                .extracting(ProposalResponse::title)
                .containsExactly("Третье", "Второе", "Первое");
    }

    @Test
    @DisplayName("Задачи сортируются по цене лидера, задачи без лидера — в конце (BR-RANK-4)")
    void sortsTasksByLeaderPrice() {
        UUID cheap = accept("Дешёвая", 3000, "member3", 2000);
        UUID pricey = accept("Дорогая", 9000, "member4", 8000);
        UUID leaderless = accept("Без лидера", 5000, null, 0);

        List<TaskResponse> tasks = proposalService.list(
                anna.getId(), ProposalSort.NEW, TaskSort.PRICE).tasks();

        assertThat(tasks).extracting(TaskResponse::proposalId)
                .as("метки предложения на порядок задач не переносятся (BR-RANK-6)")
                .containsExactly(pricey, cheap, leaderless);
        assertThat(tasks).extracting(TaskResponse::taskBudget)
                .as("задача без лидера идёт последней: цены у неё нет")
                .containsExactly(8000L, 2000L, null);
    }

    @Test
    @DisplayName("Задачи по новизне: свежее сверху, цена роли не играет (BR-RANK-4)")
    void sortsTasksByNewest() {
        UUID first = accept("Первая", 3000, "member3", 3000);
        UUID second = accept("Вторая", 9000, "member4", 9000);

        List<TaskResponse> tasks = proposalService.list(
                anna.getId(), ProposalSort.NEW, TaskSort.NEW).tasks();

        assertThat(tasks).extracting(TaskResponse::proposalId)
                .containsExactly(second, first);
    }

    @Test
    @DisplayName("Сортировка по умолчанию — «По делу» (BR-RANK-4)")
    void defaultSortIsRelevant() {
        assertThat(ProposalSort.parse(null)).isEqualTo(ProposalSort.RELEVANT);
        assertThat(ProposalSort.parse("  ")).isEqualTo(ProposalSort.RELEVANT);
        assertThat(ProposalSort.parse("relevant")).isEqualTo(ProposalSort.RELEVANT);
        assertThat(ProposalSort.parse("budget")).isEqualTo(ProposalSort.BUDGET);
        assertThat(ProposalSort.parse("new")).isEqualTo(ProposalSort.NEW);
    }

    @Test
    @DisplayName("Прежнее «popular» — ошибка клиента, а не молчаливая подмена (BR-RANK-4)")
    void rejectsUnknownSort() {
        assertThatThrownBy(() -> ProposalSort.parse("popular"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("неизвестная сортировка");
        assertThatThrownBy(() -> ProposalSort.parse("cheapest"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Своё предложение оценивать нельзя (BR-REL-1)")
    void authorCannotMarkOwnProposal() {
        ProposalResponse proposal = create(anna, "Вода", 2000);

        assertThatThrownBy(() -> mark(anna, proposal.id(), RelevanceMark.UP))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("своё предложение");
        assertThat(proposalService.get(anna.getId(), proposal.id()).up())
                .as("значимость не изменилась")
                .isZero();
    }

    @Test
    @DisplayName("Своё предложение помечено недоступным для метки (BR-REL-1)")
    void ownProposalHasNoMarkButtons() {
        ProposalResponse proposal = create(anna, "Вода", 2000);

        assertThat(proposalService.get(anna.getId(), proposal.id()).canMark()).isFalse();
        assertThat(proposalService.get(boris.getId(), proposal.id()).canMark()).isTrue();
    }

    @Test
    @DisplayName("Одна метка на человека: повторное нажатие меняет её (BR-REL-1)")
    void markIsSinglePerMember() {
        ProposalResponse proposal = create(anna, "Вода", 2000);

        mark(boris, proposal.id(), RelevanceMark.UP);
        ProposalResponse after = mark(boris, proposal.id(), RelevanceMark.DOWN);

        assertThat(after.up()).isZero();
        assertThat(after.down()).isEqualTo(1);
        assertThat(proposalReactions(proposal.id()))
                .as("в базе одна строка метки, а не две")
                .hasSize(1);
    }

    private ProposalResponse create(User author, String title, long budget) {
        return proposalService.create(
                author.getId(),
                new CreateProposalRequest(title, "Описание предложения", budget));
    }

    /**
     * Создаёт задачу: предложение принимается досрочно, лидер выбирается до
     * голосования — как в жизни ({@code BR-LEADER-1}).
     *
     * @param title       тема
     * @param budget      потолок бюджета
     * @param leaderLogin логин кандидата; {@code null} — задача без лидера
     * @param price       цена кандидата
     * @return идентификатор предложения, по которому создана задача
     */
    private UUID accept(String title, long budget, String leaderLogin, long price) {
        sleepBriefly();
        ProposalResponse proposal = create(anna, title, budget);
        if (leaderLogin != null) {
            User candidate = userRepository.findByLogin(leaderLogin).orElseThrow();
            legitimacyService.nominate(candidate.getId(), proposal.id(), price);
            legitimacyService.delegate(anna.getId(), proposal.id(), candidate.getId());
            legitimacyService.delegate(boris.getId(), proposal.id(), candidate.getId());
        }
        vote(anna, proposal.id(), true);
        vote(boris, proposal.id(), true);
        vote(vera, proposal.id(), true);
        return proposal.id();
    }

    /**
     * Четвёртый участник — для случаев, где Анна, Борис и Вера уже заняты
     * другой ролью в сценарии.
     */
    private User fourthMember() {
        return userRepository.findByLogin("member3").orElseThrow();
    }

    /**
     * Создаёт предложение, гарантируя ему более позднее время создания.
     *
     * <p>Без паузы два предложения могут получить одинаковый
     * {@code created_at} (PostgreSQL хранит время с точностью до микросекунды),
     * и тогда «свежее сверху» нечем проверить: порядок стал бы произвольным.
     */
    private ProposalResponse createWithDistinctTime(User author, String title) {
        sleepBriefly();
        return create(author, title, 1000);
    }

    private void sleepBriefly() {
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("тест прерван", e);
        }
    }

    /**
     * Отодвигает предложение в прошлое, чтобы окно ожидания истекло.
     *
     * <p>Через SQL: {@code created_at} неизменяем после создания, и это
     * правильно — иначе окно можно было бы обнулить правкой сущности.
     */
    private void ageProposal(UUID proposalId, int hours) {
        jdbcTemplate.update(
                "update proposal set created_at = created_at - interval '1 hour' * ? where id = ?::uuid",
                hours, proposalId.toString());
    }

    private List<UUID> proposalReactions(UUID proposalId) {
        return jdbcTemplate.queryForList(
                "select id from proposal_reaction where proposal_id = ?::uuid",
                UUID.class, proposalId.toString());
    }

    private ProposalResponse mark(User member, UUID proposalId, RelevanceMark kind) {
        return proposalService.react(member.getId(), proposalId, kind);
    }

    private void vote(User member, UUID proposalId, boolean inFavor) {
        proposalService.vote(member.getId(), proposalId, inFavor);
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
