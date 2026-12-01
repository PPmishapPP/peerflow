package ru.peerflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import ru.peerflow.auth.web.dto.RegisterRequest;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.AvatarStorage;
import ru.peerflow.support.PostgresTestBase;

/**
 * Сквозные тесты фото профиля: замена, удаление и отдача.
 *
 * <p>Проверяем то, что видит клиент: после замены в профиле новый путь и
 * признак наличия фото, прежний файл исчезает с диска, повторное удаление не
 * ошибка, а отдача требует токена и не кэшируется ({@code BR-JOIN-7},
 * {@code BR-PRIV-1}, {@code BR-WEB-12}).
 */
@SpringBootTest
@AutoConfigureMockMvc
class MyAvatarControllerTest extends PostgresTestBase {

    private static final String PASSWORD = "strong-password-123";

    /** Наименьшее, что принимает валидация: PNG-магия и три буквы. */
    private static final byte[] PNG_BYTES = {(byte) 0x89, 'P', 'N', 'G'};

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private AvatarStorage avatarStorage;

    @BeforeEach
    void cleanBeforeTest() {
        cleanDatabase();
    }

    @AfterEach
    void cleanAfterTest() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Замена фото: новый путь в профиле, прежний файл удалён (BR-JOIN-7)")
    void replacesAvatarAndRemovesPreviousFile() throws Exception {
        String token = register("ivan", "Иван");
        String previousPath = avatarPathOf("ivan");
        assertThat(Files.exists(avatarStorage.resolve(previousPath)))
                .as("фото из регистрации лежит на диске")
                .isTrue();

        MockHttpServletResponse response = mockMvc.perform(
                        multipart("/api/me/avatar")
                                .file(pngPart("new.png"))
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        JsonNode body = json(response);
        String newPath = body.path("avatarPath").asText();
        assertThat(newPath)
                .as("путь меняется, иначе клиент покажет старую картинку из кэша")
                .isNotEqualTo(previousPath);
        assertThat(body.path("hasAvatar").asBoolean()).isTrue();
        assertThat(Files.exists(avatarStorage.resolve(newPath)))
                .as("новый файл записан")
                .isTrue();
        assertThat(Files.exists(avatarStorage.resolve(previousPath)))
                .as("прежний файл убран после фиксации транзакции")
                .isFalse();
    }

    @Test
    @DisplayName("Замена фото: две замены подряд дают разные пути (BR-JOIN-7)")
    void twoReplacementsProduceDistinctPaths() throws Exception {
        String token = register("ivan", "Иван");

        JsonNode first = json(mockMvc.perform(multipart("/api/me/avatar")
                        .file(pngPart("first.png"))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());
        JsonNode second = json(mockMvc.perform(multipart("/api/me/avatar")
                        .file(pngPart("second.png"))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(second.path("avatarPath").asText())
                .as("вторая замена не затирает первый файл до его удаления")
                .isNotEqualTo(first.path("avatarPath").asText());
        assertThat(Files.exists(avatarStorage.resolve(first.path("avatarPath").asText())))
                .as("файл первой замены убран")
                .isFalse();
    }

    @Test
    @DisplayName("Удаление фото: путь обнуляется, повторный вызов не ошибка (BR-JOIN-7)")
    void removesAvatarIdempotently() throws Exception {
        String token = register("ivan", "Иван");
        String previousPath = avatarPathOf("ivan");

        JsonNode body = json(mockMvc.perform(delete("/api/me/avatar")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());

        assertThat(body.path("avatarPath").isNull()).isTrue();
        assertThat(body.path("hasAvatar").asBoolean()).isFalse();
        assertThat(Files.exists(avatarStorage.resolve(previousPath)))
                .as("файл убран вместе со ссылкой")
                .isFalse();

        mockMvc.perform(delete("/api/me/avatar")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Удаление фото: без токена недоступно (BR-PRIV-1)")
    void removeAvatarRequiresToken() throws Exception {
        register("ivan", "Иван");

        mockMvc.perform(delete("/api/me/avatar"))
                .andExpect(status().isUnauthorized());

        assertThat(avatarPathOf("ivan"))
                .as("чужой запрос не трогает фото")
                .isNotNull();
    }

    @Test
    @DisplayName("Отдача фото: с токеном приходит картинка, кэш запрещён (BR-WEB-12)")
    void servesAvatarWithNoStore() throws Exception {
        String token = register("ivan", "Иван");
        UUID userId = userIdOf("ivan");

        MockHttpServletResponse response = mockMvc.perform(get("/api/avatars/" + userId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        assertThat(response.getContentType())
                .as("клиент узнаёт тип по расширению файла")
                .startsWith(MediaType.IMAGE_PNG_VALUE);
        assertThat(response.getContentAsByteArray()).isEqualTo(PNG_BYTES);
        assertThat(response.getHeader("Cache-Control"))
                .as("фото — контент сообщества, браузер его не кэширует (BR-PRIV-1)")
                .contains("no-store");
        assertThat(response.getHeader("Content-Disposition")).contains("inline");
    }

    @Test
    @DisplayName("Отдача фото: без токена недоступна (BR-PRIV-1)")
    void servesAvatarOnlyWithToken() throws Exception {
        register("ivan", "Иван");
        UUID userId = userIdOf("ivan");

        mockMvc.perform(get("/api/avatars/" + userId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Отдача фото: несуществующий пользователь даёт 404 (BR-PRIV-1)")
    void unknownOwnerIsNotFound() throws Exception {
        String token = register("ivan", "Иван");

        mockMvc.perform(get("/api/avatars/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Отдача фото: профиль без фото даёт 404, а не пустую картинку")
    void ownerWithoutAvatarIsNotFound() throws Exception {
        String token = register("ivan", "Иван");
        UUID userId = userIdOf("ivan");
        mockMvc.perform(delete("/api/me/avatar").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/avatars/" + userId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Замена фото: неподдерживаемый тип отклоняется с 400 (BR-WEB-7)")
    void rejectsUnsupportedFileType() throws Exception {
        String token = register("ivan", "Иван");
        String previousPath = avatarPathOf("ivan");

        MockHttpServletResponse response = mockMvc.perform(
                        multipart("/api/me/avatar")
                                .file(new MockMultipartFile("avatar", "notes.txt",
                                        MediaType.TEXT_PLAIN_VALUE, "не картинка".getBytes()))
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andReturn()
                .getResponse();

        assertThat(json(response).path("detail").asText())
                .as("причина отказа должна быть понятна человеку")
                .contains("изображения");
        assertThat(avatarPathOf("ivan"))
                .as("отказ не трогает действующее фото")
                .isEqualTo(previousPath);
    }

    @Test
    @DisplayName("Замена фото: без токена недоступна (BR-PRIV-1)")
    void replaceAvatarRequiresToken() throws Exception {
        mockMvc.perform(multipart("/api/me/avatar").file(pngPart("new.png")))
                .andExpect(status().isUnauthorized());
    }

    private void cleanDatabase() {
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }

    private String register(String login, String displayName) throws Exception {
        RegisterRequest request = new RegisterRequest(login, PASSWORD, displayName, null);
        MockHttpServletResponse response = mockMvc.perform(multipart("/api/auth/register")
                        .file(new MockMultipartFile("request", "",
                                MediaType.APPLICATION_JSON_VALUE,
                                objectMapper.writeValueAsBytes(request)))
                        .file(pngPart("avatar.png")))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        return json(response).path("token").asText();
    }

    private String avatarPathOf(String login) {
        User user = userRepository.findByLogin(login).orElseThrow();
        return user.getAvatarPath();
    }

    private UUID userIdOf(String login) {
        return userRepository.findByLogin(login).orElseThrow().getId();
    }

    private static MockMultipartFile pngPart(String fileName) {
        return new MockMultipartFile("avatar", fileName, MediaType.IMAGE_PNG_VALUE, PNG_BYTES);
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        return objectMapper.readTree(response.getContentAsByteArray());
    }
}
