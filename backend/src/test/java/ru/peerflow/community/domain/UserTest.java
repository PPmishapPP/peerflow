package ru.peerflow.community.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Правка своего профиля как доменное правило ({@code BR-JOIN-6}).
 *
 * <p>Здесь проверяется то, что не должно зависеть от способа вызова: имя нельзя
 * стереть, длина ограничена, логин правкой профиля не меняется. Сценарии
 * целиком — в тестах контроллера и сервиса, но именно эти свойства принадлежат
 * аккаунту, а не HTTP-слою.
 */
class UserTest {

    private final User user = User.register("anna", "hash", "Анна");

    @Test
    @DisplayName("Имя и описание меняются (BR-JOIN-6)")
    void updatesNameAndAbout() {
        user.updateProfile("Анна Петровна", "Люблю субботники");

        assertThat(user.getDisplayName()).isEqualTo("Анна Петровна");
        assertThat(user.getAbout()).isEqualTo("Люблю субботники");
    }

    @Test
    @DisplayName("Имя обрезается по краям, описание можно стереть")
    void trimsNameAndAllowsEmptyAbout() {
        user.updateProfile("  Анна  ", "было");

        assertThat(user.getDisplayName()).isEqualTo("Анна");

        user.updateProfile("Анна", null);

        assertThat(user.getAbout()).isNull();
    }

    @Test
    @DisplayName("Пустое имя запрещено")
    void rejectsBlankName() {
        assertThatThrownBy(() -> user.updateProfile("", "описание"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("имя не может быть пустым");

        assertThatThrownBy(() -> user.updateProfile("   ", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("имя не может быть пустым");

        assertThat(user.getDisplayName()).isEqualTo("Анна");
    }

    @Test
    @DisplayName("Длина имени и описания ограничена")
    void rejectsTooLongValues() {
        assertThatThrownBy(() -> user.updateProfile("я".repeat(101), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("100");

        assertThatThrownBy(() -> user.updateProfile("Анна", "я".repeat(1001)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1000");
    }

    @Test
    @DisplayName("Правка профиля не трогает логин")
    void keepsLoginUntouched() {
        user.updateProfile("Другое имя", "Другое описание");

        assertThat(user.getLogin()).isEqualTo("anna");
    }
}
