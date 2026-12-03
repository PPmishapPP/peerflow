# Tasks

## 1. Обновление сборки

- [x] 1.1 `backend/build.gradle.kts`: Spring Boot `4.2.0`, springdoc `3.2.1`, `spring-boot-starter-webmvc` вместо `starter-web`, `spring-boot-starter-flyway`, тестовые стартеры Boot 4 и переименованные артефакты Testcontainers 2.x; проверено `.\gradlew.bat compileJava`.
- [x] 1.2 `backend/gradle/wrapper/gradle-wrapper.properties`: `gradle-8.14.8-bin.zip`; проверено запуском `.\gradlew.bat --version`.
- [x] 1.3 Перевести `SecurityConfig` на Jackson 3 (`tools.jackson.databind.json.JsonMapper`); проверено компиляцией и запуском тестов безопасности.

## 2. Миграция тестовых исходников

- [x] 2.1 Заменить в тестах пакеты Jackson 2 → `tools.jackson`; проверено `.\gradlew.bat compileTestJava`.
- [x] 2.2 Заменить пакеты тестовых аннотаций Boot 4 (`AutoConfigureMockMvc`, `DataJpaTest`, `AutoConfigureTestDatabase`, `TestEntityManager`, `TestRestTemplate`, `ValidationAutoConfiguration`) и `PostgreSQLContainer` на `org.testcontainers.postgresql`; проверено `.\gradlew.bat compileTestJava`.
- [x] 2.3 Прогнать полный набор: `.\gradlew.bat test` — 639 тестов зелёные до правок обработчика.

## 3. Сузить обработчик отказа хранилища

- [x] 3.1 Создать `shared/storage/StorageFailureException` (непроверяемое, с причиной) — проверено компиляцией.
- [x] 3.2 `AvatarStorage` и `ReportStorage` оборачивают `IOException` в `StorageFailureException`; `throws IOException` убран из публичных сигнатур — проверено `StorageFailureTest`.
- [x] 3.3 Убрать `throws IOException` из `AuthService`, `JoinRequestService`, `ReportService` и контроллеров; в местах чтения размера файла ловить `IOException` локально и отдавать «не найдено» — проверено `.\gradlew.bat compileJava`.
- [x] 3.4 `ApiExceptionHandler`: `@ExceptionHandler(StorageFailureException.class)` вместо `IOException`; тест `ApiExceptionHandlerStorageTest` проверяет, что совет не объявляет обработчик `IOException`, и что `StorageFailureException` даёт `500` в `problem+json`.
- [x] 3.5 Прогнать полный набор: `.\gradlew.bat test` — 645 тестов, 0 падений.

## 4. Проверка на живом стенде

- [x] 4.1 Поднять стенд на `:8082` (база `peerflow_test`) и воспроизвести отключение SSE скриптом `probe-sse.mjs`: 3 потока открыты и уничтожены, 4 сообщения опубликованы (все `201`).
- [x] 4.2 Проверить лог стенда: 0 `ERROR`, 0 `onStorageFailure`, 0 `HttpMessageNotWritableException`, 0 `threw exception`.

## 5. Документация

- [x] 5.1 `docs/architecture.md`: версии стека (§7 и таблица модулей), раздел `realtime`, описание обработчиков ошибок `ApiExceptionHandler`.
- [x] 5.2 `openspec validate --all --strict` проходит без ошибок.

## Workflow follow-up

- Заархивировать change после ревью: `openspec archive spring-boot-4-upgrade --yes`.
- После архивации убедиться, что `openspec/specs/` не изменился (дельта пустая, `skip_specs: true`).
