package ru.peerflow.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import ru.peerflow.config.StorageProperties;
import ru.peerflow.report.service.ReportStorage;
import ru.peerflow.shared.storage.StorageFailureException;

/**
 * Отказ диска при сохранении вложения приходит своим типом.
 *
 * <p>Это нужно и HTTP-слою: {@code ApiExceptionHandler} отвечает {@code 500}
 * только на {@link StorageFailureException}. Если бы наружу летел обычный
 * {@code IOException}, он смешивался бы с сетевыми сбоями, включая штатный
 * разрыв SSE-подключения.
 */
class StorageFailureTest {

    @Test
    @DisplayName("Аватар: недоступный каталог — StorageFailureException, причина сохранена")
    void avatarStorageWrapsIoFailure(@TempDir Path tempDir) throws IOException {
        // Корень — обычный файл: создать внутри него каталог невозможно.
        Path root = Files.createFile(tempDir.resolve("not-a-directory"));
        AvatarStorage storage = new AvatarStorage(new StorageProperties(root.toString()));
        MockMultipartFile avatar = png("avatar.png");

        assertThatThrownBy(() -> storage.store(avatar))
                .isInstanceOf(StorageFailureException.class)
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("Файл отчёта: недоступный каталог — StorageFailureException")
    void reportStorageWrapsIoFailure(@TempDir Path tempDir) throws IOException {
        Path root = Files.createFile(tempDir.resolve("not-a-directory"));
        ReportStorage storage = new ReportStorage(new StorageProperties(root.toString()));
        MockMultipartFile file = pdf("report.pdf");

        assertThatThrownBy(() -> storage.store(file))
                .isInstanceOf(StorageFailureException.class)
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("Принятый файл по-прежнему записывается")
    void storedFileEndsUpOnDisk(@TempDir Path tempDir) {
        AvatarStorage storage = new AvatarStorage(new StorageProperties(tempDir.toString()));

        String relativePath = storage.store(png("avatar.png"));

        assertThat(relativePath).startsWith("avatars/");
        assertThat(Files.exists(storage.resolve(relativePath))).isTrue();
    }

    private MockMultipartFile png(String name) {
        return new MockMultipartFile("avatar", name, "image/png",
                new byte[] {(byte) 0x89, 'P', 'N', 'G'});
    }

    private MockMultipartFile pdf(String name) {
        return new MockMultipartFile("file", name, "application/pdf",
                "%PDF-1.4".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }
}
