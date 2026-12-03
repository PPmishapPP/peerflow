package ru.peerflow.task.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.domain.WorkKind;
import ru.peerflow.proposal.domain.WorkTerms;

/**
 * Переходы задачи как доменного правила ({@code BR-TASK-1}–{@code BR-TASK-5}).
 *
 * <p>Тесты сервисов проверяют сценарий целиком, но не различают, где именно
 * сработал запрет. Здесь переходы вызываются на агрегате: «закрыть можно только
 * задачу в работе», «вторая процедура закрытия не запускается», «прошлые голоса
 * не переносятся» — свойства самой задачи, и они не должны зависеть от того,
 * какой сервис их вызвал.
 */
class TaskTest {

    private static final Instant NOW = Instant.parse("2026-11-20T10:00:00Z");

    private final Community community = Community.create("Маяк");

    private final User author = member("anna", "Анна");

    @Test
    @DisplayName("Задача создаётся только по принятому предложению (BR-TASK-1)")
    void createsOnlyFromAcceptedProposal() {
        Proposal discussing = proposal("Вода", 2000);

        assertThatThrownBy(() -> Task.create(discussing, NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("только по принятому");

        assertThat(Task.create(accepted("Вода", 2000), NOW).getStage())
                .isEqualTo(TaskStage.IN_WORK);
    }

    @Test
    @DisplayName("Запуск закрытия: голосование открывается один раз (BR-LIFE-8)")
    void opensClosureOnce() {
        Task task = task("Дверь", 4500);

        task.openClosure(NOW);

        assertThat(task.isClosureOpen()).isTrue();
        assertThat(task.getClosureOpenedAt()).isEqualTo(NOW);
        assertThatThrownBy(() -> task.openClosure(NOW.plusSeconds(60)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("уже запущена");
    }

    @Test
    @DisplayName("«Не выполнено» возвращает задачу в работу без голосов (BR-OVER-9)")
    void cancelClosureKeepsTaskInWork() {
        Task task = task("Дверь", 4500);
        task.openClosure(NOW);
        task.castClosureVote(member("boris", "Борис"), true);

        task.cancelClosure(NOW.plusSeconds(60));

        assertThat(task.getStage()).isEqualTo(TaskStage.IN_WORK);
        assertThat(task.isClosureOpen()).isFalse();
        assertThat(task.getClosureVotes()).isEmpty();
    }

    @Test
    @DisplayName("Закрытие без запущенной процедуры невозможно (BR-LIFE-8, BR-LIFE-9)")
    void closesOnlyAfterProcedureOpened() {
        Task task = task("Дверь", 4500);

        assertThatThrownBy(() -> task.cancelClosure(NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("не идёт");

        task.openClosure(NOW);
        task.close(NOW.plusSeconds(60), TaskEndReason.COMPLETED);

        assertThat(task.getStage()).isEqualTo(TaskStage.CLOSED);
        assertThat(task.getDecidedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(task.isClosureOpen()).isFalse();
    }

    @Test
    @DisplayName("Закрытая задача только читается (BR-TASK-5)")
    void closedTaskIsReadOnly() {
        Task task = task("Дверь", 4500);
        task.openClosure(NOW);
        task.close(NOW, TaskEndReason.COMPLETED);

        assertThatThrownBy(() -> task.openClosure(NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("только задачу в работе");
        assertThatThrownBy(() -> task.castClosureVote(member("boris", "Борис"), true))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> task.requireWorkOpen("писать отчёт"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("писать отчёт");
    }

    @Test
    @DisplayName("Новый запуск закрытия не переносит голоса прошлой попытки (BR-OVER-9)")
    void newClosureStartsFromCleanSlate() {
        Task task = task("Дверь", 4500);
        User boris = member("boris", "Борис");
        task.openClosure(NOW);
        task.castClosureVote(boris, true);
        task.cancelClosure(NOW.plusSeconds(60));

        task.openClosure(NOW.plusSeconds(120));

        assertThat(task.getClosureVotes())
                .as("сообщество отвечает на новый вопрос, а не подтверждает старый")
                .isEmpty();
    }

    @Test
    @DisplayName("Обгон снимает процедуру прежнего лидера (BR-LEADER-9)")
    void abortClosureDropsVotesWithoutDecision() {
        Task task = task("Дверь", 4500);
        task.openClosure(NOW);
        task.castClosureVote(member("boris", "Борис"), true);

        task.abortClosure();

        assertThat(task.isClosureOpen()).isFalse();
        assertThat(task.getClosureVotes()).isEmpty();
        assertThat(task.getStage())
                .as("«вопрос снят» — это не «не выполнено»: задача остаётся в работе")
                .isEqualTo(TaskStage.IN_WORK);
    }

    @Test
    @DisplayName("Бюджет задачи — цена лидера внутри потолка (BR-BUDGET-3, BR-BUDGET-8)")
    void assignsBudgetWithinCeiling() {
        Task task = task("Дверь", 4500);

        task.assignTaskBudget(4000L);
        assertThat(task.getTaskBudget()).isEqualTo(4000L);

        assertThatThrownBy(() -> task.assignTaskBudget(5000L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("больше потолка");
        assertThatThrownBy(() -> task.assignTaskBudget(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("отрицательной");

        task.clearTaskBudget();
        assertThat(task.getTaskBudget())
                .as("пустой бюджет значит «лидера нет», а не «задача ничего не стоит»")
                .isNull();
        assertThat(task.ceiling()).isEqualTo(4500L);
    }

    @Test
    @DisplayName("Цена не названа — бюджет равен потолку (BR-BUDGET-3, BR-BUDGET-12)")
    void absentPriceTakesCeiling() {
        Task task = task("Дверь", 4500);

        task.assignTaskBudget(null);

        assertThat(task.getTaskBudget())
                .as("пустая цена значит «согласен с потолком»")
                .isEqualTo(4500L);

        Task free = task("Вода", null);
        free.assignTaskBudget(null);
        assertThat(free.getTaskBudget())
                .as("без потолка и без цены бюджета нет")
                .isNull();
    }

    @Test
    @DisplayName("Цена ноль — работа бесплатна (BR-BUDGET-12)")
    void zeroPriceMeansFreeWork() {
        Task task = task("Дверь", 4500);

        task.assignTaskBudget(0L);

        assertThat(task.getTaskBudget())
                .as("ноль — осознанный отказ от денег, а не «согласен с потолком»")
                .isNull();
        assertThat(task.ceiling())
                .as("потолок при этом остаётся утверждённым")
                .isEqualTo(4500L);
    }

    @Test
    @DisplayName("Тип и ставка приходят из предложения (BR-TASK-6, BR-WORK-2)")
    void kindAndRateComeFromProposal() {
        Task oneOff = task("Дверь", 4500);
        assertThat(oneOff.kind()).isEqualTo(WorkKind.ONE_OFF);
        assertThat(oneOff.isStanding()).isFalse();
        assertThat(oneOff.rate()).isNull();

        Task standing = Task.create(acceptedStanding(100), NOW);
        assertThat(standing.kind()).isEqualTo(WorkKind.STANDING);
        assertThat(standing.isStanding()).isTrue();
        assertThat(standing.rate()).isEqualTo(100);
        assertThat(standing.ceiling())
                .as("у постоянной работы потолка нет (BR-BUDGET-11)")
                .isNull();
    }

    @Test
    @DisplayName("Месячный бюджет читается только у постоянной работы (BR-BUDGET-13)")
    void monthlyBudgetBelongsToStandingWork() {
        Task standing = Task.create(acceptedStandingWithMonthly(100, 50_000), NOW);
        assertThat(standing.monthlyBudget()).isEqualTo(50_000L);
        assertThat(standing.ceiling()).isNull();

        Task oneOff = task("Дверь", 4500);
        assertThat(oneOff.monthlyBudget()).isNull();
        assertThat(oneOff.ceiling()).isEqualTo(4500L);
    }

    @Test
    @DisplayName("Причина окончания записывается один раз (BR-TASK-7)")
    void endReasonIsWrittenOnce() {
        Task task = task("Дверь", 4500);
        assertThat(task.getEndReason()).isNull();

        task.close(NOW, TaskEndReason.TERMINATED);

        assertThat(task.getEndReason()).isEqualTo(TaskEndReason.TERMINATED);
        assertThatThrownBy(() -> task.close(NOW, TaskEndReason.COMPLETED))
                .as("причина не переписывается задним числом")
                .isInstanceOf(IllegalStateException.class);
        assertThat(task.getEndReason()).isEqualTo(TaskEndReason.TERMINATED);
    }

    @Test
    @DisplayName("Причина окончания обязательна при закрытии (BR-TASK-7)")
    void closingRequiresReason() {
        Task task = task("Дверь", 4500);

        assertThatThrownBy(() -> task.close(NOW, null))
                .isInstanceOf(NullPointerException.class);
        assertThat(task.getStage())
                .as("без причины задача не закрывается")
                .isEqualTo(TaskStage.IN_WORK);
    }

    private Task task(String title, Integer budget) {
        return Task.create(accepted(title, budget), NOW);
    }

    private Proposal accepted(String title, Integer budget) {
        Proposal proposal = proposal(title, budget);
        proposal.accept(NOW);
        return proposal;
    }

    private Proposal acceptedStanding(long rate) {
        Proposal proposal = Proposal.create(author, community, "Уборка", "Описание",
                WorkTerms.standing(rate, "Подметать крыльцо", null), NOW);
        proposal.accept(NOW);
        return proposal;
    }

    private Proposal acceptedStandingWithMonthly(long rate, long monthlyBudget) {
        Proposal proposal = Proposal.create(author, community, "Уборка", "Описание",
                WorkTerms.standing(rate, monthlyBudget, "Подметать крыльцо", null), NOW);
        proposal.accept(NOW);
        return proposal;
    }

    private Proposal proposal(String title, Integer budget) {
        return Proposal.create(author, community, title, "Описание",
                budget == null ? null : budget.longValue(), NOW);
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return user;
    }
}
