package ru.peerflow.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import ru.peerflow.community.service.MemberDirectoryService;
import ru.peerflow.community.service.MemberNotFoundException;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.community.web.dto.MemberProfileResponse;
import ru.peerflow.community.web.dto.MemberSummaryResponse;
import ru.peerflow.legitimacy.repo.CandidacyRepository;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.recognition.domain.RecognitionGift;
import ru.peerflow.recognition.domain.RecognitionSubject;
import ru.peerflow.recognition.domain.RecognitionSubjectKind;
import ru.peerflow.recognition.repo.RecognitionGiftRepository;
import ru.peerflow.reputation.domain.ReputationEntry;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.repo.TaskRepository;

/**
 * Список членов и чужой профиль ({@code BR-JOIN-8}, {@code BR-JOIN-9},
 * {@code BR-VOTE-16}, {@code BR-LEGIT-8}).
 *
 * <p>Здесь защищается главное обещание раздела: состав сообщества виден только
 * его действующим членам, удалённые и непринятые в него не попадают, а профиль
 * человека из другого сообщества не подтверждает даже своё существование
 * ({@code BR-PRIV-1}).
 */
@SpringBootTest
class MemberDirectoryServiceTest extends PostgresTestBase {

    @Autowired
    private MemberDirectoryService directoryService;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private LegitimacyService legitimacyService;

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
    private ReputationEntryRepository reputationRepository;

    @Autowired
    private RecognitionGiftRepository giftRepository;

    private Community community;
    private User anna;
    private User boris;

