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
 * <p>Пороги относятся к {@code BR-LIMIT-1}, {@code BR-LIMIT-3},
 * {@code BR-LIMIT-7}: они обязаны совпадать с бизнес-описанием и не должны
 * быть «магическими числами» внутри логики.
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

            // BR-LIMIT-1: остаток ниже 70% — мандат утрачен.
            assertThat(thresholds.legitimacyRetainRatio()).isEqualTo(0.70);
            // BR-LIMIT-7: неоценённое ждёт внимания 5 часов.
            assertThat(thresholds.relevanceWindow()).isEqualTo(Duration.ofHours(5));
            // BR-LIMIT-3: приём — минимум 30% голосов «за».
            assertThat(thresholds.joinAcceptRatio()).isEqualTo(0.30);
        });
    }

    @Test
    @DisplayName("Значения из конфигурации переопределяют значения по умолчанию")
    void bindsValuesFromConfiguration() {
        runner.withPropertyValues(
                        "peerflow.thresholds.legitimacy-retain-ratio=0.55",
                        "peerflow.thresholds.relevance-window=PT90M",
                        "peerflow.thresholds.join-accept-ratio=0.5")
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    PeerflowThresholds thresholds = context.getBean(PeerflowThresholds.class);

                    assertThat(thresholds.legitimacyRetainRatio()).isEqualTo(0.55);
                    assertThat(thresholds.relevanceWindow()).isEqualTo(Duration.ofMinutes(90));
                    assertThat(thresholds.joinAcceptRatio()).isEqualTo(0.5);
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
        runner.withPropertyValues("peerflow.thresholds.legitimacy-retain-ratio=-0.1")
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

    @EnableConfigurationProperties(PeerflowThresholds.class)
    static class ThresholdsTestConfiguration {
    }
}
