package ru.peerflow.proposal.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import ru.peerflow.config.StorageProperties;
import ru.peerflow.shared.storage.StorageFailureException;

/**
 * Сохранение изображений описания предложения ({@code BR-FORMAT-3}).
 *
 * <p>Образец — {@link ru.peerflow.community.service.AvatarStorage}: в БД
 * попадает только относительный путь, файл лежит на диске, имя — случайный
 * идентификатор. Отличие одно и оно про размер: картинка предложения —
 * иллюстрация документа, а не архив, поэтому предел ниже, чем у аватара.
 *
 * <p>Проверяем размер и расширение. Расширение не заменяет антивирус, но
 * отсекает очевидно посторонние файлы; разбор содержимого в MVP не делаем
 * (YAGNI).
 */
@Service
public class ProposalImageStorage {

    /**
     * Больше этого картинку описания не принимаем: иллюстрация документа не
     * требует больше. Совпадает с пределом файла запроса, чтобы отказ пришёл
     * понятным текстом, а не как «файл слишком большой» от контейнера.
     */
    static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;

    /** Разрешённые расширения: только растровые изображения. */
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("png", "jpg", "jpeg", "webp");

    /** Подкаталог каталога вложений, куда складываем картинки описаний. */
    private static final String PROPOSAL_IMAGES_DIR = "proposals";

    private final StorageProperties properties;

    public ProposalImageStorage(StorageProperties properties) {
        this.properties = properties;
    }

    /**
     * Сохраняет картинку и возвращает путь относительно корня вложений.
     *
     * @param file загруженный файл
     * @return путь вида {@code proposals/<uuid>.png}
     * @throws IllegalArgumentException если файл пуст, слишком большой или не
     *                                  является поддерживаемым изображением
     * @throws StorageFailureException  если не удалось записать файл
     */
    public String store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("файл изображения пуст");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("изображение больше допустимых "
                    + MAX_IMAGE_BYTES / (1024 * 1024) + " МБ");
        }

        String extension = extensionOf(file.getOriginalFilename());
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException(
                    "поддерживаются только изображения: "
                            + String.join(", ", ALLOWED_EXTENSIONS));
        }

        String fileName = UUID.randomUUID() + "." + extension;
        Path directory = properties.rootPath().resolve(PROPOSAL_IMAGES_DIR);
        Path target = directory.resolve(fileName).normalize();
        // Страховка от выхода за пределы каталога вложений: имя мы генерируем
        // сами, но путь всё равно проверяем.
        if (!target.startsWith(properties.rootPath())) {
            throw new IllegalArgumentException("недопустимый путь файла");
        }

        try {
            Files.createDirectories(directory);
            try (InputStream source = file.getInputStream()) {
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            // Наружу отдаём свой тип: обычный IOException не должен попадать в
            // общий обработчик, иначе под него ложатся не связанные с диском сбои.
            throw new StorageFailureException("не удалось сохранить изображение", e);
        }
        return PROPOSAL_IMAGES_DIR + "/" + fileName;
    }

    /**
     * Файл картинки по относительному пути — для отдачи клиенту
     * ({@code BR-FORMAT-3}, {@code BR-PRIV-1}).
     *
     * @param relativePath путь, сохранённый у изображения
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
     * Удаляет файл картинки. Ошибки игнорируются: файла может уже не быть, и
     * это не повод ломать внесение предложения.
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
            // Файл — не критичные данные: запись в базе важнее.
        }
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
