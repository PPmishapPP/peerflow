package ru.peerflow.config;

import java.time.Duration;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Пороги MVP из бизнес-описания (спеки {@code openspec/specs/}, домены
 * {@code membership}, {@code voting}, {@code relevance}, {@code recognition}).
 *
 * <p>Пороги — конфигурация, а не «магические числа» в логике: значения
 * приходят из {@code application.yml} (префикс {@code peerflow.thresholds})
 * и проверяются при старте. Значения по умолчанию совпадают с порогами,
 * зафиксированными в бизнес-описании, поэтому приложение работает верно даже
 * с пустой конфигурацией.
 *
 * <p>В будущем значения смогут меняться через предложение сообщества
 * ({@code BR-LIMIT-4}), поэтому они не зашиты в код правил.
 *
 * <p>Порога удержания легитимности здесь нет: мандат кончается не по доле от
 * исходной поддержки, а когда лидера обошли или поддержка кончилась
 * ({@code BR-LEADER-9}, {@code BR-LEADER-10}).
 *
 * @param relevanceWindow       сколько объект ждёт оценки, прежде чем уйти в
 *                              общий порядок ({@code BR-LIMIT-7},
 *                              {@code BR-REL-3}); по умолчанию 5 часов
 * @param joinAcceptRatio       минимальная доля голосов «за» от числа членов
 *                              сообщества для приёма нового участника
 *                              ({@code BR-LIMIT-3}, {@code BR-JOIN-5})
 * @param proposalVotingWindow  срок голосования «делаем / не делаем», а также
 *                              срок голосования «выполнено / не выполнено»
 *                              ({@code BR-LIMIT-5}, {@code BR-VOTE-9});
 *                              по умолчанию 48 часов
 * @param proposalEarlyCloseRatio доля проголосовавших членов, достаточная для
 *                              досрочного закрытия голосования
 *                              ({@code BR-LIMIT-6}, {@code BR-VOTE-11})
 * @param proposalEarlyCloseLead перевес, при котором досрочное закрытие
 *                              срабатывает: {@code 2} означает «2:1»
 *                              ({@code BR-LIMIT-6}, {@code BR-VOTE-11})
 * @param recognitionDailyNorm  сколько признания начисляется за сутки
 *                              ({@code BR-RECOG-2}); по умолчанию 100
 * @param recognitionCap        потолок запаса признания; сверх него норма
 *                              сгорает ({@code BR-RECOG-2}); по умолчанию 1000
 */
@Validated
@ConfigurationProperties(prefix = "peerflow.thresholds")
public record PeerflowThresholds(

        @DefaultValue("PT5H")
        Duration relevanceWindow,

        @DefaultValue("0.30")
        @DecimalMin(value = "0.0", message = "доля голосов за приём не может быть отрицательной")
        @DecimalMax(value = "1.0", message = "доля голосов за приём не может быть больше 1")
        double joinAcceptRatio,

        @DefaultValue("PT48H")
        Duration proposalVotingWindow,

        @DefaultValue("0.30")
        @DecimalMin(value = "0.0", message = "доля для досрочного закрытия не может быть отрицательной")
        @DecimalMax(value = "1.0", message = "доля для досрочного закрытия не может быть больше 1")
        double proposalEarlyCloseRatio,

        @DefaultValue("2")
        @Min(value = 2, message = "перевес для досрочного закрытия — не меньше 2:1")
        int proposalEarlyCloseLead,

        @DefaultValue("100")
        @Min(value = 1, message = "норма признания за сутки должна быть положительной")
        long recognitionDailyNorm,

        @DefaultValue("1000")
        @Min(value = 1, message = "потолок признания должен быть положительным")
        long recognitionCap
) {

    /**
     * Окно ожидания оценки обязано быть положительным: нулевое окно отменило бы
     * очередь на внимание, и неоценённое сразу уезжало бы в общий порядок
     * ({@code BR-LIMIT-7}). Проверяем при старте, а не в момент чтения списка.
     */
    public PeerflowThresholds {
        if (relevanceWindow == null || relevanceWindow.isZero() || relevanceWindow.isNegative()) {
            throw new IllegalArgumentException(
                    "окно ожидания оценки должно быть положительным");
        }
        if (recognitionCap < recognitionDailyNorm) {
            throw new IllegalArgumentException(
                    "потолок признания не может быть меньше нормы за сутки");
        }
    }
}
