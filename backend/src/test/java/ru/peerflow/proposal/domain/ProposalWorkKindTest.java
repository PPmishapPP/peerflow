package ru.peerflow.proposal.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;

/**
 * Вид работы и её стоимость как доменное правило ({@code BR-WORK-1},
 * {@code BR-WORK-2}, {@code BR-BUDGET-2}, {@code BR-BUDGET-11},
 * {@code BR-BUDGET-13}).
 *
 * <p>Комбинации «вид × стоимость» проверяются именно здесь: правило одно на
 * домен и на запрос клиента ({@link WorkTerms}), и если бы каждая проверка жила
 * у своего входа, «постоянная работа с потолком» появилась бы в одном месте и
 * была бы запрещена в другом. Отдельно проверяется главное новой модели —
 * «денег нет» это {@code null}, а не ноль ({@code BR-BUDGET-12}).
 */
class ProposalWorkKindTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    private final Community community = Community.create("Маяк");
    private final User author = member("anna", "Анна");

    @Test
    @DisplayName("Разовая работа знает потолок и не знает ставки (BR-BUDGET-2)")
    void oneOffNeedsCeilingOnly() {
        Proposal proposal = proposal(WorkTerms.oneOff(4500L));

        assertThat(proposal.getKind()).isEqualTo(WorkKind.ONE_OFF);
        assertThat(proposal.isStanding()).isFalse();
        assertThat(proposal.getBudget()).isEqualTo(4500L);
        assertThat(proposal.getMonthlyBudget()).isNull();
        assertThat(proposal.getRate()).isNull();
        assertThat(proposal.getDuties()).isNull();
        assertThat(proposal.getTermEnd()).isNull();
    }

    @Test
    @DisplayName("Разовая работа без потолка создаётся как работа без денег (BR-BUDGET-2, BR-LIFE-1)")
    void oneOffWithoutCeilingIsFreeWork() {
        Proposal proposal = proposal(WorkTerms.oneOff(null));

        assertThat(proposal.getBudget())
                .as("денег нет — это null, а не ноль (BR-BUDGET-12)")
                .isNull();
        assertThat(proposal.getMonthlyBudget()).isNull();
    }

    @Test
    @DisplayName("Нулевой потолок не принимается: ноль — не «без потолка» (BR-BUDGET-2)")
    void zeroCeilingIsRejected() {
        assertThatThrownBy(() -> WorkTerms.oneOff(0L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("потолок бюджета");
    }

    @Test
    @DisplayName("Разовой работе ставка и обязанности не положены (BR-WORK-1)")
    void oneOffRejectsStandingTerms() {
        assertThatThrownBy(() -> new WorkTerms(
                WorkKind.ONE_OFF, 4500L, null, 100L, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ставки");
        assertThatThrownBy(() -> new WorkTerms(
                WorkKind.ONE_OFF, 4500L, null, null, "Подметать", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("обязанностей");
        assertThatThrownBy(() -> new WorkTerms(
                WorkKind.ONE_OFF, 4500L, null, null, null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("срока");
        assertThatThrownBy(() -> new WorkTerms(
                WorkKind.ONE_OFF, 4500L, 5000L, null, null, null))
                .as("месячный бюджет бывает только у постоянной работы")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("месячного бюджета");
    }

    @Test
    @DisplayName("Постоянная работа требует ставки и обязанностей (BR-WORK-1, BR-WORK-2)")
    void standingNeedsRateAndDuties() {
        Proposal proposal = proposal(
                WorkTerms.standing(100L, "Подметать крыльцо", NOW.plusSeconds(86_400)));

        assertThat(proposal.getKind()).isEqualTo(WorkKind.STANDING);
        assertThat(proposal.isStanding()).isTrue();
        assertThat(proposal.getRate()).isEqualTo(100L);
        assertThat(proposal.getDuties()).isEqualTo("Подметать крыльцо");
        assertThat(proposal.getTermEnd()).isEqualTo(NOW.plusSeconds(86_400));
        assertThat(proposal.getBudget())
                .as("у постоянной работы потолка нет (BR-BUDGET-11)")
                .isNull();
        assertThat(proposal.getMonthlyBudget())
                .as("денежный бюджет необязателен (BR-BUDGET-13)")
                .isNull();
    }

    @Test
    @DisplayName("Постоянная работа с месячным бюджетом (BR-BUDGET-13)")
    void standingMayHaveMonthlyBudget() {
        Proposal proposal = proposal(WorkTerms.standing(
                100L, 50_000L, "Подметать крыльцо", null));

        assertThat(proposal.getBudget()).isNull();
        assertThat(proposal.getMonthlyBudget()).isEqualTo(50_000L);
        assertThat(proposal.getRate()).isEqualTo(100L);
    }

    @Test
    @DisplayName("Постоянная работа без ставки или обязанностей не создаётся (BR-WORK-1, BR-WORK-2)")
    void standingWithoutRateOrDutiesIsRejected() {
        assertThatThrownBy(() -> WorkTerms.standing(0L, "Подметать", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ставка");
        assertThatThrownBy(() -> WorkTerms.standing(100L, "   ", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("обязанностей");
        assertThatThrownBy(() -> WorkTerms.standing(100L, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("обязанностей");
        assertThatThrownBy(() -> WorkTerms.standing(100L, 0L, "Подметать", null))
                .as("нулевой месячный бюджет — не «денег нет» (BR-BUDGET-12)")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("месячный бюджет");
    }

    @Test
    @DisplayName("У постоянной работы нет потолка бюджета (BR-BUDGET-11)")
    void standingRejectsCeiling() {
        assertThatThrownBy(() -> new WorkTerms(
                WorkKind.STANDING, 4500L, null, 100L, "Подметать", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("потолка");
    }

    @Test
    @DisplayName("Бессрочная работа заканчивается только решением сообщества (BR-WORK-7)")
    void openEndedStandingNeverExpires() {
        Proposal proposal = proposal(WorkTerms.standing(100L, "Подметать", null));

        assertThat(proposal.getTermEnd()).isNull();
        assertThat(proposal.termExpiredAt(NOW.plusSeconds(31_536_000))).isFalse();
    }

    @Test
    @DisplayName("Срок постоянной работы сравнивается при чтении (BR-WORK-7)")
    void termExpiresAtItsMoment() {
        Instant termEnd = NOW.plusSeconds(86_400);
        Proposal proposal = proposal(WorkTerms.standing(100L, "Подметать", termEnd));

        assertThat(proposal.termExpiredAt(termEnd.minusSeconds(1))).isFalse();
        assertThat(proposal.termExpiredAt(termEnd)).isTrue();
        assertThat(proposal.termExpiredAt(termEnd.plusSeconds(1))).isTrue();
    }

    @Test
    @DisplayName("Разовая работа не истекает по сроку: её закрывает сообщество (BR-LIFE-8)")
    void oneOffHasNoTerm() {
        assertThat(proposal(WorkTerms.oneOff(4500L))
                .termExpiredAt(NOW.plusSeconds(31_536_000)))
                .isFalse();
    }

    private Proposal proposal(WorkTerms terms) {
        return Proposal.create(author, community, "Работа", "Описание", terms, NOW);
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return user;
    }
}
