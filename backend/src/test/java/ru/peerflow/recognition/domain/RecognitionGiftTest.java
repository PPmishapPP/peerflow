package ru.peerflow.recognition.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.peerflow.community.domain.User;

/**
 * Жест признания как доменное правило ({@code BR-RECOG-3}).
 *
 * <p>Тесты сервиса проверяют сценарий целиком, но не различают, где именно
 * сработал запрет. Здесь жест вызывается сам: «не себе» и «положительное число»
 * — свойства записи, а не проверки сервиса, и не должны зависеть от того, кто
 * его вызвал.
 */
class RecognitionGiftTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    private final User anna = member("anna", "Анна");

    private final User boris = member("boris", "Борис");

    private final RecognitionSubject subject =
            new RecognitionSubject(RecognitionSubjectKind.TASK, UUID.randomUUID());

    @Test
    @DisplayName("Жест запоминает дающего, получателя, работу и число (BR-RECOG-3)")
    void recordsGiverRecipientSubjectAndPoints() {
        RecognitionGift gift = RecognitionGift.create(anna, boris, subject, 5, NOW);

        assertThat(gift.getFrom()).isEqualTo(anna);
        assertThat(gift.getTo()).isEqualTo(boris);
        assertThat(gift.subject()).isEqualTo(subject);
        assertThat(gift.getPoints()).isEqualTo(5);
        assertThat(gift.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("Признать самого себя нельзя (BR-RECOG-3)")
    void rejectsSelfRecognition() {
        assertThatThrownBy(() -> RecognitionGift.create(anna, anna, subject, 5, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("самого себя");
    }

    @Test
    @DisplayName("Ноль и отрицательное число не создают жест (BR-RECOG-3)")
    void rejectsNonPositivePoints() {
        assertThatThrownBy(() -> RecognitionGift.create(anna, boris, subject, 0, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("положительное");
        assertThatThrownBy(() -> RecognitionGift.create(anna, boris, subject, -3, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("положительное");
    }

    @Test
    @DisplayName("Жест без работы не создаётся (BR-RECOG-3)")
    void rejectsMissingSubject() {
        assertThatThrownBy(() -> new RecognitionSubject(null, UUID.randomUUID()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("вид работы");
        assertThatThrownBy(() -> new RecognitionSubject(RecognitionSubjectKind.TASK, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("работа");
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(ru.peerflow.community.domain.Community.create("Маяк"));
        return user;
    }
}
