# Tasks

## 1. Сборка и общие классы

- [x] 1.1 `backend/build.gradle.kts`: Lombok (`compileOnly` + `annotationProcessor`), MapStruct 1.6.3 с `mapstruct-processor`, `lombok-mapstruct-binding:0.2.0`, springdoc-openapi 2.8.9.
- [x] 1.2 Создать `shared/domain/BaseEntity.java` — `@MappedSuperclass`, `id`, единственные в проекте `equals`/`hashCode` по идентификатору с поправкой на прокси Hibernate.
- [x] 1.3 Создать `shared/mapper/BaseMapperConfig.java` — `componentModel = "spring"`, `unmappedTargetPolicy = ERROR`, `unmappedSourcePolicy = IGNORE`.
- [x] 1.4 Создать `config/OpenApiConfig.java` — шапка описания и схема `bearerAuth`; проверить компиляцию (`.\gradlew.bat compileJava`).

## 2. Сущности

- [x] 2.1 Перевести `community` (Community, User, JoinRequest, JoinVote) на `BaseEntity` + `@Getter`/`@Setter`/`@NoArgsConstructor(PROTECTED)`; убрать ручные геттеры, сеттеры, конструктор и `equals`/`hashCode`.
- [x] 2.2 То же для `proposal` (Proposal, DecisionVote, ProposalReaction).
- [x] 2.3 То же для `task` (Task, ClosureVote).
- [x] 2.4 То же для `report` (Report, ReportComment, ReportCommentReaction, ReportReaction, Attachment, BudgetExpense).
- [x] 2.5 То же для `discussion` (Message, Reaction) и `reputation` (ReputationEntry).
- [x] 2.6 То же для `legitimacy` (Candidate, Candidacy, LeaderMandate, LegitimacyEvent); где геттер вычисляет правило — `@Getter(AccessLevel.NONE)` на поле, ручной метод сохранён.
- [x] 2.7 Проверить, что схема БД не изменилась: `@MappedSuperclass` таблицу не создаёт, миграции Flyway не тронуты.

## 3. Бины

- [x] 3.1 Заменить ручные конструкторы на `@RequiredArgsConstructor` в `auth` (AuthService, TokenService, AuthController).
- [x] 3.2 То же в `community` (JoinRequestService, JoinRequestController).
- [x] 3.3 То же в `proposal` (ProposalService, ProposalController), `task` (TaskService, ClosureService, TaskController, ClosureController).
- [x] 3.4 То же в `report` (ReportService, ReportController), `discussion` (DiscussionService, DiscussionController).
- [x] 3.5 То же в `legitimacy` (LegitimacyService, LegitimacyController, TaskLegitimacyController, MyLegitimacyController), `reputation` (ReputationService), `realtime` (EventController).

## 4. Мапперы

- [x] 4.1 `auth/web/mapper/AuthMapper.java` — `User` + активный член + сообщество → `ProfileResponse`; применить в `AuthService`.
- [x] 4.2 `report/web/mapper/ReportMapper.java` — `Attachment` + автор → `AttachmentResponse`, `BudgetExpense` + член → `BudgetExpenseResponse`; адрес скачивания — `default`-метод маппера.
- [x] 4.3 Убедиться, что вычисляемые по `BR-*` поля (счётчики меток, значимость, остаток бюджета) остались в сервисе, а не в маппере.
- [x] 4.4 Проверить, что для остальных ответов маппер не заведён: там `record` собирается напрямую и прослойка была бы лишней.

## 5. Сервер: проверка

- [x] 5.1 `.\gradlew.bat test` — 309 тестов зелёные без правки ожиданий.
- [x] 5.2 `.\gradlew.bat compileJava` — компиляция без предупреждений MapStruct о незамапленных полях.

## 6. Веб-клиент

- [x] 6.1 `web/package.json`: `react-hook-form`, `@hookform/resolvers`, `zod`, devDependency `openapi-typescript`; скрипт `api:types`.
- [x] 6.2 `web/src/shared/ui/components.tsx`: `TextInput` и `TextArea` на `forwardRef` с пробросом `ref` и `aria-invalid` — без этого `register()` не работает.
- [x] 6.3 `web/src/features/auth/RegisterScreen.tsx`: `registrationSchema` на `zod` вместо ручной проверки; `useForm` с `zodResolver`; `formState.errors` / `isSubmitting` вместо семи `useState` и ручного `busy`.
- [x] 6.4 Сохранить контракт экрана: тексты ошибок совпадают с серверными, в каждом сценарии ровно один `role="alert"`.
- [x] 6.5 `npm test` — 106 тестов зелёные; `npm run typecheck` — без ошибок.

## 7. Документация

- [x] 7.1 `docs/architecture.md`: строки `BaseEntity`, `BaseMapperConfig`, `OpenApiConfig` в таблице «Общая часть»; обновлён `build.gradle.kts` в таблице.
- [x] 7.2 `docs/architecture.md`: подраздел «Соглашения кода сервера» — разрешённые аннотации Lombok, `@RequiredArgsConstructor` в бинах, граница MapStruct, `record` для DTO, описание API не пишется руками.
- [x] 7.3 `docs/architecture.md`: раздел «Соглашения веб-клиента» — формы на `react-hook-form` + `zod`, типы API из `/v3/api-docs`; «Принятые технические решения» и «Технологический стек» дополнены.
- [x] 7.4 `backend/README.md`: раздел «Описание API и типы для веб-клиента» — адреса `/swagger-ui/index.html` и `/v3/api-docs`, доступ через `GET /**` (`BR-WEB-1`), команда `npm run api:types`.

## 8. Закрытие

- [x] 8.1 `openspec validate --all --strict` — проходит.
- [x] 8.2 Убедиться, что требования `BR-*` не менялись: дельта не нужна, изменение помечено `skip_specs: true`.
- [x] 8.3 `openspec archive reduce-boilerplate --yes` — change является чистым рефакторингом, требования `BR-*` не менялись.
- [x] 8.4 Сверить `docs/architecture.md` с кодом: `shared/domain/BaseEntity.java`, `shared/mapper/BaseMapperConfig.java`, `config/OpenApiConfig.java`, `auth/web/mapper/AuthMapper.java`, `report/web/mapper/ReportMapper.java` существуют, таблица «Общая часть» и соглашения совпадают.

## Workflow follow-up

- Проверить соответствие кода и соглашений на ревью.
- Архивировать change: `openspec archive reduce-boilerplate --yes`.
