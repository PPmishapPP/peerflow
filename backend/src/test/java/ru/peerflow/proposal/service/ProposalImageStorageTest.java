package ru.peerflow.proposal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.multipart.MultipartFile;

import ru.peerflow.config.StorageProperties;

/**
 * Сохранение картинки описания ({@code BR-FORMAT-3}).
 *
 * <p>Проверяется то, что видно до базы: подходящий файл ложится в каталог
 * вложений под случайным именем, а чужой тип и превышение размера отклоняются
 * понятным текстом. Такой отказ приходит ещё в форме предложения
 * ({@code BR-WEB-7}), а не после отправки.
 */
class ProposalImageStorageTest {

    @TempDir
    Path storageRoot;

    private ProposalImageStorage storage() {
        return new ProposalImageStorage(new StorageProperties(storageRoot.toString()));
    }

    @Test
    @DisplayName("Изображение сохраняется под случайным именем в подкаталоге описаний (BR-FORMAT-3)")
    void storesImageWithRandomName() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(1024L);
        when(file.getOriginalFilename()).thenReturn("Скриншот оплаты.PNG");
        when(file.getInputStream()).thenReturn(new java.io.ByteArrayInputStream(new byte[1024]));

        String path = storage().store(file);

        assertThat(path)
                .as("имя не повторяет исходное: загрузки разных людей не перетирают друг друга")
                .startsWith("proposals/")
                .doesNotContain("Скриншот")
                .endsWith(".png");
        assertThat(Files.exists(storageRoot.resolve(path))).isTrue();
    }

    @Test
    @DisplayName("Файл не-картинки отклоняется до записи на диск (BR-FORMAT-3)")
    void rejectsForeignType() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(10L);
        when(file.getOriginalFilename()).thenReturn("notes.txt");

        assertThatThrownBy(() -> storage().store(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("изображения");
    }

    @Test
    @DisplayName("Изображение больше допустимого отклоняется (BR-FORMAT-3)")
    void rejectsTooLargeImage() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(ProposalImageStorage.MAX_IMAGE_BYTES + 1);
        when(file.getOriginalFilename()).thenReturn("photo.jpg");

        assertThatThrownBy(() -> storage().store(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("МБ");
    }

    @Test
    @DisplayName("Пустой файл и файл без расширения отклоняются (BR-FORMAT-3)")
    void rejectsEmptyAndNameless() {
        MultipartFile empty = mock(MultipartFile.class);
        when(empty.isEmpty()).thenReturn(true);

        assertThatThrownBy(() -> storage().store(empty))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("пуст");

        MultipartFile nameless = mock(MultipartFile.class);
        when(nameless.isEmpty()).thenReturn(false);
        when(nameless.getSize()).thenReturn(10L);
        when(nameless.getOriginalFilename()).thenReturn("картинка");

        assertThatThrownBy(() -> storage().store(nameless))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("изображения");
    }

    @Test
    @DisplayName("Путь за пределы хранилища не отдаётся (BR-PRIV-1)")
    void refusesPathOutsideStorage() {
        assertThatThrownBy(() -> storage().resolve("../чужое.png"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("недопустимый путь");
    }
}
