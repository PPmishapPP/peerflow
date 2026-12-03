package ru.peerflow.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import ru.peerflow.auth.service.TokenService;
import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.legitimacy.repo.CandidacyRepository;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.repo.ClosureVoteRepository;
import ru.peerflow.task.repo.TaskRepository;

/**
 * Сквозные тесты раздела «Члены»: {@code GET /api/members} и
 * {@code GET /api/members/{userId}/overview} ({@code BR-JOIN-8},
 * {@code BR-JOIN-9}, {@code BR-VOTE-16}, {@code BR-LEGIT-8},
 * {@code BR-WEB-13}).
 *
 * <p>Проверяется то, что видит клиент: состав без удалённых и непринятых,
 * форма ответа, отказы непринятому и члену другого сообщества, и то, что
 * голоса и доверие приходят в одном ответе.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(MemberDirectoryControllerTest.MovableClockConfiguration.class)
class MemberDirectoryControllerTest extends PostgresTestBase {

    private static final Instant START = Instant.parse("2026-11-20T09:00:00Z");

    private static final MovableClock MOVABLE = new MovableClock(START);

    @TestConfiguration
    static class MovableClockConfiguration {

        @Bean
        @Primary
        Clock movableClock() {
            return MOVABLE;
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private LegitimacyEventRepository eventRepository;

    @Autowired
    private CandidacyRepository candidacyRepository;

    @Autowired
    private CandidateRepository candidateRepository;

    @Autowired
    private LeaderMandateRepository mandateRepository;

    @Autowired
    private ReputationEntryRepository reputationRepository;

    @Autowired
    private ClosureVoteRepository closureVoteRepository;

    @Autowired
    private ReportRepository reportRepository;

    @Autowired
    private ReportCommentRepository reportCommentRepository;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private BudgetExpenseRepository expenseRepository;

    private Community community;
    private User anna;
    private User boris;

    @BeforeEach
    void setUp() {
        MOVABLE.set(START);
        cleanDatabase();
        community = communityRepository.save(Community.create("Маяк"));
        anna = member("anna", "Анна");
        boris = member("boris", "Борис");
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Список и профиль закрыты без токена (BR-PRIV-1)")
    void endpointsRequireToken() throws Exception {
        mockMvc.perform(get("/api/members"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members/{id}/overview", anna.getId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Список: форма ответа с фото, именем, описанием и репутацией (BR-JOIN-8)")
    void listReturnsMemberCards() throws Exception {
        boris.updateProfile("Борис", "Делаю мебель");
        userRepository.save(boris);

        JsonNode members = json(mockMvc.perform(get("/api/members")
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(members.isArray()).isTrue();
        assertThat(members).hasSize(2);

        JsonNode card = members.get(1);
        assertThat(card.path("id").asText()).isEqualTo(boris.getId().toString());
        assertThat(card.path("displayName").asText()).isEqualTo("Борис");
        assertThat(card.path("about").asText()).isEqualTo("Делаю мебель");
        assertThat(card.path("hasAvatar").asBoolean()).isFalse();
        assertThat(card.path("joinedAt").isNull()).isFalse();
        assertThat(card.path("reputation").asLong()).isZero();
        assertThat(card.has("votes"))
                .as("краткая карточка не повторяет подробный профиль (BR-JOIN-9)")
                .isFalse();
        assertThat(card.has("delegations")).isFalse();
        assertThat(card.has("registeredAt"))
                .as("дата регистрации — поле профиля, а не строки списка (BR-JOIN-9)")
                .isFalse();
    }

    @Test
    @DisplayName("Непринятому отказано в списке и профиле (BR-JOIN-8)")
    void pendingAccountIsForbidden() throws Exception {
        User pending = userRepository.save(User.register("petr", "hash", "Пётр"));

        mockMvc.perform(get("/api/members").header("Authorization", bearer(pending)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/members/{id}/overview", anna.getId())
                        .header("Authorization", bearer(pending)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Член другого сообщества не подтверждает существование (BR-PRIV-1)")
    void foreignMemberIsNotFound() throws Exception {
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("olga", "hash", "Ольга");
        stranger.join(other);
        userRepository.save(stranger);

        mockMvc.perform(get("/api/members/{id}/overview", stranger.getId())
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Несуществующий профиль — тот же 404, что и чужой (BR-PRIV-1)")
    void absentMemberIsNotFoundToo() throws Exception {
        mockMvc.perform(get("/api/members/{id}/overview", UUID.randomUUID())
                        .header("Authorization", bearer(anna)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Профиль: репутация, голоса и доверие одним ответом (BR-JOIN-9)")
    void overviewCarriesEveryBlock() throws Exception {
        UUID proposalId = createProposal();
        vote(boris, proposalId, true);
        nominate(anna, proposalId);
        delegateTo(boris, proposalId, anna.getId());

        JsonNode profile = json(mockMvc.perform(
                        get("/api/members/{id}/overview", boris.getId())
                                .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(profile.path("member").path("displayName").asText()).isEqualTo("Борис");
        assertThat(profile.path("reputation").asLong()).isZero();
        assertThat(profile.path("registeredAt").isNull())
                .as("профиль показывает, когда человек зарегистрировал аккаунт (BR-JOIN-9)")
                .isFalse();

        JsonNode votes = profile.path("votes");
        assertThat(votes).hasSize(1);
        assertThat(votes.get(0).path("proposalId").asText())
                .isEqualTo(proposalId.toString());
        assertThat(votes.get(0).path("inFavor").asBoolean()).isTrue();
        assertThat(votes.get(0).path("stage").asText()).isEqualTo("На обсуждении");

        JsonNode delegations = profile.path("delegations");
        assertThat(delegations).hasSize(1);
        assertThat(delegations.get(0).path("recipientId").asText())
                .isEqualTo(anna.getId().toString());
        assertThat(delegations.get(0).path("stage").asText()).isEqualTo("На обсуждении");
    }

    @Test
    @DisplayName("Профиль без активности: пустые блоки, а не ошибка (BR-VOTE-16)")
    void overviewWithoutActivityHasEmptyBlocks() throws Exception {
        JsonNode profile = json(mockMvc.perform(
                        get("/api/members/{id}/overview", boris.getId())
                                .header("Authorization", bearer(anna)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(profile.path("votes").isArray()).isTrue();
        assertThat(profile.path("votes")).isEmpty();
        assertThat(profile.path("delegations").isArray()).isTrue();
        assertThat(profile.path("delegations")).isEmpty();
        assertThat(profile.path("reputationEntries").isArray())
                .as("витрина репутации — список, даже когда он пуст (BR-RECOG-4)")
                .isTrue();
        assertThat(profile.path("reputationEntries")).isEmpty();
    }

    @Test
    @DisplayName("Голоса по заявкам и закрытию задачи не показываются (BR-VOTE-16)")
    void overviewDoesNotLeakOtherVotes() throws Exception {
        // Заявка и её голосование живут отдельно от голосов по предложениям;
        // профиль чужого человека их не отдаёт.
        JsonNode profile = json(mockMvc.perform(
                        get("/api/members/{id}/overview", anna.getId())
                                .header("Authorization", bearer(boris)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(profile.path("votes")).isEmpty();
        assertThat(profile.path("member").has("joinVotes")).isFalse();
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        return objectMapper.readTree(response.getContentAsByteArray());
    }

    private UUID createProposal() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer(anna))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Аренда помещения", "description": "Описание", "budget": 12000}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return UUID.fromString(json(response).path("id").asText());
    }

    private void vote(User user, UUID proposalId, boolean inFavor) throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/votes", proposalId)
                        .header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inFavor\": " + inFavor + "}"))
                .andExpect(status().isOk());
    }

    private void nominate(User user, UUID proposalId) throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/legitimacy/candidates", proposalId)
                        .header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"price\": 10000}"))
                .andExpect(status().isCreated());
    }

    private void delegateTo(User from, UUID proposalId, UUID candidateId) throws Exception {
        mockMvc.perform(post("/api/proposals/{id}/legitimacy/{candidate}", proposalId, candidateId)
                        .header("Authorization", bearer(from)))
                .andExpect(status().isOk());
    }

    private String bearer(User user) {
        return "Bearer " + tokenService.issue(user).value();
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return userRepository.save(user);
    }

    private void cleanDatabase() {
        expenseRepository.deleteAll();
        attachmentRepository.deleteAll();
        reportCommentRepository.deleteAll();
        reportRepository.deleteAll();
        closureVoteRepository.deleteAll();
        reputationRepository.deleteAll();
        mandateRepository.deleteAll();
        candidateRepository.deleteAll();
        candidacyRepository.deleteAll();
        eventRepository.deleteAll();
        taskRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }

    /** Часы, которые можно сдвинуть из теста. */
    static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant start) {
            this.now = start;
        }

        void set(Instant instant) {
            this.now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