    @BeforeEach
    void setUp() {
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
    @DisplayName("Список: только действующие члены своего сообщества (BR-JOIN-8)")
    void listsOnlyActiveMembersOfOwnCommunity() {
        boris.updateProfile("Борис", "Делаю мебель");
        userRepository.save(boris);

        User pending = userRepository.save(User.register("petr", "hash", "Пётр"));

        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("olga", "hash", "Ольга");
        stranger.join(other);
        userRepository.save(stranger);

        List<MemberSummaryResponse> members = directoryService.members(anna.getId());

        assertThat(members).extracting(MemberSummaryResponse::displayName)
                .as("непринятый и человек из другого сообщества в состав не входят")
                .containsExactly("Анна", "Борис");
        assertThat(members).extracting(MemberSummaryResponse::id)
                .doesNotContain(pending.getId(), stranger.getId());

        MemberSummaryResponse second = members.get(1);
        assertThat(second.about()).isEqualTo("Делаю мебель");
        assertThat(second.joinedAt()).as("дата вступления приходит с сервера").isNotNull();
        assertThat(second.reputation()).isZero();
    }

    @Test
    @DisplayName("Список: сообщество из одного человека не выглядит пустым (BR-JOIN-8)")
    void singleMemberCommunityShowsItself() {
        // Второго члена убираем: интересен состав из одного человека.
        userRepository.delete(boris);

        assertThat(directoryService.members(anna.getId()))
                .hasSize(1)
                .allSatisfy(member -> assertThat(member.id()).isEqualTo(anna.getId()));
    }

    @Test
    @DisplayName("Список: репутация считается сервером и приходит готовой (BR-WEB-5)")
    void listCarriesServerReputation() {
        Task task = closedTask();
        given(boris, task, 7);

        assertThat(directoryService.members(anna.getId()))
                .filteredOn(member -> member.id().equals(boris.getId()))
                .singleElement()
                .extracting(MemberSummaryResponse::reputation)
                .isEqualTo(7L);
    }

    @Test
    @DisplayName("Профиль: записи репутации объясняют сумму (BR-RECOG-4)")
    void overviewCarriesReputationEntries() {
        Task task = closedTask();
        given(boris, task, 7);

        MemberProfileResponse profile = directoryService.overview(anna.getId(), boris.getId());

        assertThat(profile.reputationEntries()).hasSize(1);
        var entry = profile.reputationEntries().get(0);
        assertThat(entry.points()).isEqualTo(7);
        assertThat(entry.fromId())
                .as("в чужом профиле видно, кто признал")
                .isEqualTo(anna.getId());
        assertThat(entry.subject().title())
                .as("запись называет работу, за которую признали")
                .isEqualTo("Аренда помещения");
        assertThat(profile.reputation())
                .as("сумма — сводка тех же записей")
                .isEqualTo(entry.points());
    }

    @Test
    @DisplayName("Профиль: пустая витрина объясняется, а не ломается (BR-RECOG-4)")
    void overviewWithEmptyShowcase() {
        MemberProfileResponse profile = directoryService.overview(anna.getId(), boris.getId());

        assertThat(profile.reputationEntries()).isNotNull().isEmpty();
        assertThat(profile.reputation()).isZero();
    }

    @Test
    @DisplayName("Профиль: карточка, репутация, голоса и доверие одним ответом (BR-JOIN-9)")
    void overviewCarriesAllBlocks() {
        UUID proposalId = proposalService.create(anna.getId(),
                new CreateProposalRequest("Аренда помещения", "Описание", 12000L)).id();
        proposalService.vote(boris.getId(), proposalId, true);
        legitimacyService.delegate(boris.getId(), proposalId, anna.getId());

        MemberProfileResponse profile = directoryService.overview(anna.getId(), boris.getId());

        assertThat(profile.member().id()).isEqualTo(boris.getId());
        assertThat(profile.member().displayName()).isEqualTo("Борис");
        assertThat(profile.reputation()).isZero();
        assertThat(profile.member().reputation())
                .as("карточка и блок репутации не расходятся — один момент времени")
                .isEqualTo(profile.reputation());
        assertThat(profile.votes()).hasSize(1);
        assertThat(profile.votes().get(0).inFavor()).isTrue();
        assertThat(profile.delegations()).hasSize(1);
        assertThat(profile.delegations().get(0).recipientId()).isEqualTo(anna.getId());
    }

    @Test
    @DisplayName("Профиль: дата регистрации аккаунта отдельно от даты вступления (BR-JOIN-9)")
    void overviewCarriesRegistrationDate() {
        MemberProfileResponse profile = directoryService.overview(anna.getId(), boris.getId());

        // Postgres хранит микросекунды и округляет их, а `Instant` до
        // перезагрузки — нано. Сверяем с точностью до микросекунды, а не на
        // равенство: иначе тест падал бы от одного наносекундного разряда.
        assertThat(profile.registeredAt())
                .as("дата регистрации — сохранённый момент, его считает сервер")
                .isCloseTo(boris.getCreatedAt(),
                        within(1, ChronoUnit.MICROS));
    }

    @Test
    @DisplayName("Список: дата регистрации остаётся в профиле, а не в строке (BR-JOIN-9)")
    void listDoesNotCarryRegistrationDate() {
        assertThat(directoryService.members(anna.getId()))
                .filteredOn(member -> member.id().equals(boris.getId()))
                .singleElement()
                .satisfies(member -> assertThat(member.joinedAt())
                        .as("в строке есть только дата вступления")
                        .isNotNull());
    }

    @Test
    @DisplayName("Профиль: без активности блоки пустые, а не ошибочные (BR-VOTE-16)")
    void overviewWithoutActivityIsEmptyNotBroken() {
        MemberProfileResponse profile = directoryService.overview(anna.getId(), boris.getId());

        assertThat(profile.votes()).isNotNull().isEmpty();
        assertThat(profile.delegations()).isNotNull().isEmpty();
        assertThat(profile.reputation()).isZero();
    }

    @Test
    @DisplayName("Непринятому отказано и в списке, и в профиле (BR-JOIN-8)")
    void rejectsPendingAccount() {
        User pending = userRepository.save(User.register("petr", "hash", "Пётр"));

        assertThatThrownBy(() -> directoryService.members(pending.getId()))
                .isInstanceOf(MembershipRequiredException.class);
        assertThatThrownBy(() -> directoryService.overview(pending.getId(), anna.getId()))
                .isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    @DisplayName("Член другого сообщества не подтверждает существование (BR-PRIV-1)")
    void rejectsMemberOfOtherCommunity() {
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("olga", "hash", "Ольга");
        stranger.join(other);
        userRepository.save(stranger);

        assertThatThrownBy(() -> directoryService.overview(anna.getId(), stranger.getId()))
                .isInstanceOf(MemberNotFoundException.class);
        assertThat(directoryService.members(stranger.getId()))
                .as("член другого сообщества видит своё сообщество, а не наше")
                .extracting(MemberSummaryResponse::id)
                .containsExactly(stranger.getId());
    }

    @Test
    @DisplayName("Удалённый аккаунт из профиля пропадает (BR-JOIN-8, BR-PRIV-2)")
    void deletedMemberIsNotVisible() {
        boris.markDeleted();
        userRepository.save(boris);

        assertThatThrownBy(() -> directoryService.overview(anna.getId(), boris.getId()))
                .isInstanceOf(MemberNotFoundException.class);
        assertThat(directoryService.members(anna.getId()))
                .extracting(MemberSummaryResponse::id)
                .doesNotContain(boris.getId());
    }

    /** Задача по принятому предложению — нужна, чтобы начислить репутацию. */
    private Task closedTask() {
        UUID proposalId = proposalService.create(anna.getId(),
                new CreateProposalRequest("Аренда помещения", "Описание", 12000L)).id();
        proposalService.vote(anna.getId(), proposalId, true);
        proposalService.vote(boris.getId(), proposalId, true);
        return taskRepository.findByProposalId(proposalId).orElseThrow();
    }

    /**
     * Начисляет репутацию признанием — единственным источником
     * ({@code BR-REP-1}).
     *
     * <p>Журнал репутации только дописывается, поэтому запись создаётся через
     * тот же путь, что и в жизни: жест, затем строка журнала.
     */
    private void given(User to, Task task, long points) {
        Instant now = Instant.now();
        RecognitionGift gift = giftRepository.save(RecognitionGift.create(
                anna, to, new RecognitionSubject(RecognitionSubjectKind.TASK, task.getId()),
                points, now));
        reputationRepository.save(ReputationEntry.forRecognition(to, gift, now));
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return userRepository.save(user);
    }

    private void cleanDatabase() {
        reputationRepository.deleteAll();
        giftRepository.deleteAll();
        candidateRepository.deleteAll();
        candidacyRepository.deleteAll();
        eventRepository.deleteAll();
        taskRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
