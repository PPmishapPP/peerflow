package ru.peerflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

import ru.peerflow.auth.service.TokenService;
import ru.peerflow.auth.web.dto.LoginRequest;
import ru.peerflow.auth.web.dto.RegisterRequest;
import ru.peerflow.auth.web.dto.UpdateProfileRequest;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.support.PostgresTestBase;

/**
 * Сквозные тесты регистрации и входа через HTTP.
 *
 * <p>Проверяем то, что видит клиент: коды ответа, тело и закрытость профиля.
 * Первый зарегистрировавшийся становится членом сообщества ({@code BR-JOIN-3}),
 * следующие — нет ({@code BR-JOIN-4}); вход принимает только верную пару
 * логин/пароль ({@code BR-JOIN-1}); профиль без токена недоступен
 * ({@code BR-PRIV-1}); пароль в базе хранится хэшем.
 *
 * <p>Тело ответа разбирается из байтов, а не из строки: так проверки не зависят
 * от кодировки, которую {@code MockHttpServletResponse} подставляет по
 * умолчанию, и кириллица сравнивается честно.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerTest extends PostgresTestBase {

    private static final String PASSWORD = "strong-password-123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    @BeforeEach
    void cleanBeforeTest() {
        cleanDatabase();
    }

    @AfterEach
    void cleanAfterTest() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Регистрация: 201, токен выдан, первый аккаунт — член сообщества (BR-JOIN-3)")
    void registersFirstUserAsMember() throws Exception {
        JsonNode body = register("ivan", "Иван", "Рассказ о себе");

        assertThat(body.path("token").asText())
                .as("клиент получает токен доступа (BR-JOIN-1)")
                .isNotBlank();
        assertThat(body.path("member").asBoolean())
                .as("первый зарегистрировавшийся вступает автоматически (BR-JOIN-3)")
                .isTrue();
        assertThat(body.path("communityId").isNull())
                .as("сообщество создано и привязано к аккаунту")
                .isFalse();
        assertThat(body.path("expiresAt").asText())
                .as("клиент знает срок жизни токена")
                .isNotBlank();
        assertThat(body.path("displayName").asText()).isEqualTo("Иван");
    }

    @Test
    @DisplayName("Регистрация: второй аккаунт ждёт приёма — member=false (BR-JOIN-4)")
    void registersSecondUserWithoutCommunity() throws Exception {
        register("ivan", "Иван", null);

        JsonNode body = register("petr", "Пётр", "Хочу в сообщество");

        assertThat(body.path("member").asBoolean())
                .as("приём в сообщество решается голосованием (BR-JOIN-5)")
                .isFalse();
        assertThat(body.path("communityId").isNull())
                .as("до приёма сообщества у аккаунта нет")
                .isTrue();
    }

    @Test
    @DisplayName("Регистрация: пароль хранится хэшем, а не открытым текстом (BR-JOIN-1)")
    void storesPasswordAsHash() throws Exception {
        register("ivan", "Иван", null);

        User user = userRepository.findByLogin("ivan").orElseThrow();

        assertThat(user.getPasswordHash())
                .as("в базе не должно быть исходного пароля")
                .isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, user.getPasswordHash()))
                .as("хэш проверяется тем же кодировщиком")
                .isTrue();
        assertThat(user.getAbout()).isNull();
    }

    @Test
    @DisplayName("Регистрация: «о себе» сохраняется (BR-JOIN-4)")
    void storesAbout() throws Exception {
        register("ivan", "Иван", "Люблю чистые подъезды");

        assertThat(userRepository.findByLogin("ivan").orElseThrow().getAbout())
                .isEqualTo("Люблю чистые подъезды");
    }

    @Test
    @DisplayName("Регистрация: занятый логин отклоняется с 409 (BR-JOIN-1)")
    void rejectsDuplicateLogin() throws Exception {
        register("ivan", "Иван", null);

        MockHttpServletResponse response = mockMvc.perform(
                        registerRequest("ivan", "Иван Второй", null))
                .andExpect(status().isConflict())
                .andReturn()
                .getResponse();

        assertThat(json(response).path("title").asText()).isEqualTo("Логин уже занят");
        assertThat(userRepository.findByLogin("ivan").orElseThrow().getDisplayName())
                .as("первый аккаунт не перезаписывается")
                .isEqualTo("Иван");
    }

    @Test
    @DisplayName("Регистрация: слишком короткий пароль отклоняется с 400")
    void rejectsInvalidRegistration() throws Exception {
        RegisterRequest tooShortPassword =
                new RegisterRequest("ivan", "short", "Иван", null);

        mockMvc.perform(multipart("/api/auth/register")
                        .file(jsonPart(tooShortPassword)))
                .andExpect(status().isBadRequest());

        assertThat(userRepository.existsByLogin("ivan"))
                .as("аккаунт с невалидными данными не создаётся")
                .isFalse();
    }

    @Test
    @DisplayName("Вход: верные логин и пароль дают 200 и токен (BR-JOIN-1)")
    void logsInWithCorrectPassword() throws Exception {
        register("ivan", "Иван", null);

        MockHttpServletResponse response = mockMvc.perform(loginRequest("ivan", PASSWORD))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        JsonNode body = json(response);
        assertThat(body.path("token").asText()).isNotBlank();
        assertThat(body.path("login").asText()).isEqualTo("ivan");
        assertThat(body.path("member").asBoolean())
                .as("вход у члена сообщества возвращает признак членства")
                .isTrue();
    }

    @Test
    @DisplayName("Вход без выбора «запомнить» выдаёт токен со сроком (BR-JOIN-1)")
    void loginWithoutChoiceKeepsFiniteToken() throws Exception {
        register("ivan", "Иван", null);

        MockHttpServletResponse response = mockMvc
                .perform(loginRequest("ivan", PASSWORD, false))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        assertThat(json(response).path("expiresAt").isNull())
                .as("без запоминания срок жизни токена остаётся конечным")
                .isFalse();
    }

    @Test
    @DisplayName("Вход без поля rememberMe считается «не запоминать» (BR-JOIN-1)")
    void loginWithoutRememberFieldKeepsFiniteToken() throws Exception {
        register("ivan", "Иван", null);

        // Тело собирается без поля rememberMe: так выглядит запрос старого клиента.
        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                Map.of("login", "ivan", "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        assertThat(json(response).path("expiresAt").isNull())
                .as("старый клиент без поля получает прежнее поведение")
                .isFalse();
    }

    @Test
    @DisplayName("Вход с «запомнить меня» выдаёт токен без срока (BR-WEB-4)")
    void loginWithRememberMeIssuesPersistentToken() throws Exception {
        register("ivan", "Иван", null);

        MockHttpServletResponse response = mockMvc
                .perform(loginRequest("ivan", PASSWORD, true))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        JsonNode body = json(response);
        assertThat(body.path("token").asText()).isNotBlank();
        assertThat(body.path("expiresAt").isNull())
                .as("бессрочный токен не имеет конечного момента истечения")
                .isTrue();
    }

    @Test
    @DisplayName("Регистрация с «запомнить меня» выдаёт токен без срока (BR-WEB-4)")
    void registerWithRememberMeIssuesPersistentToken() throws Exception {
        MockHttpServletResponse response = mockMvc
                .perform(registerRequest("ivan", "Иван", null, true))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();

        JsonNode body = json(response);
        assertThat(body.path("token").asText()).isNotBlank();
        assertThat(body.path("expiresAt").isNull())
                .as("регистрация уважает выбор «запомнить меня»")
                .isTrue();
    }

    @Test
    @DisplayName("Регистрация без выбора выдаёт токен со сроком (BR-JOIN-1)")
    void registerWithoutChoiceKeepsFiniteToken() throws Exception {
        MockHttpServletResponse response = mockMvc
                .perform(registerRequest("ivan", "Иван", null, false))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();

        assertThat(json(response).path("expiresAt").isNull())
                .as("без запоминания срок жизни конечен")
                .isFalse();
    }

    @Test
    @DisplayName("Бессрочный токен принимается профилем (BR-WEB-4)")
    void persistentTokenIsAccepted() throws Exception {
        String token = register("ivan", "Иван", null, true).path("token").asText();

        assertThat(token).as("бессрочный токен выдан").isNotBlank();
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Истёкший токен по-прежнему отклоняется (BR-PRIV-1)")
    void expiredTokenIsRejected() throws Exception {
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + expiredToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Вход: неверный пароль даёт 401 с общим ответом (BR-JOIN-1)")
    void rejectsWrongPassword() throws Exception {
        register("ivan", "Иван", null);

        MockHttpServletResponse response = mockMvc
                .perform(loginRequest("ivan", "someone-elses-password"))
                .andExpect(status().isUnauthorized())
                .andReturn()
                .getResponse();

        assertThat(json(response).path("title").asText()).isEqualTo("Вход не выполнен");
    }

    @Test
    @DisplayName("Вход: неизвестный логин даёт тот же ответ 401 (BR-JOIN-1)")
    void rejectsUnknownLogin() throws Exception {
        MockHttpServletResponse response = mockMvc
                .perform(loginRequest("nobody", "some-password-123"))
                .andExpect(status().isUnauthorized())
                .andReturn()
                .getResponse();

        assertThat(json(response).path("title").asText())
                .as("ответ не должен подсказывать, существует ли логин")
                .isEqualTo("Вход не выполнен");
    }

    @Test
    @DisplayName("Вход: битый JSON даёт 400, а не 500 (обработчик причины IOException)")
    void rejectsMalformedJsonBody() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"ivan\",\"password\":}"))
                .andExpect(status().isBadRequest())
                .andReturn()
                .getResponse();

        assertThat(json(response).path("title").asText())
                .as("нечитаемое тело — ошибка клиента, а не сбой хранилища")
                .isEqualTo("Некорректный запрос");
    }

    @Test
    @DisplayName("Профиль без токена недоступен (BR-PRIV-1)")
    void profileRequiresToken() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Профиль по токену возвращает аккаунт вошедшего (BR-PRIV-1)")
    void profileReturnsCurrentUser() throws Exception {
        String token = register("ivan", "Иван", "Рассказ о себе")
                .path("token").asText();

        MockHttpServletResponse response = mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        JsonNode body = json(response);
        assertThat(body.path("login").asText()).isEqualTo("ivan");
        assertThat(body.path("displayName").asText()).isEqualTo("Иван");
        assertThat(body.path("about").asText()).isEqualTo("Рассказ о себе");
        assertThat(body.path("member").asBoolean()).isTrue();
        assertThat(body.path("hasAvatar").asBoolean())
                .as("регистрация с фото даёт признак наличия аватара (BR-WEB-12)")
                .isTrue();
    }

    @Test
    @DisplayName("Профиль: признак отсутствия фото не роняет маппинг (BR-WEB-12)")
    void profileWithoutAvatarReportsNoPhoto() throws Exception {
        String token = register("ivan", "Иван", null).path("token").asText();
        User user = userRepository.findByLogin("ivan").orElseThrow();
        user.updateAvatarPath(null);
        userRepository.save(user);

        MockHttpServletResponse response = mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        JsonNode body = json(response);
        assertThat(body.path("avatarPath").isNull()).isTrue();
        assertThat(body.path("hasAvatar").asBoolean())
                .as("клиент покажет инициалы вместо фото")
                .isFalse();
    }

    @Test
    @DisplayName("Правка профиля: имя и описание меняются (BR-JOIN-6)")
    void updatesOwnProfile() throws Exception {
        String token = register("ivan", "Иван", "Старое описание").path("token").asText();

        MockHttpServletResponse response = mockMvc.perform(patch("/api/auth/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new UpdateProfileRequest("Иван Петров", "Новое описание")))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        JsonNode body = json(response);
        assertThat(body.path("displayName").asText()).isEqualTo("Иван Петров");
        assertThat(body.path("about").asText()).isEqualTo("Новое описание");
        assertThat(body.path("login").asText())
                .as("логин остаётся частью входа и через профиль не меняется (BR-JOIN-1)")
                .isEqualTo("ivan");
    }

    @Test
    @DisplayName("Правка профиля: непереданное поле остаётся прежним (BR-JOIN-6)")
    void keepsFieldsThatWereNotSent() throws Exception {
        String token = register("ivan", "Иван", "Описание").path("token").asText();

        MockHttpServletResponse response = mockMvc.perform(patch("/api/auth/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Иван Второй\"}")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        JsonNode body = json(response);
        assertThat(body.path("displayName").asText()).isEqualTo("Иван Второй");
        assertThat(body.path("about").asText())
                .as("описание не передали — оно не стирается")
                .isEqualTo("Описание");
    }

    @Test
    @DisplayName("Правка профиля: пустое имя отклоняется с 400 (BR-JOIN-6)")
    void rejectsBlankDisplayName() throws Exception {
        String token = register("ivan", "Иван", null).path("token").asText();

        mockMvc.perform(patch("/api/auth/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"   \"}")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());

        assertThat(userRepository.findByLogin("ivan").orElseThrow().getDisplayName())
                .as("аккаунт без имени не отличить в голосованиях")
                .isEqualTo("Иван");
    }

    @Test
    @DisplayName("Правка профиля: без токена недоступна (BR-PRIV-1)")
    void updateProfileRequiresToken() throws Exception {
        mockMvc.perform(patch("/api/auth/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Кто-то\"}"))
                .andExpect(status().isUnauthorized());
    }

    private void cleanDatabase() {
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }

    private JsonNode register(String login, String displayName, String about) throws Exception {
        return register(login, displayName, about, false);
    }

    private JsonNode register(String login, String displayName, String about, boolean rememberMe)
            throws Exception {
        MockHttpServletResponse response = mockMvc
                .perform(registerRequest(login, displayName, about, rememberMe))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return json(response);
    }

    private RequestBuilder registerRequest(String login, String displayName, String about)
            throws Exception {
        return registerRequest(login, displayName, about, false);
    }

    private RequestBuilder registerRequest(String login, String displayName, String about,
                                           boolean rememberMe) throws Exception {
        RegisterRequest request =
                new RegisterRequest(login, PASSWORD, displayName, about, rememberMe);
        return multipart("/api/auth/register")
                .file(jsonPart(request))
                .file(new MockMultipartFile("avatar", "avatar.png", "image/png",
                        new byte[]{(byte) 0x89, 'P', 'N', 'G'}));
    }

    private RequestBuilder loginRequest(String login, String password) throws Exception {
        return loginRequest(login, password, false);
    }

    private RequestBuilder loginRequest(String login, String password, boolean rememberMe)
            throws Exception {
        return post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(
                        new LoginRequest(login, password, rememberMe)));
    }

    private MockMultipartFile jsonPart(RegisterRequest request) throws Exception {
        return new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(request));
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        return objectMapper.readTree(response.getContentAsByteArray());
    }

    /**
     * Токен с истёкшим сроком: проверяет, что разрешение бессрочных токенов
     * не превратилось в «любой токен годится».
     */
    private String expiredToken() {
        Instant now = Instant.now().minus(Duration.ofHours(2));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("peerflow")
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofMinutes(30)))
                .subject(UUID.randomUUID().toString())
                .claim(TokenService.CLAIM_LOGIN, "expired")
                .claim(TokenService.CLAIM_MEMBER, false)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
