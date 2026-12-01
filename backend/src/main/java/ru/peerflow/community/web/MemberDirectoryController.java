package ru.peerflow.community.web;

import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import ru.peerflow.community.service.MemberDirectoryService;
import ru.peerflow.community.web.dto.MemberProfileResponse;
import ru.peerflow.community.web.dto.MemberSummaryResponse;

/**
 * Раздел «Члены»: состав сообщества и чужой профиль ({@code BR-JOIN-8},
 * {@code BR-JOIN-9}, {@code BR-WEB-13}).
 *
 * <p>Два пути, потому что это два вопроса: «кто в сообществе» отвечает список,
 * «как участвует этот человек» — профиль. Список не отдаёт голоса и доверие
 * ({@code BR-JOIN-9}): иначе переход в профиль не давал бы ничего нового, а
 * экран состава тянул бы всю историю сообщества на каждую строку.
 *
 * <p>Профиль собран одним ответом ({@code BR-WEB-13}): экран показывает
 * карточку, репутацию, голоса и передачи доверия одновременно, и отдельные
 * запросы дали бы разные моменты времени.
 */
@RestController
@RequiredArgsConstructor
public class MemberDirectoryController {

    private final MemberDirectoryService directoryService;

    /**
     * Действующие члены сообщества с фото, именем, описанием и репутацией.
     *
     * @param authentication текущая аутентификация из JWT-фильтра
     * @return список в порядке, пришедшем с сервера
     */
    @GetMapping(path = "/api/members", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<MemberSummaryResponse> members(Authentication authentication) {
        return directoryService.members(UUID.fromString(authentication.getName()));
    }

    /**
     * Профиль члена сообщества: карточка, репутация, голоса и доверие.
     *
     * @param authentication текущая аутентификация из JWT-фильтра
     * @param userId         чей профиль открывают
     * @return профиль одного момента времени
     */
    @GetMapping(path = "/api/members/{userId}/overview",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public MemberProfileResponse overview(Authentication authentication,
                                          @PathVariable UUID userId) {
        return directoryService.overview(
                UUID.fromString(authentication.getName()), userId);
    }
}
