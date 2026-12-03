package ru.peerflow.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Тесты порогов MVP: значения по умолчанию, загрузка из конфигурации и
 * проверка допустимых границ.
 *
 * <p>Пороги относятся к {@code BR-LIMIT-3}, {@code BR-LIMIT-5}–{@code
 * BR-LIMIT-7}: они обязаны совпадать с бизнес-описанием и не должны быть
 * «магическими числами» внутри логики.
 *
 * <p>Порога удержания легитимности здесь нет: мандат кончается не по доле от
 * исходной поддержки, а когда лидера обошли или поддержка кончилась
 * ({@code BR-LEADER-9}, {@code BR-LEADER-10}), поэтому и настройки
 * {@code legitimacy-retain-ratio} больше не существует.
 */
class PeerflowThresholdsTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(ThresholdsTestConfiguration.class);

    @Test
    @DisplayName("Без конфигурации действуют значения по умолчанию из бизнес-описания")
    void appliesDefaultsFromBusinessRules() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();

            PeerflowThresholds thresholds = context.getBean(PeerflowThresholds.class);

            // BR-LIMIT-7: неоценённое ждёт внимания 5 часов.
            assertThat(thresholds.relevanceWindow()).isEqualTo(Duration.ofHours(5));
            // BR-LIMIT-3: приём — минимум 30% голосов «за».
            assertThat(thresholds.joinAcceptRatio()).isEqualTo(0.30);
            // BR-LIMIT-5: голосование идёт 48 часов.
            assertThat(thresholds.proposalVotingWindow()).isEqualTo(Duration.ofHours(48));
            // BR-LIMIT-6: досрочное закрытие — от 30% членов и перевеса 2:1.
            assertThat(thresholds.proposalEarlyCloseRatio()).isEqualTo(0.30);
            assertThat(thresholds.proposalEarlyCloseLead()).isEqualTo(2);
            // BR-RECOG-2: норма за сутки и потолок запаса признания.
            assertThat(thresholds.recognitionDailyNorm()).isEqualTo(100);
            assertThat(thresholds.recognitionCap()).isEqualTo(1000);
        });
    }

    @Test
    @DisplayName("Значения из конфигурации переопределяют значения по умолчанию")
    void bindsValuesFromConfiguration() {
        runner.withPropertyValues(
                        "peerflow.thresholds.relevance-window=PT90M",
                        "peerflow.thresholds.join-accept-ratio=0.5",
                        "peerflow.thresholds.proposal-voting-window=PT12H",
                        "peerflow.thresholds.proposal-early-close-ratio=0.6",
                        "peerflow.thresholds.proposal-early-close-lead=3",
                        "peerflow.thresholds.recognition-daily-norm=40",
                        "peerflow.thresholds.recognition-cap=400")
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    PeerflowThresholds thresholds = context.getBean(PeerflowThresholds.class);
                    assertThat(thresholds.relevanceWindow()).isEqualTo(Duration.ofMinutes(90));
                    assertThat(thresholds.joinAcceptRatio()).isEqualTo(0.5);
                    assertThat(thresholds.proposalVotingWindow()).isEqualTo(Duration.ofHours(12));
                    assertThat(thresholds.proposalEarlyCloseRatio()).isEqualTo(0.6);
                    assertThat(thresholds.proposalEarlyCloseLead()).isEqualTo(3);
                    assertThat(thresholds.recognitionDailyNorm()).isEqualTo(40);
                    assertThat(thresholds.recognitionCap()).isEqualTo(400);
                });
    }

    @Test
    @DisplayName("Доля больше 1 отклоняется при старте")
    void rejectsRatioAboveOne() {
        runner.withPropertyValues("peerflow.thresholds.join-accept-ratio=1.5")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("Отрицательная доля отклоняется при старте")
    void rejectsNegativeRatio() {
        runner.withPropertyValues("peerflow.thresholds.join-accept-ratio=-0.1")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("peerflow.thresholds.proposal-early-close-ratio=-0.1")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("Перевес досрочного закрытия меньше 2:1 отклоняется")
    void rejectsWeakEarlyCloseLead() {
        runner.withPropertyValues("peerflow.thresholds.proposal-early-close-lead=1")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("Окно ожидания оценки не может быть отрицательным или нулевым")
    void rejectsNonPositiveRelevanceWindow() {
        runner.withPropertyValues("peerflow.thresholds.relevance-window=PT0S")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("peerflow.thresholds.relevance-window=-PT1H")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("Норма и потолок признания не могут быть нулевыми или отрицательными (BR-RECOG-2)")
    void rejectsNonPositiveRecognitionThresholds() {
        runner.withPropertyValues("peerflow.thresholds.recognition-daily-norm=0")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("peerflow.thresholds.recognition-cap=-1")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("Потолок признания не может быть меньше нормы за сутки (BR-RECOG-2)")
    void rejectsCapBelowNorm() {
        runner.withPropertyValues(
                        "peerflow.thresholds.recognition-daily-norm=100",
                        "peerflow.thresholds.recognition-cap=50")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseMessage(
                                    "потолок признания не может быть меньше нормы за сутки");
                });
    }

    @EnableConfigurationProperties(PeerflowThresholds.class)
    static class ThresholdsTestConfiguration {
    }
}
