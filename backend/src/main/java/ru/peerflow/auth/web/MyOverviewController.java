package ru.peerflow.auth.web;

import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.peerflow.auth.service.ProfileOverviewService;
import ru.peerflow.auth.web.dto.MyOverviewResponse;

/**
 * Страница профиля одним ответом ({@code BR-WEB-11}).
 *
 * <p>Отдельный путь, а не набор существующих: экран профиля показывает профиль,
 * репутацию, передачи доверия, свои голоса и свои задачи лидера одновременно
 * ({@code BR-JOIN-6}, {@code BR-LEGIT-2}, {@code BR-VOTE-14},
 * {@code BR-LEADER-12}). Пять параллельных запросов дали бы пять моментов
 * времени, и человек видел бы голосование одновременно закрытым и открытым.
 *
 * <p>Остальные пути остаются: карточка задачи и список предложений читают свои
 * блоки отдельно, профиль их не заменяет.
 */
@RestController
@RequiredArgsConstructor
public class MyOverviewController {

    private final ProfileOverviewService profileOverviewService;

    /**
     * Всё, что показывает профиль, одним ответом.
     *
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return сводка профиля
     */
    @GetMapping(path = "/api/me/overview", produces = MediaType.APPLICATION_JSON_VALUE)
    public MyOverviewResponse overview(Authentication authentication) {
        UUID userId = UUID.fromString(authentication.getName());
        return profileOverviewService.overview(userId);
    }
}
