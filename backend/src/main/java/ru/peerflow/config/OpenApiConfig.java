package ru.peerflow.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.Components;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Описание API, собранное springdoc из контроллеров во время работы.
 *
 * <p>Здесь только то, что нельзя прочитать из кода: имя схемы авторизации и
 * общая шапка. Пути, параметры и модели описывать руками не нужно — они берутся
 * из {@code @RestController} и DTO, поэтому описание не может разойтись с
 * реализацией.
 *
 * <p>Описание нужно не людям, а клиенту: {@code web/} командой
 * {@code npm run api:types} генерирует из {@code /v3/api-docs} типы, и
 * расхождение полей ловится сборкой TypeScript, а не в рантайме.
 */
@Configuration
public class OpenApiConfig {

    /** Имя схемы в описании: по нему кнопка «Authorize» принимает JWT. */
    private static final String BEARER_SCHEME = "bearerAuth";

    @Bean
    public OpenAPI peerflowOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("PeerFlow API")
                        .description("""
                                HTTP API сообщества: членство, предложения, обсуждения, \
                                бюджет, отчёты и легитимность. Правила поведения описаны \
                                в требованиях `BR-*` (openspec/specs) — описание ниже лишь \
                                перечисляет ручки.""")
                        .version("v1"))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME));
    }
}
