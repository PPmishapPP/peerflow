package ru.peerflow.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.MockMvc;

import ru.peerflow.auth.service.TokenService;
import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.support.PostgresTestBase;

/**
 * Раздача веб-клиента и граница закрытости ({@code BR-WEB-1},
 * {@code BR-PRIV-1}).
 *
 * <p>Проверяется ровно то, что важно для одного origin: оболочка и пути её
 * роутера открываются без токена (иначе браузер не покажет даже экран входа),
 * а данные {@code /api/**} остаются закрытыми. Отдельно проверяется, что
 * отсутствующий файл с расширением не подменяется HTML: иначе сломанная
 * картинка выглядела бы как страница приложения.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WebClientTest extends PostgresTestBase {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private ProposalRepository proposalRepository;

    private User member;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        Community community = communityRepository.save(Community.create("Маяк"));
        User user = User.register("anna", "hash", "Анна");
        user.join(community);
        member = userRepository.save(user);
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Оболочка открывается без токена на корне (BR-WEB-1)")
    void servesShellAtRoot() throws Exception {
        // Корень отдаёт welcome-страница Spring Boot: она пересылает на
        // `index.html`, и браузер получает оболочку.
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("index.html"));

        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"root\"")));
    }

    @Test
    @DisplayName("Прямой заход на путь роутера отдаёт оболочку, а не 404 (BR-WEB-1)")
    void servesShellForClientRoutes() throws Exception {
        for (String path : new String[] {
                "/proposals/8f14e45f-ceea-467f-a7c6-5ae2c4b1a0a1",
                "/join-requests",
                "/profile"
        }) {
            mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
        }
    }

    @Test
    @DisplayName("Отсутствующий файл с расширением — 404, а не оболочка (BR-WEB-1)")
    void doesNotReplaceMissingAssetsWithShell() throws Exception {
        mockMvc.perform(get("/assets/missing.js"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Данные API без токена закрыты (BR-PRIV-1)")
    void keepsApiClosedWithoutToken() throws Exception {
        mockMvc.perform(get("/api/proposals"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/proposals/{id}", java.util.UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("С токеном карточка предложения доступна (BR-WEB-1, BR-PRIV-1)")
    void servesApiDataWithToken() throws Exception {
        MockHttpServletResponse created = mockMvc.perform(post("/api/proposals")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title": "Вода", "description": "Нужна вода", "budget": 2000}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse();
        JsonNode proposal = objectMapper.readTree(created.getContentAsByteArray());

        mockMvc.perform(get("/api/proposals/{id}", proposal.path("id").asText())
                        .header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("Открыта только оболочка: не-GET запрос на неё требует вход (BR-PRIV-1)")
    void keepsNonGetRequestsClosed() throws Exception {
        mockMvc.perform(post("/"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Путь вида /api/... не подменяется оболочкой (BR-PRIV-1)")
    void doesNotFallBackToShellForUnknownApi() throws Exception {
        mockMvc.perform(get("/api/unknown-endpoint").header("Authorization", bearer()))
                .andExpect(result -> assertThat(result.getResponse().getContentType())
                        .as("ответ API не должен превращаться в HTML клиента")
                        .isNotEqualTo(MediaType.TEXT_HTML_VALUE));
    }

    private String bearer() {
        return "Bearer " + tokenService.issue(member).value();
    }

    private void cleanDatabase() {
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
