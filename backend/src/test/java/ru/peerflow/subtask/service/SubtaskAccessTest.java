package ru.peerflow.subtask.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.service.NotLeaderException;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.subtask.domain.Subtask;
import ru.peerflow.task.domain.Task;

/**
 * Кто ведёт подзадачу ({@code BR-SUB-2}, {@code BR-SUB-3}, {@code BR-SUB-4}).
 *
 * <p>Четыре случая из {@code design.md} (решение 3): явный исполнитель, пустой
 * исполнитель, лидер задачи и посторонний. Проверяется само правило, без базы:
 * мандат подаётся аргументом, а репозиторий нужен только ради перегрузок без
 * аргумента.
 */
class SubtaskAccessTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    private final Community community = Community.create("Маяк");

    private final User leader = member("leader", "Лидер");

    private final User executor = member("executor", "Исполнитель");

    private final User stranger = member("stranger", "Посторонний");

    private final Task task = task();

    private final SubtaskAccess access =
            new SubtaskAccess(mock(LeaderMandateRepository.class));

    @Test
    @DisplayName("Явный исполнитель ведёт, даже если он не лидер (BR-SUB-2)")
    void explicitExecutorLeads() {
        Subtask subtask = subtask(executor);
        LeaderMandate mandate = mandate(leader);

        assertThat(access.isExecutor(subtask, executor, mandate)).isTrue();
        assertThat(access.isLead(subtask, executor, mandate)).isTrue();
        assertThat(access.isLead(subtask, leader, mandate))
                .as("лидер задачи тоже ведёт подзадачу")
                .isTrue();
        assertThat(access.isExecutor(subtask, leader, mandate))
                .as("но исполнителем он не становится")
                .isFalse();
    }

    @Test
    @DisplayName("Пустой исполнитель — исполняет действующий лидер (BR-SUB-3)")
    void emptyExecutorIsLeader() {
        Subtask subtask = subtask(null);

        assertThat(access.isExecutor(subtask, leader, mandate(leader))).isTrue();
        assertThat(access.isLead(subtask, leader, mandate(leader))).isTrue();
        assertThat(access.isExecutor(subtask, stranger, mandate(leader))).isFalse();
    }

    @Test
    @DisplayName("Смена лидера меняет исполняющего, но не явного исполнителя (BR-SUB-3)")
    void leaderChangeMovesEmptyExecutorOnly() {
        Subtask empty = subtask(null);
        Subtask explicit = subtask(executor);
        LeaderMandate next = mandate(stranger);

        assertThat(access.isExecutor(empty, leader, next))
                .as("прежний лидер прав на подзадачу без исполнителя не имеет")
                .isFalse();
        assertThat(access.isExecutor(empty, stranger, next))
                .as("исполнять начинает новый лидер")
                .isTrue();
        assertThat(access.isExecutor(explicit, executor, next))
                .as("явно назначенного смена лидера не трогает")
                .isTrue();
    }

    @Test
    @DisplayName("Без мандата и без исполнителя вести некому (BR-SUB-3)")
    void leaderlessAndUnassignedHasNoExecutor() {
        Subtask subtask = subtask(null);

        assertThat(access.currentExecutor(subtask, null)).isEmpty();
        assertThat(access.isExecutor(subtask, stranger, null)).isFalse();
        assertThat(access.isLead(subtask, stranger, null)).isFalse();
    }

    @Test
    @DisplayName("Посторонний член не ведёт подзадачу (BR-SUB-4)")
    void strangerDoesNotLead() {
        Subtask subtask = subtask(executor);

        assertThat(access.isLead(subtask, stranger, mandate(leader))).isFalse();
        assertThatThrownBy(() -> access.requireLead(subtask, stranger, mandate(leader)))
                .as("причина отказа — не «лидер ли это», а «ведущий ли это»")
                .isInstanceOf(NotLeaderException.class);
    }

    @Test
    @DisplayName("Закрытие и смена исполнителя — только у лидера задачи (BR-SUB-2, BR-SUB-5)")
    void onlyTaskLeaderManages() {
        Subtask subtask = subtask(executor);

        assertThat(access.isTaskLeader(leader, mandate(leader))).isTrue();
        assertThat(access.isTaskLeader(executor, mandate(leader)))
                .as("исполнитель не распоряжается подзадачей")
                .isFalse();
        assertThatThrownBy(() -> access.requireTaskLeader(task, executor))
                .isInstanceOf(NotLeaderException.class);
        assertThatThrownBy(() -> access.requireExecutor(subtask, leader, mandate(leader)))
                .as("заявляет готовность исполнитель, а не лидер задачи")
                .isInstanceOf(NotLeaderException.class);
    }

    private Subtask subtask(User executor) {
        return Subtask.create(task, null, "Петли", "Двадцать штук", executor, NOW);
    }

    private LeaderMandate mandate(User who) {
        LeaderMandate mandate = LeaderMandate.grant(task, who, 1000L, NOW);
        ReflectionTestUtils.setField(mandate, "id", UUID.randomUUID());
        return mandate;
    }

    private Task task() {
        Proposal proposal = Proposal.create(leader, community, "Дверь", "Описание", 4500L, NOW);
        proposal.accept(NOW);
        return Task.create(proposal, NOW);
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        // Идентификатор в жизни выдаёт база; правилу доступа он нужен, чтобы
        // отличать людей друг от друга, а `null == null` не считался совпадением.
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        return user;
    }
}
