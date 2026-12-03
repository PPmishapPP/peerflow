package ru.peerflow.community.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import ru.peerflow.config.StorageProperties;
import ru.peerflow.shared.storage.StorageFailureException;

/**
 * Сохранение аватаров на диск сервера.
 *
 * <p>В БД попадает только относительный путь внутри каталога вложений
 * ({@code peerflow.storage.root}) — так файлы можно перенести, не меняя схему.
 *
 * <p>Что проверяем: файл не пуст, тип — изображение, размер в разумных рамках.
 * Проверка типа по расширению не заменяет антивирус, но отсекает очевидно
 * посторонние файлы; полноценный разбор содержимого в MVP не делаем (YAGNI).
 */
@Service
public class AvatarStorage {

    /**
     * Файл аватара, готовый к отдаче клиенту.
     *
     * @param path     путь на диске
     * @param fileName имя файла — по нему определяется тип содержимого
     */
    public record StoredAvatar(Path path, String fileName) {
    }

    /** Больше этого аватар не принимаем — картинка профиля не требует больше. */
    static final long MAX_AVATAR_BYTES = 5L * 1024 * 1024;

    /** Разрешённые расширения: только растровые изображения. */
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("png", "jpg", "jpeg", "webp");

    /** Подкаталог каталога вложений, куда складываем аватары. */
    private static final String AVATARS_DIR = "avatars";

    /**
     * Последняя выданная ревизия. Нужна, чтобы две замены фото в одну
     * миллисекунду получили разные имена: иначе старый файл затрётся новым
     * ещё до того, как мы успеем его удалить.
     */
    private static final AtomicLong LAST_REVISION = new AtomicLong();

    private final StorageProperties properties;

    public AvatarStorage(StorageProperties properties) {
        this.properties = properties;
    }

    /**
     * Сохраняет аватар и возвращает путь относительно корня вложений.
     *
     * <p>Используется при регистрации: аккаунта ещё нет, поэтому имя файла —
     * случайный идентификатор.
     *
     * @param avatar загруженный файл
     * @return относительный путь вида {@code avatars/<uuid>.png}
     * @throws IllegalArgumentException если файл пуст, слишком большой или
     *                                  не является поддерживаемым изображением
     * @throws StorageFailureException  если не удалось записать файл
     */
    public String store(MultipartFile avatar) {
        return store(avatar, () -> UUID.randomUUID().toString());
    }

    /**
     * Сохраняет аватар с ревизией в имени файла ({@code BR-JOIN-7}).
     *
     * <p>Имя имеет вид {@code avatars/<userId>-<epochMillis>.<ext>}: при замене
     * фото путь гарантированно меняется, поэтому клиент не покажет старую
     * картинку из кэша, а прежний файл можно удалить отдельным шагом.
     *
     * @param avatar загруженный файл
     * @param userId владелец фото
     * @return относительный путь вида {@code avatars/<userId>-<epochMillis>.png}
     * @throws IllegalArgumentException если файл пуст, слишком большой или
     *                                  не является поддерживаемым изображением
     * @throws StorageFailureException  если не удалось записать файл
     */
    public String store(MultipartFile avatar, UUID userId) {
        return store(avatar, () -> userId + "-" + nextRevision());
    }

    /**
     * Файл аватара по относительному пути — для отдачи клиенту
     * ({@code BR-PRIV-1}, {@code BR-WEB-12}).
     *
     * @param relativePath путь, сохранённый в профиле
     * @return путь на диске
     * @throws IllegalArgumentException если путь выводит за пределы хранилища
     */
    public Path resolve(String relativePath) {
        Path target = properties.rootPath().resolve(relativePath).normalize();
        if (!target.startsWith(properties.rootPath())) {
            throw new IllegalArgumentException("недопустимый путь файла");
        }
        return target;
    }

    /**
     * Файл аватара по относительному пути — для отдачи клиенту
     * ({@code BR-PRIV-1}, {@code BR-WEB-12}).
     *
     * <p>Имя файла берётся из пути: по расширению определяется тип содержимого
     * ответа.
     *
     * @param relativePath путь, сохранённый в профиле или заявке
     * @return путь на диске и имя файла
     * @throws IllegalArgumentException если путь выводит за пределы хранилища
     */
    public StoredAvatar stored(String relativePath) {
        Path path = resolve(relativePath);
        return new StoredAvatar(path, Path.of(relativePath).getFileName().toString());
    }

    /**
     * Удаляет ранее сохранённый аватар. Ошибки игнорируются: файла может уже
     * не быть, и это не повод ломать регистрацию.
     *
     * @param relativePath путь, возвращённый {@link #store(MultipartFile)}
     */
    public void deleteQuietly(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(resolve(relativePath));
        } catch (IOException | IllegalArgumentException ignored) {
            // Файл — не критичные данные: аккаунт важнее.
        }
    }

    private String store(MultipartFile avatar, Supplier<String> baseName) {
        if (avatar == null || avatar.isEmpty()) {
            throw new IllegalArgumentException("файл аватара пуст");
        }
        if (avatar.getSize() > MAX_AVATAR_BYTES) {
            throw new IllegalArgumentException(
                    "аватар больше допустимых " + MAX_AVATAR_BYTES / (1024 * 1024) + " МБ");
        }

        String extension = extensionOf(avatar.getOriginalFilename());
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException(
                    "поддерживаются только изображения: " + String.join(", ", ALLOWED_EXTENSIONS));
        }

        String fileName = baseName.get() + "." + extension;
        Path directory = properties.rootPath().resolve(AVATARS_DIR);
        Path target = directory.resolve(fileName).normalize();
        // Страховка от выхода за пределы каталога вложений: имя файла мы
        // генерируем сами, но путь всё равно проверяем.
        if (!target.startsWith(properties.rootPath())) {
            throw new IllegalArgumentException("недопустимый путь файла");
        }

        try {
            Files.createDirectories(directory);
            try (InputStream source = avatar.getInputStream()) {
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            // Наружу отдаём свой тип: обычный IOException не должен попадать в
            // общий обработчик, иначе под него ложатся не связанные с диском сбои.
            throw new StorageFailureException("не удалось сохранить аватар", e);
        }
        return AVATARS_DIR + "/" + fileName;
    }

    /**
     * Строго возрастающая метка ревизии в миллисекундах.
     *
     * <p>Системные часы могут вернуть одно и то же значение дважды подряд;
     * добавление единицы к предыдущему значению делает имена уникальными без
     * случайности в пути.
     */
    private static long nextRevision() {
        return LAST_REVISION.updateAndGet(previous ->
                Math.max(previous + 1, System.currentTimeMillis()));
    }

    private String extensionOf(String originalFilename) {
        if (originalFilename == null) {
            return "";
        }
        int dot = originalFilename.lastIndexOf('.');
        if (dot < 0 || dot == originalFilename.length() - 1) {
            return "";
        }
        return originalFilename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
