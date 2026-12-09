package ru.peerflow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jose.proc.SecurityContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import ru.peerflow.auth.service.TokenService;
import ru.peerflow.community.domain.User;
import ru.peerflow.config.JwtProperties;

/**
 * Срок жизни выданного токена ({@code BR-JOIN-1}, {@code BR-WEB-4}).
 *
 * <p>Проверяется то, что видит клиент и проверяющий фильтр: у входа без
 * запоминания есть конечный {@code exp}, у входа с запоминанием его нет вовсе.
 * Тест собирает {@link TokenService} вручную, без Spring-контекста: правило
 * про срок не должно зависеть от поднятого приложения.
 */
class TokenServiceTest {

    private static final Duration TTL = Duration.ofHours(12);

    private final TokenService tokenService = tokenService();

    @Test
    @DisplayName("Без запоминания токен имеет конечный срок жизни (BR-JOIN-1)")
    void finiteTokenHasExpiry() {
        Instant before = Instant.now();

        TokenService.IssuedToken issued = tokenService.issue(user(), false);

        assertThat(issued.lifetime()).isEqualTo(TTL);
        assertThat(issued.expiresAt())
                .as("срок отсчитывается от момента выдачи")
                .isBetween(before.plus(TTL).minusSeconds(5), Instant.now().plus(TTL).plusSeconds(5));
        assertThat(decoded(issued).getExpiresAt())
                .as("claim exp совпадает с выданным сроком (JWT хранит секунды)")
                .isEqualTo(issued.expiresAt().truncatedTo(ChronoUnit.SECONDS));
    }

    @Test
    @DisplayName("С запоминанием токен не имеет срока жизни (BR-WEB-4)")
    void persistentTokenHasNoExpiry() {
        TokenService.IssuedToken issued = tokenService.issue(user(), true);

        assertThat(issued.expiresAt()).isNull();
        assertThat(issued.lifetime()).isNull();
        assertThat(decoded(issued).getExpiresAt())
                .as("бессрочный токен — это отсутствие exp, а не далёкая дата")
                .isNull();
    }

    @Test
    @DisplayName("Токен без запоминания и с запоминанием — один и тот же аккаунт")
    void bothTokensIdentifySameAccount() {
        User user = user();

        assertThat(decoded(tokenService.issue(user, false)).getSubject())
                .isEqualTo(decoded(tokenService.issue(user, true)).getSubject());
    }

    private Jwt decoded(TokenService.IssuedToken issued) {
        return decoder().decode(issued.value());
    }

    private static User user() {
        User user = User.register("anna", "hash", "Анна");
        // В приложении id появляется при сохранении; вне контекста задаём сами.
        user.setId(UUID.randomUUID());
        return user;
    }

    private static JwtDecoder decoder() {
        return NimbusJwtDecoder.withSecretKey(secretKey()).build();
    }

    private static TokenService tokenService() {
        JwtEncoder encoder = new NimbusJwtEncoder(
                new ImmutableSecret<SecurityContext>(secretKey()));
        JwtProperties properties = new JwtProperties(
                "peerflow-test-secret-key-at-least-32-bytes!", TTL);
        return new TokenService(encoder, properties);
    }

    private static SecretKey secretKey() {
        return new SecretKeySpec(
                "peerflow-test-secret-key-at-least-32-bytes!".getBytes(StandardCharsets.UTF_8),
                "HmacSHA256");
    }
}
