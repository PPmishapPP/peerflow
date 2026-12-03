package ru.peerflow.standing.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.peerflow.proposal.domain.VotingRules;

/**
 * Итог голосования по претензии ({@code BR-VOTE-17}).
 *
 * <p>Отличие от решения «делаем / не делаем» одно и проверяется здесь: при
 * равенстве и при нуле голосов работа продолжается. Бремя доказательства на
 * жалующемся, и это не должно зависеть от того, кто вызвал расчёт.
 */
class ComplaintOutcomeTest {

    private static final long MEMBERS = 10;

    private static final VotingRules RULES = new VotingRules(
            Duration.ofHours(48), 0.3, 2);

    private static final Instant OPENED = Instant.parse("2026-11-20T09:00:00Z");

    @Test
    @DisplayName("Пока голосов мало, разбор продолжается (BR-VOTE-17)")
    void waitsForVotes() {
        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                1, 0, RULES, MEMBERS, OPENED, OPENED.plus(Duration.ofHours(1)));

        assertThat(outcome.isFinal()).isFalse();
        assertThat(outcome.decision()).isEqualTo(ComplaintOutcome.Decision.KEEP_OPEN);
    }

    @Test
    @DisplayName("Срок вышел, голосов нет — работа продолжается (BR-VOTE-17)")
    void noVotesMeansContinue() {
        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                0, 0, RULES, MEMBERS, OPENED, OPENED.plus(Duration.ofHours(49)));

        assertThat(outcome.isFinal()).isTrue();
        assertThat(outcome.terminates()).isFalse();
        assertThat(outcome.decision()).isEqualTo(ComplaintOutcome.Decision.CONTINUE);
    }

    @Test
    @DisplayName("Срок вышел, равенство голосов — работа продолжается (BR-VOTE-17)")
    void tieMeansContinue() {
        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                2, 2, RULES, MEMBERS, OPENED, OPENED.plus(Duration.ofHours(49)));

        assertThat(outcome.isFinal()).isTrue();
        assertThat(outcome.terminates()).isFalse();
    }

    @Test
    @DisplayName("Срок вышел, большинство за прекращение — работа прекращается (BR-VOTE-17)")
    void majorityTerminates() {
        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                3, 1, RULES, MEMBERS, OPENED, OPENED.plus(Duration.ofHours(49)));

        assertThat(outcome.isFinal()).isTrue();
        assertThat(outcome.terminates()).isTrue();
    }

    @Test
    @DisplayName("Срок вышел, большинство за продолжение — работа продолжается (BR-VOTE-17)")
    void majorityContinues() {
        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                1, 3, RULES, MEMBERS, OPENED, OPENED.plus(Duration.ofHours(49)));

        assertThat(outcome.isFinal()).isTrue();
        assertThat(outcome.terminates()).isFalse();
    }

    @Test
    @DisplayName("Досрочка: явный перевес за прекращение закрывает разбор (BR-VOTE-17)")
    void overwhelmingLeadTerminatesEarly() {
        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                4, 1, RULES, MEMBERS, OPENED, OPENED.plus(Duration.ofHours(2)));

        assertThat(outcome.isFinal()).isTrue();
        assertThat(outcome.terminates()).isTrue();
    }

    @Test
    @DisplayName("Досрочка: явный перевес за продолжение закрывает разбор (BR-VOTE-17)")
    void overwhelmingLeadContinuesEarly() {
        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                1, 4, RULES, MEMBERS, OPENED, OPENED.plus(Duration.ofHours(2)));

        assertThat(outcome.isFinal()).isTrue();
        assertThat(outcome.terminates()).isFalse();
    }

    @Test
    @DisplayName("Один голос не решает за всех (BR-VOTE-11)")
    void oneVoteDoesNotCloseEarly() {
        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                1, 0, RULES, MEMBERS, OPENED, OPENED.plus(Duration.ofHours(2)));

        assertThat(outcome.isFinal()).isFalse();
    }

    @Test
    @DisplayName("Причина видна человеку словами (BR-VOTE-17)")
    void reasonIsHumanReadable() {
        ComplaintOutcome outcome = ComplaintOutcome.evaluate(
                0, 0, RULES, MEMBERS, OPENED, OPENED.plus(Duration.ofHours(49)));

        assertThat(outcome.reason()).isNotBlank();
    }
}
