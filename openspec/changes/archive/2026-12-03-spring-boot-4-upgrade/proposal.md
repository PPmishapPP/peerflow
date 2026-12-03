# Proposal

## Why

Spring Boot 3.5 перешёл на ветку, которую Spring прекращает поддерживать: ветка
3.x получает обновления только до конца своего окна, а исправления фреймворка,
касающиеся работы с разорванными SSE-соединениями, приходят в Spring 7. Проект
живёт на Boot 3.5.16, то есть на предпоследней линии перед закрытием поддержки
— обновляться всё равно придётся, и дешевле это сделать сейчас, пока тестов
645 и они зелёные.

Заодно разбор шума в логе показал дефект в самом проекте: обработчик
`@ExceptionHandler(IOException.class)` в `ApiExceptionHandler` ловил не только
отказ диска, но и штатный разрыв SSE-соединения — Spring 7 сообщает о нём
исключением `AsyncRequestNotUsableException`, наследником `IOException`. Ответ
`application/problem+json` в уже открытый поток `text/event-stream` не влезает,
поэтому при каждом отключении клиента в лог попадал стек
`HttpMessageNotWritableException`. Ошибка была не в SSE-издателе.

## What Changes

- Обновление Spring Boot `3.5.16` → `4.2.0`: Spring Framework 7.1, Tomcat 11,
  Hibernate 7.4, Spring Security 7.2, Jackson 3 (`tools.jackson`).
- **BREAKING** для сборки: Boot 4 разделил модули. `spring-boot-starter-web` →
  `spring-boot-starter-webmvc`; авто-конфигурация Flyway вынесена в
  `spring-boot-starter-flyway`; тестовые срезы — в отдельные стартеры
  (`spring-boot-starter-webmvc-test`, `spring-boot-starter-data-jpa-test`,
  `spring-boot-starter-security-test`), `TestRestTemplate` — в
  `spring-boot-restclient`.
- springdoc-openapi `2.8.9` → `3.2.1`: линия 2.x совместима только с Boot 3.
- Gradle wrapper `8.9` → `8.14.8`: Boot 4 требует Gradle 8.14+.
- **BREAKING** для кода: `com.fasterxml.jackson` → `tools.jackson`
  (`ObjectMapper` → `JsonMapper` в `SecurityConfig`), смена пакетов тестовых
  аннотаций и `PostgreSQLContainer` в Testcontainers 2.x.
- Отказ записи вложения получает свой тип `StorageFailureException`. Совет
  ловит его, а не `IOException` целиком: посторонние `IOException`, включая
  разрыв SSE-соединения, уходят контейнеру и больше не превращаются в `500`
  «Не удалось сохранить файл» и стек в логе.
- Поведение системы не меняется: правила, API, схема БД и ответы клиенту те же.

## Capabilities

### New Capabilities

Нет. Изменение техническое: требования `BR-*` не меняются, дельта спек не
нужна — в `.openspec.yaml` стоит `skip_specs: true` (как в
`2026-12-01-reduce-boilerplate`).

### Modified Capabilities

Нет. `BR-WEB-6` («обрыв потока SHALL NOT стирать показанные данные») уже
описывает желаемое поведение; дефект был в реализации, а не в требовании.

## Impact

- `backend/build.gradle.kts`, `backend/gradle/wrapper/gradle-wrapper.properties`
  — версии и имена артефактов.
- `backend/src/main/java/ru/peerflow/config/SecurityConfig.java` — Jackson 3.
- `backend/src/main/java/ru/peerflow/web/ApiExceptionHandler.java` — точечный
  обработчик хранилища.
- Новый `backend/src/main/java/ru/peerflow/shared/storage/StorageFailureException.java`.
- `AvatarStorage`, `ReportStorage`, `AuthService`, `JoinRequestService`,
  `ReportService` и их контроллеры: `throws IOException` убран, наружу идёт
  `StorageFailureException`.
- Все тестовые классы: импорты Jackson 3 и тестовых срезов Boot 4.
- `docs/architecture.md`: стек, раздел realtime, описание обработчиков ошибок.
- Развёртывание: температура Jetty/Tomcat не меняется, но образ собирается
  заново — Boot 4 приносит новый Tomcat 11.
