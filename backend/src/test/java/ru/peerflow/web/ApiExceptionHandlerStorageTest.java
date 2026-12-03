package ru.peerflow.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import ru.peerflow.shared.storage.StorageFailureException;

/**
 * Обработчик сбоя хранилища обязан ловить только {@link StorageFailureException},
 * а не {@code IOException} целиком.
 *
 * <p>Повод: разрыв соединения с SSE-подписчиком контейнер сообщает через
 * {@code AsyncRequestNotUsableException} — наследника {@code IOException}.
 * Пока здесь стоял обработчик {@code IOException}, штатное отключение клиента
 * превращалось в попытку записать {@code application/problem+json} в уже
 * открытый поток {@code text/event-stream}: ответ не писался, а в лог попадал
 * стек {@code HttpMessageNotWritableException}. Посторонние {@code IOException}
 * должны проходить мимо обработчика и оставаться заботой контейнера.
 */
class ApiExceptionHandlerStorageTest {

    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new FailingController())
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    @Test
    @DisplayName("Сбой записи вложения — 500 в формате problem+json")
    void storageFailureBecomesInternalServerError() throws Exception {
        MvcResult result = mockMvc.perform(get("/test/storage-failure")).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentType()).contains("application/problem+json");
        assertThat(result.getResponse().getContentAsString())
                .contains("Не удалось сохранить файл");
    }

    @Test
    @DisplayName("Посторонний IOException не превращается в «не удалось сохранить файл»")
    void foreignIoExceptionIsNotTreatedAsStorageFailure() {
        assertThatThrownBy(() -> mockMvc.perform(get("/test/io-failure")))
                .as("сетевую ошибку разбирает контейнер, а не наш совет")
                .satisfies(exception -> assertThat(rootCause(exception))
                        .isInstanceOf(IOException.class));
    }

    @Test
    @DisplayName("Ни один обработчик советов не перехватывает IOException целиком")
    void noExceptionHandlerHandlesIoException() {
        assertThat(handledTypes())
                .as("обработчик IOException ловит и разрыв SSE-соединения: "
                        + "штатное отключение клиента превращается в 500 и стек в логе")
                .doesNotContain(IOException.class);
    }

    /** Самое глубокое исключение в цепочке причин. */
    private Throwable rootCause(Throwable exception) {
        Throwable current = exception;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    /** Типы исключений, объявленные во всех {@code @ExceptionHandler} совета. */
    private List<Class<? extends Throwable>> handledTypes() {
        return Arrays.stream(ApiExceptionHandler.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(ExceptionHandler.class))
                .filter(annotation -> annotation != null)
                .flatMap(annotation -> Arrays.stream(annotation.value()))
                .toList();
    }

    /** Подставной контроллер: создаёт ровно те отказы, что нас интересуют. */
    @RestController
    static class FailingController {

        @GetMapping("/test/storage-failure")
        String storageFailure() {
            throw new StorageFailureException("не удалось сохранить аватар",
                    new IOException("диск недоступен"));
        }

        @GetMapping("/test/io-failure")
        String ioFailure() throws IOException {
            throw new IOException("разорвано соединение");
        }
    }
}
