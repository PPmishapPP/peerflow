package ru.peerflow.subtask.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.task.domain.Task;

/**
 * Переходы подзадачи как доменного правила ({@code BR-SUB-1}, {@code BR-SUB-2},
 * {@code BR-SUB-3}, {@code BR-SUB-5}).
 *
 * <p>Тесты сервиса проверяют сценарий целиком, но не различают, где именно
 * сработал запрет. Здесь переходы вызываются на агрегате: «заявить можно только
 * из работы», «закрыть можно только заявленную», «возврат снимает заявку» — это
 * свойства самой подзадачи, и они не должны зависеть от того, какой сервис их
 * вызвал.
 */
class SubtaskTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    private final Community community = Community.create("Маяк");

    private final User author = member("anna", "Анна");

    private final Task task = task("Дверь", 4500);

    @Test
    @DisplayName("Подзадача создаётся в работе и обрезает поля (BR-SUB-1)")
    void createsInWorkAndTrims() {
        Subtask subtask = Subtask.create(
                task, null, "  Купить петли  ", "  Двадцать штук  ", null, NOW);

        assertThat(subtask.getStage()).isEqualTo(SubtaskStage.IN_WORK);
        assertThat(subtask.getTitle()).isEqualTo("Купить петли");
        assertThat(subtask.getDescription()).isEqualTo("Двадцать штук");
        assertThat(subtask.getCreatedAt()).isEqualTo(NOW);
        assertThat(subtask.getClaimedAt()).isNull();
        assertThat(subtask.getClosedAt()).isNull();
    }

    @Test
    @DisplayName("Пустые заголовок и описание не создают подзадачу (BR-SUB-1)")
    void rejectsBlankFields() {
        assertThatThrownBy(() -> Subtask.create(task, null, "  ", "Описание", null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("заголовок");
        assertThatThrownBy(() -> Subtask.create(task, null, "Заголовок", "  ", null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("описание");
    }

    @Test
    @DisplayName("Родитель обязан быть в той же задаче (BR-SUB-1)")
    void rejectsParentFromAnotherTask() {
        Subtask foreign = Subtask.create(
                task("Окно", 3000), null, "Чужая", "Описание", null, NOW);

        assertThatThrownBy(() -> Subtask.create(
                task, foreign, "Своя", "Описание", null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("той же задаче");
    }

    @Test
    @DisplayName("Заявление переводит работу в проверку и запоминает момент (BR-SUB-5)")
    void claimMovesToReview() {
        Subtask subtask = subtask();

        subtask.claim(NOW.plusSeconds(60));

        assertThat(subtask.getStage()).isEqualTo(SubtaskStage.ON_REVIEW);
        assertThat(subtask.getClaimedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    @DisplayName("Повторное заявление на проверке отклоняется (BR-SUB-5)")
    void claimOnReviewIsRejected() {
        Subtask subtask = subtask();
        subtask.claim(NOW);

        assertThatThrownBy(() -> subtask.claim(NOW.plusSeconds(60)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("только у подзадачи в работе");
        assertThat(subtask.getClaimedAt())
                .as("второе заявление не переписало первое")
                .isEqualTo(NOW);
    }

    @Test
    @DisplayName("Заявление у закрытой подзадачи отклоняется (BR-SUB-5)")
    void claimOnClosedIsRejected() {
        Subtask subtask = subtask();
        subtask.claim(NOW);
        subtask.confirmClose(NOW.plusSeconds(60));

        assertThatThrownBy(() -> subtask.claim(NOW.plusSeconds(120)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Закрытие возможно только у заявленной подзадачи (BR-SUB-5)")
    void closesOnlyClaimed() {
        Subtask subtask = subtask();

        assertThatThrownBy(() -> subtask.confirmClose(NOW))
                .as("лидер не закрывает незаявленную работу")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("только подзадачу на проверке");

        subtask.claim(NOW);
        subtask.confirmClose(NOW.plusSeconds(60));

        assertThat(subtask.getStage()).isEqualTo(SubtaskStage.CLOSED);
        assertThat(subtask.getClosedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    @DisplayName("Возврат в работу снимает заявку, и заявить можно снова (BR-SUB-5)")
    void returnToWorkClearsClaim() {
        Subtask subtask = subtask();
        subtask.claim(NOW);
        subtask.returnToWork(NOW.plusSeconds(60));

        assertThat(subtask.getStage()).isEqualTo(SubtaskStage.IN_WORK);
        assertThat(subtask.getClaimedAt()).isNull();

        subtask.claim(NOW.plusSeconds(120));
        assertThat(subtask.getStage()).isEqualTo(SubtaskStage.ON_REVIEW);
    }

    @Test
    @DisplayName("Возврат в работу возможен только с проверки (BR-SUB-5)")
    void returnRequiresReview() {
        Subtask subtask = subtask();

        assertThatThrownBy(() -> subtask.returnToWork(NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("только подзадачу на проверке");
    }

    @Test
    @DisplayName("Пустой исполнитель значит «следует за лидером» (BR-SUB-2, BR-SUB-3)")
    void emptyExecutorMeansFollowLeader() {
        Subtask subtask = subtask();

        assertThat(subtask.executor()).isEmpty();
        assertThat(subtask.getExecutor()).isNull();

        User boris = member("boris", "Борис");
        subtask.assignExecutor(boris);
        assertThat(subtask.executor()).contains(boris);

        subtask.assignExecutor(null);
        assertThat(subtask.executor())
                .as("снятие возвращает подзадачу лидеру задачи")
                .isEqualTo(Optional.empty());
    }

    private Subtask subtask() {
        return Subtask.create(task, null, "Купить петли", "Двадцать штук", null, NOW);
    }

    private Task task(String title, long budget) {
        return Task.create(accepted(title, budget), NOW);
    }

    private Proposal accepted(String title, long budget) {
        Proposal proposal = Proposal.create(author, community, title, "Описание", budget, NOW);
        proposal.accept(NOW);
        return proposal;
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return user;
    }
}
