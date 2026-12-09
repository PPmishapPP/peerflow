package ru.peerflow.auth.service;

import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import ru.peerflow.auth.web.dto.AuthResponse;
import ru.peerflow.auth.web.dto.LoginRequest;
import ru.peerflow.auth.web.dto.ProfileResponse;
import ru.peerflow.auth.web.dto.RegisterRequest;
import ru.peerflow.auth.web.dto.UpdateProfileRequest;
import ru.peerflow.auth.web.mapper.AuthMapper;
import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.AvatarStorage;

/**
 * Регистрация и вход ({@code BR-JOIN-1}, {@code BR-JOIN-3}).
 *
 * <p>Пароль никогда не хранится в открытом виде — только BCrypt-хэш. Вход
 * сравнивает пароль с хэшем и выдаёт токен; сервер не ведёт сессий.
 *
 * <p>Первый зарегистрировавшийся сразу становится членом сообщества
 * ({@code BR-JOIN-3}): если сообществ ещё нет, создаётся одно и он вступает в
 * него. Создатель не получает за это дополнительных прав ({@code BR-OVER-1}):
 * дальше он голосует и выдвигается наравне со всеми. Остальные регистрируются
 * «в воздухе» — без сообщества, и ждут голосования действующих членов
 * ({@code BR-JOIN-4}, {@code BR-JOIN-5}).
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    /** Имя сообщества, которое создаётся первым зарегистрировавшимся. */
    static final String DEFAULT_COMMUNITY_NAME = "Маяк";

    private final UserRepository userRepository;
    private final CommunityRepository communityRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final AvatarStorage avatarStorage;
    private final AuthMapper authMapper;

    /**
     * Регистрирует аккаунт и сразу выдаёт токен.
     *
     * <p>Сохранённый аватар удаляется, если аккаунт так и не удалось создать:
     * иначе на диске остались бы файлы без владельца.
     *
     * @param request данные регистрации
     * @param avatar  фотография; может отсутствовать
     * @return токен и данные аккаунта
     * @throws LoginAlreadyTakenException если логин уже занят
     * @throws IllegalArgumentException   если аватар не принят
     * @throws StorageFailureException    если аватар не удалось сохранить
     */
    @Transactional
    public AuthResponse register(RegisterRequest request, MultipartFile avatar) {
        if (userRepository.existsByLogin(request.login())) {
            throw new LoginAlreadyTakenException(request.login());
        }

        String avatarPath = null;
        if (avatar != null && !avatar.isEmpty()) {
            avatarPath = avatarStorage.store(avatar);
        }

        try {
            User user = User.register(
                    request.login(),
                    passwordEncoder.encode(request.password()),
                    request.displayName());
            user.setAbout(blankToNull(request.about()));
            user.setAvatarPath(avatarPath);

            joinFirstUserIfNeeded(user);

            User saved = userRepository.save(user);
            return response(saved, request.remembers());
        } catch (DataIntegrityViolationException e) {
            // Между проверкой и вставкой логин мог занять параллельный запрос:
            // уникальный индекс в базе — последняя линия защиты.
            avatarStorage.deleteQuietly(avatarPath);
            throw new LoginAlreadyTakenException(request.login());
        } catch (RuntimeException e) {
            avatarStorage.deleteQuietly(avatarPath);
            throw e;
        }
    }

    /**
     * Проверяет логин и пароль и выдаёт токен.
     *
     * @param request логин и пароль
     * @return токен и данные аккаунта
     * @throws InvalidCredentialsException если логин не найден или пароль не подошёл
     */
    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByLogin(request.login())
                .orElseThrow(InvalidCredentialsException::new);

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        return response(user, request.remembers());
    }

    /**
     * Отдаёт профиль по идентификатору из токена.
     *
     * <p>Данные читаются из базы, а не из claim'ов: членство могло измениться
     * после входа — например, человека только что приняли голосованием
     * ({@code BR-JOIN-5}). Токен говорит «кто ты», база — «что тебе можно».
     *
     * @param userId идентификатор аккаунта из токена
     * @return профиль аккаунта
     * @throws AccountNotFoundException если аккаунт не найден (или удалён)
     */
    @Transactional(readOnly = true)
    public ProfileResponse currentUser(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountNotFoundException(userId));
        return authMapper.toResponse(user);
    }

    /**
     * Меняет имя и описание своего профиля ({@code BR-JOIN-6}).
     *
     * <p>Тело запроса частичное: поле, пришедшее как {@code null}, остаётся
     * прежним — клиент присылает только изменённое. Пустое имя отклоняется
     * доменным правилом {@link User#updateProfile(String, String)} и уходит
     * клиенту как {@code 400} с причиной.
     *
     * @param userId  идентификатор аккаунта из токена
     * @param request новые имя и описание; {@code null} — не менять
     * @return обновлённый профиль
     * @throws AccountNotFoundException если аккаунт не найден
     * @throws IllegalArgumentException если имя пустое или поля слишком длинные
     */
    @Transactional
    public ProfileResponse updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountNotFoundException(userId));

        String displayName = request.displayName() == null
                ? user.getDisplayName()
                : request.displayName();
        String about = request.about() == null
                ? user.getAbout()
                : blankToNull(request.about());

        user.updateProfile(displayName, about);
        return authMapper.toResponse(user);
    }

    /**
     * Заменяет своё фото профиля ({@code BR-JOIN-7}).
     *
     * <p>Порядок важен (решение D7 в {@code design.md}): сначала новый файл и
     * только потом удаление старого. Обратный порядок при сбое записи в базу
     * оставил бы профиль со ссылкой на удалённый файл. Прежний файл удаляется
     * после фиксации транзакции — если транзакция откатится, ссылка в базе
     * останется прежней и битой картинки не будет.
     *
     * @param userId идентификатор аккаунта из токена
     * @param avatar новое фото
     * @return обновлённый профиль
     * @throws AccountNotFoundException если аккаунт не найден
     * @throws IllegalArgumentException если файл не принят
     * @throws StorageFailureException   если файл не удалось сохранить
     */
    @Transactional
    public ProfileResponse replaceAvatar(UUID userId, MultipartFile avatar) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountNotFoundException(userId));

        String previousPath = user.getAvatarPath();
        String newPath = avatarStorage.store(avatar, userId);
        user.updateAvatarPath(newPath);
        userRepository.save(user);

        deleteAfterCommit(previousPath);
        return authMapper.toResponse(user);
    }

    /**
     * Убирает своё фото профиля ({@code BR-JOIN-7}).
     *
     * <p>Повторный вызов — не ошибка: профиль уже без фото, клиент получает
     * тот же результат. Так кнопка «удалить» не ломается при двойном нажатии.
     *
     * @param userId идентификатор аккаунта из токена
     * @return обновлённый профиль
     * @throws AccountNotFoundException если аккаунт не найден
     */
    @Transactional
    public ProfileResponse removeAvatar(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountNotFoundException(userId));

        String previousPath = user.getAvatarPath();
        user.updateAvatarPath(null);
        userRepository.save(user);

        deleteAfterCommit(previousPath);
        return authMapper.toResponse(user);
    }

    /**
     * Отдаёт фото профиля ({@code BR-PRIV-1}, {@code BR-WEB-12}).
     *
     * <p>Своё фото доступно всегда, чужое — только члену того же сообщества.
     * Для всех остальных случаев ответ тот же, что и при отсутствии фото:
     * клиент не должен по разнице кодов узнавать, есть ли у человека снимок.
     *
     * @param requesterId аккаунт из токена
     * @param ownerId     чей снимок просят
     * @return путь к файлу
     * @throws AvatarNotFoundException если снимка нет или он недоступен
     */
    @Transactional(readOnly = true)
    public AvatarStorage.StoredAvatar avatar(UUID requesterId, UUID ownerId) {
        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new AvatarNotFoundException(ownerId));

        if (!ownerId.equals(requesterId) && !sameCommunity(requesterId, owner)) {
            throw new AvatarNotFoundException(ownerId);
        }

        String relativePath = owner.getAvatarPath();
        if (relativePath == null || relativePath.isBlank()) {
            throw new AvatarNotFoundException(ownerId);
        }
        return avatarStorage.stored(relativePath);
    }

    /**
     * Удаляет файл после фиксации транзакции, иначе сразу.
     *
     * <p>Файл, на который больше никто не ссылается, — мусор на диске; файл,
     * на который база ещё ссылается, — потерянная картинка. Поэтому удаление
     * ждёт коммита.
     */
    private void deleteAfterCommit(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            avatarStorage.deleteQuietly(relativePath);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                avatarStorage.deleteQuietly(relativePath);
            }
        });
    }

    private boolean sameCommunity(UUID requesterId, User owner) {
        if (owner.getCommunity() == null) {
            return false;
        }
        return userRepository.findById(requesterId)
                .map(requester -> requester.getCommunity() != null
                        && owner.getCommunity().getId().equals(requester.getCommunity().getId()))
                .orElse(false);
    }

    /**
     * Первый аккаунт на сервере становится членом сообщества автоматически
     * ({@code BR-JOIN-3}).
     *
     * <p>Сообщество создаётся здесь же: пустой сервер не должен требовать
     * отдельного шага «завести сообщество» — иначе первому человеку некуда
     * вступать.
     */
    private void joinFirstUserIfNeeded(User user) {
        if (userRepository.count() > 0) {
            return;
        }
        Community community = communityRepository.findFirstByOrderByCreatedAtAsc()
                .orElseGet(() -> communityRepository.save(
                        Community.create(DEFAULT_COMMUNITY_NAME)));
        user.join(community);
    }

    /**
     * Собирает ответ на вход или регистрацию.
     *
     * <p>{@code expiresAt} остаётся {@code null} у бессрочного токена
     * ({@code BR-WEB-4}): клиент по этому полю решает, куда положить токен.
     */
    private AuthResponse response(User user, boolean remember) {
        TokenService.IssuedToken token = tokenService.issue(user, remember);
        Community community = user.getCommunity();
        return new AuthResponse(
                token.value(),
                token.expiresAt(),
                user.getId(),
                user.getLogin(),
                user.getDisplayName(),
                user.isActiveMember(),
                community == null ? null : community.getId());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
