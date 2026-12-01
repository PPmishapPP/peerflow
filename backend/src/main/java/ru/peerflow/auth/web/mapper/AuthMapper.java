package ru.peerflow.auth.web.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import ru.peerflow.auth.web.dto.ProfileResponse;
import ru.peerflow.community.domain.User;
import ru.peerflow.shared.mapper.BaseMapperConfig;

/**
 * Профиль аккаунта для клиента.
 *
 * <p>Только перенос полей: пароль и его хэш в ответ не попадают по составу
 * {@link ProfileResponse}, а не по решению маппера. Ответ на вход
 * ({@code AuthResponse}) собирается в сервисе: в нём есть токен, то есть
 * значение, которого у аккаунта нет.
 */
@Mapper(config = BaseMapperConfig.class)
public interface AuthMapper {

    /**
     * Профиль аккаунта.
     *
     * <p>{@code member} — это {@code isActiveMember()}: «действующий член»,
     * а не «статус ACTIVE» ({@code BR-JOIN-4}). {@code communityId} берётся
     * через {@code community} и остаётся {@code null}, пока человека не
     * приняли. {@code hasAvatar} считается из {@code avatarPath}: клиенту нужен
     * простой признак, чтобы выбрать между фото и инициалами
     * ({@code BR-WEB-12}).
     *
     * @param user аккаунт
     * @return профиль для клиента
     */
    @Mapping(target = "member", source = "activeMember")
    @Mapping(target = "communityId", source = "community.id")
    @Mapping(target = "hasAvatar", expression = "java(user.hasAvatar())")
    ProfileResponse toResponse(User user);
}
