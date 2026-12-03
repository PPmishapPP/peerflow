package ru.peerflow.auth.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import ru.peerflow.auth.service.AuthService;
import ru.peerflow.auth.service.AvatarNotFoundException;
import ru.peerflow.auth.web.dto.ProfileResponse;
import ru.peerflow.community.service.AvatarStorage;

/**
 * Фото профиля: замена, удаление и отдача.
 *
 * <p>Замена и удаление доступны только владельцу ({@code BR-JOIN-7}).
 * Отдача требует токена: фотография — такой же контент сообщества, как
 * предложения и отчёты ({@code BR-PRIV-1}), поэтому браузер не кэширует её
 * ({@code BR-WEB-12}).
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MyAvatarController {

    private final AuthService authService;

    /**
     * Заменяет фото профиля. Снимок приходит уже обрезанным до квадрата:
     * выбор миниатюры делает клиент, сервер его не повторяет.
     */
    @PostMapping(
            path = "/me/avatar",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ProfileResponse replaceAvatar(Authentication authentication,
                                         @RequestPart("avatar") MultipartFile avatar) {
        return authService.replaceAvatar(currentUserId(authentication), avatar);
    }

    /**
     * Удаляет фото профиля. Повторный вызов не ошибка: пользователь и так
     * остаётся без снимка.
     */
    @DeleteMapping("/me/avatar")
    public ProfileResponse removeAvatar(Authentication authentication) {
        return authService.removeAvatar(currentUserId(authentication));
    }

    /**
     * Отдаёт фото профиля. Своё фото доступно всегда, чужое — только
     * действующему члену того же сообщества.
     */
    @GetMapping("/avatars/{userId}")
    public ResponseEntity<Resource> avatar(Authentication authentication,
                                           @PathVariable UUID userId) {
        AvatarStorage.StoredAvatar avatar = authService.avatar(currentUserId(authentication), userId);
        Path path = avatar.path();
        Resource resource = new FileSystemResource(path);
        if (!resource.exists()) {
            throw new AvatarNotFoundException(userId);
        }
        long size;
        try {
            size = Files.size(path);
        } catch (IOException e) {
            // Файл исчез между проверкой и чтением размера — для клиента это
            // то же самое, что его нет.
            throw new AvatarNotFoundException(userId);
        }
        return ResponseEntity.status(HttpStatus.OK)
                .contentType(MediaTypeFactory.getMediaType(avatar.fileName())
                        .orElse(MediaType.APPLICATION_OCTET_STREAM))
                .contentLength(size)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().build().toString())
                .body(resource);
    }

    private static UUID currentUserId(Authentication authentication) {
        return UUID.fromString(authentication.getName());
    }
}
