# PeerFlow — устройство системы

Обновлено: 01.12.2026

Этот документ описывает, **как система устроена сейчас**. Не «что нужно
сделать» (это в [`openspec/changes/`](../openspec/changes/)), а «как оно есть на
самом деле». Здесь технический специалист и агент смотрят, где в коде живёт то
или иное правило из [`openspec/specs/`](../openspec/specs/).

**Правило ведения.** После каждой реализации задача не считается закрытой, пока
этот документ не приведён в соответствие: если код изменился — меняем и здесь.
Ссылаемся на ID требований (`BR-…`) из [`openspec/specs/`](../openspec/specs/).

---

## 1. Состояние на сегодня

| Часть | Состояние |
|---|---|
| Веб-клиент | Каталог `web/` — **единственный поддерживаемый клиент** (`BR-CLIENT-1`): те же экраны плюс раздел «Члены» с чужим профилем, адаптивная раскладка для телефона и ПК, сессия в браузере, живые обновления. Раздаётся тем же сервером (`BR-WEB-1`) |
| Мобильное приложение | Заморожено (`BR-CLIENT-1`): код `android/` остаётся в репозитории, но не развивается, не собирается как обязательный шаг и не служит источником требований. Раздел 3 описывает фактическое состояние кода на момент заморозки |
| Сервер | Spring Boot в `backend/`: регистрация, вход, JWT-аутентификация, профиль, заявки на вступление с голосованием членов, предложения с обязательным потолком бюджета, два раздела («Задачи» / «Предложения») со своими адресами и сортировками, голосование «делаем / не делаем», дискуссия с ответами и метками «по делу», передача легитимности, выбор лидера и мандат, цена кандидата и бюджет задачи, репутация, отчёты с вложениями и тратами бюджета, декомпозиция задачи на подзадачи с назначением исполнителя и своей стадией, закрытие задачи голосованием, раздел «Члены» с чужим профилем, SSE-поток событий, раздача веб-клиента. Домены `auth`, `community`, `proposal`, `task`, `subtask`, `discussion`, `relevance`, `legitimacy`, `reputation`, `report`, `realtime` наполнены |
| База данных | PostgreSQL (локальная установка). Flyway накатывает `V1` (база схемы), `V2` (`app_user`, `community`), `V3` (`join_request`, `join_vote`), `V4` (`proposal`), `V5` (`proposal_decision_vote`), `V6` (`message`, `message_reaction`), `V7` (`legitimacy_event`), `V8` (`candidate`, `leader_mandate`), `V9` (`reputation_ledger`), `V10` (`attachment`, `budget_expense`), `V11` (`closure_vote`), `V12` (цена кандидата, бюджет задачи), `V13` (трата привязана к мандату), `V14` (метки `UP`/`DOWN`, `proposal_reaction`), `V15` (`task`), `V16` (`report`, `report_comment`, метки отчётов), `V17` (владение работой переехало на `task_id`, `candidacy`), `V18` (стадии предложения `DISCUSSION`/`ACCEPTED`/`REJECTED`), `V19` (`subtask`), `V20` (отчёт под подзадачей, роль автора отчёта) |
| Realtime | SSE-поток `GET /api/events`: события `MESSAGE_POSTED`, `VOTE_CHANGED`, `REPORT_POSTED`, `TASK_CLOSED`. Подписывается веб-клиент; Android-код содержал своего потребителя SSE и не развивается |
| Тесты | Бэкенд — JUnit 5 на реальном PostgreSQL в контейнере, включая раздачу оболочки и закрытость API; веб — Vitest + Testing Library на фейковом `fetch`. Тесты Android оставлены вместе с кодом и при заморозке не запускаются |
| Развёртывание | Тестовый сервер `https://demiapp.ru:8443/` (Docker, отдельный порт); файлы в `backend/Dockerfile`, `backend/compose.prod.yaml`, `backend/deploy/` |

> MVP собран целиком: человек вносит предложение с обязательным бюджетом,
> видит два раздела («Задачи» и «Предложения») с раздельными
> сортировками и голосует «делаем / не делаем». Голосование закрывается по сроку
> или досрочно — но не первым голосом и без требования кворума. Решение «делаем»
> создаёт задачу: дальше сообщество передаёт легитимность и выбирает лидера
> задачи, лидер публикует отчёты файлами и текстом, распоряжается бюджетом и
> запускает закрытие, а сообщество решает, выполнена ли работа. Большую работу
> лидер дробит на подзадачи любой глубины, назначает исполнителя и сам
> подтверждает их закрытие; это внутренний ход работы и на решение сообщества о
> выполненности задачи не влияет. Остаток легитимности лидера при закрытии
> становится репутацией. Дискуссия и счётчики обновляются по SSE без
> перезагрузки экрана. Порядок аргументов и предложений задают только явные
> метки «по делу»: «вниз» опускает, но ничего не скрывает. Состав сообщества —
> раздел «Члены»: кто в нём, как голосовал и кому передал доверие; порядок
> списка выбирает человек, значения считает сервер.

---

## 2. Общая архитектура

Монорепозиторий из трёх частей:

- **Веб-клиент** (`web/`) — единственный поддерживаемый клиент (`BR-CLIENT-1`).
  React + TypeScript + Vite. Собирается в статику, которую раздаёт сервер: тот
  же origin, что у API, поэтому CORS нет.
- **Сервер** (`backend/`) — Java 21 + Spring Boot 3.5. Хранит состояние,
  считает правила. Реализованы домены `auth` (вход, токены), `community`
  (члены, заявки на вступление, голоса), `proposal` (предложения, потолок
  бюджета, сортировки, голосование «делаем / не делаем»), `task` (работа по
  принятому предложению, лидер, закрытие), `subtask` (дерево подзадач,
  исполнитель, стадии подзадачи), `discussion` (сообщения, метки «по
  делу»), `relevance` (общая шкала значимости и блок ожидания), `legitimacy`
  (доверие, кандидаты, мандат), `reputation` (журнал репутации), `report`
  (отчёты, комментарии, вложения, траты бюджета) и `realtime` (SSE-поток
  событий).
- **Android-приложение** (`android/`) — заморожено (`BR-CLIENT-1`). Код
  Kotlin + Jetpack Compose сохранён, но не развивается; общий с веб-клиентом у
  него только HTTP-контракт. Подробности его устройства — раздел 3.

```
Браузер (web/) ──────────┬──HTTP/JSON──► Сервер (Spring Boot) ──► PostgreSQL
                         │                    │
                         └─ real-time события ┘
```

Веб-клиент приходит с того же адреса: сервер отдаёт `index.html` и ресурсы
сборки, а данные — по `/api/**`. Android-приложение, если его разморозят,
подключается к тому же API и о веб-клиенте не знает.

Правило: **бизнес-правила считает сервер**, клиент их не дублирует. Иначе разные
платформы разойдутся в трактовке.

---

## 3. Клиент (Android) — заморожен

Приложение заморожено (`BR-CLIENT-1`): код остаётся в репозитории и в истории,
но не развивается, не собирается как обязательный шаг и источником требований
не служит. Раздел описывает фактическое состояние кода на момент заморозки —
чтобы при разморозке было видно, что там устроено. Новые правила поведения в
Android не переносятся.

ID требований ниже — те, что действовали на момент заморозки. Часть из них
с тех пор удалена (`BR-LEADER-5`, `BR-LEADER-7`, `BR-LIMIT-1`, `BR-LIFE-5`,
`BR-LIFE-10`): порога удержания мандата и возврата задачи на переголосование
больше нет. Ссылки оставлены как исторические — искать по ним в
[`openspec/specs/`](../openspec/specs/) нечего.

### Рабочий слой (подключён к серверу)

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/data/api/PeerflowApi.kt`](../android/app/src/main/java/ru/peerflow/demo/data/api/PeerflowApi.kt) | Описание HTTP-API Retrofit: регистрация, вход, профиль, заявка, голос, предложения, голосование и метки «по делу», дискуссия, легитимность, отчёт и закрытие задачи | `BR-JOIN-*`, `BR-PRIV-1`, `BR-RANK-4`, `BR-RANK-6`, `BR-VOTE-4`, `BR-DISC-1`–`BR-DISC-3`, `BR-REL-1`, `BR-LIFE-7`, `BR-LIFE-9` |
| [`…/data/api/Dto.kt`](../android/app/src/main/java/ru/peerflow/demo/data/api/Dto.kt) | Транспортные DTO под JSON сервера | — |
| [`…/data/api/EventSource.kt`](../android/app/src/main/java/ru/peerflow/demo/data/api/EventSource.kt) | Потребитель SSE: одно соединение на приложение, переподключение, разбор `event:`/`data:` по строкам | `BR-DISC-1`, `BR-VOTE-4`, `BR-LIFE-7` |
| [`…/data/api/ApiCall.kt`](../android/app/src/main/java/ru/peerflow/demo/data/api/ApiCall.kt) | Единая обёртка вызовов: перевод кодов и тела ошибки в `ApiException` / `NetworkException` | — |
| [`…/data/api/TokenStore.kt`](../android/app/src/main/java/ru/peerflow/demo/data/api/TokenStore.kt) | Хранение JWT между запусками | `BR-JOIN-1` |
| [`…/data/api/AuthInterceptor.kt`](../android/app/src/main/java/ru/peerflow/demo/data/api/AuthInterceptor.kt) | Подстановка `Authorization: Bearer` в каждый запрос | `BR-PRIV-1` |
| [`…/data/model/ProposalModels.kt`](../android/app/src/main/java/ru/peerflow/demo/data/model/ProposalModels.kt) | Модели предложения для экранов: стадия, сортировка, секции, «мой голос», метки «по делу» и значимость | `BR-RANK-4`–`BR-RANK-6`, `BR-REL-2`, `BR-REL-3` |
| [`…/data/model/DiscussionModels.kt`](../android/app/src/main/java/ru/peerflow/demo/data/model/DiscussionModels.kt) | Модели дискуссии: сообщение с ответами, метка «по делу», сортировка, значимость и «ждёт оценки» | `BR-DISC-1`–`BR-DISC-3`, `BR-DISC-5`, `BR-DISC-7`, `BR-REL-1`–`BR-REL-3` |
| [`…/data/model/LegitimacyModels.kt`](../android/app/src/main/java/ru/peerflow/demo/data/model/LegitimacyModels.kt) | Модели легитимности: кандидат, лидер со шкалой удержания, доска задачи, передача доверия, своя легитимность | `BR-LEGIT-2`–`BR-LEGIT-5`, `BR-LEADER-1`–`BR-LEADER-6`, `BR-REP-2` |
| [`…/data/model/ReportModels.kt`](../android/app/src/main/java/ru/peerflow/demo/data/model/ReportModels.kt) | Модели отчёта: файл, трата бюджета, остаток и доля потраченного, готовый к отправке файл, состояние закрытия с долями и «сколько молчит» | `BR-LIFE-7`–`BR-LIFE-9`, `BR-BUDGET-1`, `BR-BUDGET-4`, `BR-BUDGET-5`, `BR-VOTE-5`, `BR-REP-1` |
| [`…/data/repo/Repositories.kt`](../android/app/src/main/java/ru/peerflow/demo/data/repo/Repositories.kt) | Интерфейсы и реализации репозиториев аккаунта, заявки, предложений, дискуссии, легитимности, отчёта и закрытия | `BR-JOIN-2`–`BR-JOIN-5`, `BR-RANK-5`, `BR-RANK-6`, `BR-VOTE-4`, `BR-DISC-1`–`BR-DISC-3`, `BR-REL-1`, `BR-LEGIT-2`–`BR-LEGIT-5`, `BR-LIFE-7`, `BR-LIFE-9` |
| [`…/di/NetworkModule.kt`](../android/app/src/main/java/ru/peerflow/demo/di/NetworkModule.kt), [`…/di/RepositoryModule.kt`](../android/app/src/main/java/ru/peerflow/demo/di/RepositoryModule.kt) | Hilt: клиент HTTP, JSON, репозитории | — |
| [`…/ui/session/SessionViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/session/SessionViewModel.kt) | Единая точка входа: есть токен → профиль, 401 → выход, нет сети → сообщение | `BR-JOIN-1`, `BR-PRIV-1` |
| [`…/ui/auth/LoginScreen.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/auth/LoginScreen.kt), [`LoginViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/auth/LoginViewModel.kt) | Вход по логину и паролю | `BR-JOIN-1` |
| [`…/ui/auth/RegisterScreen.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/auth/RegisterScreen.kt), [`RegisterViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/auth/RegisterViewModel.kt) | Регистрация: логин, пароль, имя, о себе, аватар | `BR-JOIN-1` |
| [`…/ui/auth/CredentialRules.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/auth/CredentialRules.kt) | Правила ввода на клиенте — зеркало серверной валидации, чтобы ошибку было видно до отправки | `BR-JOIN-1` |
| [`…/ui/join/JoinCommunityScreen.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/join/JoinCommunityScreen.kt), [`JoinRequestViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/join/JoinRequestViewModel.kt) | Своя заявка на вступление и её состояние: на рассмотрении, принята, отклонена | `BR-JOIN-2`, `BR-JOIN-3`, `BR-JOIN-4` |
| [`…/ui/join/JoinRequestsScreen.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/join/JoinRequestsScreen.kt), [`JoinRequestsViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/join/JoinRequestsViewModel.kt) | Очередь заявок для действующего члена: прогресс до порога, голос «принять / отклонить» | `BR-JOIN-5`, `BR-VOTE-1`, `BR-VOTE-8`, `BR-LIMIT-3` |
| [`…/ui/join/PendingJoinRequestsViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/join/PendingJoinRequestsViewModel.kt) | Счётчик ожидающих заявок для отметки в шапке главного экрана | `BR-JOIN-5` |
| [`…/feature/proposal/ProposalViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/feature/proposal/ProposalViewModel.kt), [`…/ui/screens/ProposalListScreen.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/screens/ProposalListScreen.kt) | Список предложений двумя секциями, переключение сортировки, заголовок «Ждёт оценки» по флагу с сервера, вход в очередь заявок со счётчиком | `BR-RANK-4`–`BR-RANK-6`, `BR-REL-3`, `BR-JOIN-5` |
| [`…/feature/proposal/NewProposalViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/feature/proposal/NewProposalViewModel.kt), [`…/ui/screens/NewProposalScreen.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/screens/NewProposalScreen.kt) | Внесение предложения: тема, описание, обязательный бюджет | `BR-OVER-2`, `BR-LIFE-1`, `BR-BUDGET-2` |
| [`…/feature/proposal/ProposalDetailViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/feature/proposal/ProposalDetailViewModel.kt), [`…/ui/screens/ProposalDetailScreen.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/screens/ProposalDetailScreen.kt) | Карточка предложения, голосование «делаем / не делаем» со сменой голоса, две стрелки «по делу»; под карточкой — обсуждение | `BR-VOTE-4`, `BR-VOTE-9`–`BR-VOTE-13`, `BR-REL-1`, `BR-RANK-6`, `BR-DISC-1` |
| [`…/feature/discussion/DiscussionViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/feature/discussion/DiscussionViewModel.kt), [`…/ui/components/DiscussionSection.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/components/DiscussionSection.kt) | Дискуссия под предложением: загрузка ветки в готовом порядке, выбор сортировки, отправка сообщения и ответа, две стрелки «по делу», недоступность метки на своём сообщении | `BR-DISC-1`–`BR-DISC-3`, `BR-DISC-5`, `BR-DISC-7`, `BR-REL-1`–`BR-REL-3` |
| [`…/feature/legitimacy/LegitimacyViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/feature/legitimacy/LegitimacyViewModel.kt), [`…/ui/components/LegitimacySection.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/components/LegitimacySection.kt) | Легитимность под задачей: кандидаты, лидер со шкалой удержания, выдвижение, передача и отзыв доверия; профиль — свои передачи и репутация | `BR-LEGIT-2`–`BR-LEGIT-5`, `BR-LEADER-1`, `BR-LEADER-5`, `BR-LEADER-6`, `BR-REP-2` |
| [`…/feature/report/ReportViewModel.kt`](../android/app/src/main/java/ru/peerflow/demo/feature/report/ReportViewModel.kt), [`…/ui/screens/LeaderReportScreen.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/screens/LeaderReportScreen.kt), [`…/ui/screens/CloseTaskScreen.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/screens/CloseTaskScreen.kt) | Отчёт лидера (файлы, журнал трат, остаток бюджета), публикация отчёта с выбором файла, запись траты; голосование «выполнено / нет» и показ перехода легитимности в репутацию | `BR-LIFE-7`–`BR-LIFE-9`, `BR-BUDGET-4`, `BR-BUDGET-5`, `BR-VOTE-5`, `BR-OVER-7`, `BR-OVER-9`, `BR-REP-1` |
| [`…/ui/components/DetailChrome.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/components/DetailChrome.kt) | Общая обвязка внутренних экранов: верхняя панель, центр для загрузки и ошибки, плашка ошибки поверх показанных данных | — |
| [`…/ui/components/AvatarPicker.kt`](../android/app/src/main/java/ru/peerflow/demo/ui/components/AvatarPicker.kt) | Выбор аватара из галереи, отдаёт уже прочитанные байты | `BR-JOIN-1` |
| [`…/MainActivity.kt`](../android/app/src/main/java/ru/peerflow/demo/MainActivity.kt) | Навигация: проверка сессии → вход/регистрация → вступление → приложение | — |

`BASE_URL` приходит из `BuildConfig` (поле `baseUrl` в
[`android/app/build.gradle.kts`](../android/app/build.gradle.kts)); HTTP без TLS
разрешён только в debug-сборке через
[`android/app/src/debug/AndroidManifest.xml`](../android/app/src/debug/AndroidManifest.xml).

### Демо-прототип (без сети)

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| `android/…/data/DemoData.kt` | Данные и модели экрана «боль» в памяти | Заглушка вместо сервера |
| `android/…/ui/screens/PainMessengerScreen.kt` | Экран «боль»: мок мессенджера | Иллюстрация `BR-PROB-1`–`BR-PROB-4` |

Все рабочие экраны (`ProposalListScreen`, `NewProposalScreen`,
`ProposalDetailScreen`, `LeaderReportScreen`, `CloseTaskScreen`,
`ProfileScreen`, очередь заявок) на момент заморозки ходили в реальный API.
Демо-данные остались только для вступительного экрана «боль».

### Соглашения клиента

- ViewModel зависит от **интерфейсов** репозиториев, а не от Retrofit: тесты
  подставляют фейки, сеть в тестах не поднимается.
- Состояние экрана — один `UiState` (`Loading` / `Form` / результат / `Failure`),
  одноразовые события (например «стал членом») — через `Channel` и
  `receiveAsFlow()`, чтобы не срабатывали повторно при пересоздании экрана.
- Валидация проверяет **то же значение**, что уйдёт на сервер: пробелы по краям
  обрезаются до проверки длины.
- `CancellationException` пробрасывается первой, иначе отмена запроса выглядит
  как ошибка пользователю.

### Второй клиент заморожен

Домены MVP реализованы целиком. Приложение заморожено (`BR-CLIENT-1`): оно
вернётся в поддержку, когда веб-клиент стабилизируется и им начнут пользоваться
люди, — вместе с отдельным приложением для iPhone. Что осознанно отложено,
см. спеку [`product-baseline`](../openspec/specs/product-baseline/spec.md):
push-уведомления, офлайн-режим, защита от сговора.

---

## 4. Веб-клиент

Единственный поддерживаемый клиент (`BR-CLIENT-1`). Отдельный каталог `web/`,
тот же API, тот же сервер в качестве хоста. Правила сообщества не дублируются:
клиент показывает присланные разделы, порядок, счётчики, шкалы и остатки
(`BR-WEB-5`).

«Задачи» и «Предложения» — не секции одного списка, а два раздела с разными
адресами (`BR-RANK-5`, `BR-WEB-8`): `/tasks` и `/proposals`. Корень ведёт в
«Задачи» — это первое, что человеку нужно узнать о сообществе. Сортировка
каждого раздела живёт в состоянии своего экрана: переключение разделов и
перезагрузка по прямому адресу её сохраняют, и выбранный порядок одного раздела
не сбрасывает другой. Принятое предложение показывается только в «Задачах» —
фильтр делает сервер, клиент рисует присланное.

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`web/src/app/App.tsx`](../web/src/app/App.tsx) | Маршруты по состоянию сессии: вход и регистрация → заявка → сообщество; два раздела — `/tasks` (корень ведёт сюда) и `/proposals`; подзадача — `/tasks/:taskId/subtasks/:subtaskId` | `BR-WEB-1`, `BR-WEB-4`, `BR-WEB-8` |
| [`web/src/app/AppShell.tsx`](../web/src/app/AppShell.tsx), [`Navigation.tsx`](../web/src/app/Navigation.tsx) | Шапка, навигация, счётчик заявок: «Задачи», «Предложения», «Заявки» (или «Вступление»), «Члены», «Профиль»; одни пункты в нижней панели и в боковой колонке | `BR-WEB-2`, `BR-WEB-13`, `BR-JOIN-5`, `BR-RANK-5` |
| [`web/src/app/index.css`](../web/src/app/index.css) | Токены оформления, точки перелома `720`/`1080`, тёмная тема по системной настройке | `BR-WEB-2` |
| [`web/src/shared/api/client.ts`](../web/src/shared/api/client.ts) | Один `fetch`: `Authorization`, `application/problem+json` → текст ошибки, `401` → выход, файл отчёта скачивается с токеном | `BR-WEB-4`, `BR-WEB-7` |
| [`web/src/shared/api/api.ts`](../web/src/shared/api/api.ts), [`types.ts`](../web/src/shared/api/types.ts) | Точки API и типы — зеркало серверных DTO | `BR-WEB-5` |
| [`web/src/shared/session/SessionProvider.tsx`](../web/src/shared/session/SessionProvider.tsx) | Токен в `localStorage`, профиль при старте, выход с чисткой кэша запросов и склада фото, разлогин по `401` с объяснением, запуск SSE для члена | `BR-WEB-4`, `BR-WEB-6`, `BR-WEB-12` |
| [`web/src/shared/realtime/realtime.ts`](../web/src/shared/realtime/realtime.ts), [`sse.ts`](../web/src/shared/realtime/sse.ts) | Один SSE-поток на вкладку через `fetch`, построчный разбор, переподключение с задержкой | `BR-WEB-6` |
| [`web/src/shared/realtime/useLiveRefresh.ts`](../web/src/shared/realtime/useLiveRefresh.ts) | Подписка экрана: событие инвалидирует его запросы, выбор сортировки сохраняется | `BR-DISC-1`, `BR-VOTE-4`, `BR-LIFE-7` |
| [`web/src/features/auth/`](../web/src/features/auth/) | Вход и регистрация, клиентские подсказки тех же правил, фото одной multipart-формой уже вырезанным квадратом | `BR-JOIN-1`, `BR-WEB-7`, `BR-WEB-9` |
| [`web/src/features/membership/`](../web/src/features/membership/) | Своя заявка и её состояния, очередь заявок с фото заявителя, прогрессом до порога и голосом | `BR-JOIN-4`, `BR-JOIN-5`, `BR-WEB-3`, `BR-WEB-12` |
| [`web/src/features/proposal/`](../web/src/features/proposal/) | Раздел «Предложения» со своей сортировкой, «Ждёт оценки», внесение предложения, карточка с голосом и метками, архив решения после голосования | `BR-RANK-4`–`BR-RANK-6`, `BR-WEB-8`, `BR-OVER-2`, `BR-BUDGET-2`, `BR-VOTE-4`, `BR-VOTE-13`, `BR-REL-1`, `BR-LIFE-2` |
| [`web/src/features/discussion/`](../web/src/features/discussion/) | Дерево сообщений в присланном порядке, ответы, метки «по делу»; решённое предложение — только для чтения | `BR-DISC-1`–`BR-DISC-3`, `BR-DISC-7`, `BR-REL-1`, `BR-LIFE-2` |
| [`web/src/features/legitimacy/`](../web/src/features/legitimacy/) | Кандидаты с ценой и поддержкой, лидер со шкалой поддержки, выдвижение, передача и отзыв доверия — отдельно по предложению и по задаче | `BR-LEGIT-2`–`BR-LEGIT-5`, `BR-LEADER-3`, `BR-LEADER-10`, `BR-BUDGET-8` |
| [`web/src/features/task/`](../web/src/features/task/) | `TaskListScreen` — раздел «Задачи» со своей сортировкой, прогрессом ветки и раскрытием дерева; `TaskScreen` — страница задачи: отчёты в их порядке, файлы со скачиванием через API, комментарии с ответом лидера, готовые `budget`/`spent`/`remaining`, публикация отчёта и траты, дерево подзадач | `BR-TASK-2`, `BR-TASK-3`, `BR-TASK-5`, `BR-RANK-5`, `BR-REPORT-1`, `BR-REPORT-2`, `BR-LIFE-7`, `BR-BUDGET-4`, `BR-BUDGET-5`, `BR-SUB-8` |
| [`web/src/features/subtask/`](../web/src/features/subtask/) | `SubtaskTreeSection` и `SubtaskList`: плоское дерево по `depth`, стадии с сервера, прогресс «закрыто из всего», форма декомпозиции; `SubtaskScreen` — карточка подзадачи с отчётами, метками, файлами и кнопками «заявить готовность» / «подтвердить закрытие» / «вернуть в работу», назначение и снятие исполнителя | `BR-SUB-1`–`BR-SUB-9`, `BR-WEB-3`, `BR-WEB-8`, `BR-DISC-8` |
| [`web/src/features/report/ReportBlock.tsx`](../web/src/features/report/ReportBlock.tsx) | Один отчёт, общий для задачи и подзадачи: текст, файлы, метки, комментарии с ответом ведущего одним уровнем, публикация одной multipart-формой; подпись ведущего задаёт место показа | `BR-LIFE-7`, `BR-REPORT-1`, `BR-REPORT-2`, `BR-SUB-4`, `BR-DISC-8` |
| [`web/src/features/closure/`](../web/src/features/closure/) | `TaskClosureSection` внутри страницы задачи: запуск закрытия лидером, голос «выполнено / нет», переход легитимности в репутацию | `BR-LIFE-8`, `BR-LIFE-9`, `BR-VOTE-5`, `BR-REP-1` |
| [`web/src/shared/ui/components.tsx`](../web/src/shared/ui/components.tsx) | `Avatar` с необязательным фото: при `null`, ошибке загрузки и ошибке декодирования показывает инициалы; `size` — ступень шкалы (`sm` 32 px, `md` 40 px, `lg` 72 px), а не булев флаг | `BR-WEB-12` |
| [`web/src/shared/ui/PersonAvatar.tsx`](../web/src/shared/ui/PersonAvatar.tsx) | Лицо человека в карточке: `PersonAvatar` по признаку фото профиля, `ApplicantAvatar` — по фото заявки до приёма; `PersonName` — имя ссылкой в профиль (`/members/:id`); одна пара «признак + ссылка» на все экраны | `BR-WEB-12`, `BR-WEB-13` |
| [`web/src/shared/ui/avatarCache.ts`](../web/src/shared/ui/avatarCache.ts) | Общий на сессию склад ссылок на фото: один запрос на человека и ревизию, подписка карточек, вытеснение старых записей, очистка при выходе | `BR-PRIV-1`, `BR-WEB-4`, `BR-WEB-12` |
| [`web/src/shared/ui/AvatarPicker.tsx`](../web/src/shared/ui/AvatarPicker.tsx), [`avatarCrop.ts`](../web/src/shared/ui/avatarCrop.ts) | Выбор миниатюры: квадратная область поверх фото, круглая маска-предпросмотр, перемещение серединой, размер — перетаскиванием угла, щипок и клавиатура; расчёт области (`moveCrop`, `resizeCrop`, `zoomCrop`) и вырезка кадра живут в чистом `avatarCrop`. Размер площадки читается `ResizeObserver`, нулевой замер повторяется на следующем кадре, а масштаб никогда не считается нулём — иначе фото и рамка сжались бы в точку и тень рамки залила бы площадку серым | `BR-WEB-2`, `BR-WEB-9` |
| [`web/src/shared/ui/useAvatarUrl.ts`](../web/src/shared/ui/useAvatarUrl.ts) | Хуки `useAvatarUrl` и `useJoinRequestAvatarUrl`: берут ссылку из общего склада, а файл качается по токену через `client.blob`; адрес файла не подставляется в `src` напрямую | `BR-PRIV-1`, `BR-WEB-12` |
| [`web/src/features/members/MembersScreen.tsx`](../web/src/features/members/MembersScreen.tsx) | Раздел «Члены»: одна горизонтальная строка «фото, имя, описание, дата вступления со стажем, репутация», три порядка списка с запоминанием выбора, состояния загрузки, пустоты и ошибки | `BR-JOIN-8`, `BR-WEB-13`, `BR-WEB-14` |
| [`web/src/features/members/MemberProfileScreen.tsx`](../web/src/features/members/MemberProfileScreen.tsx) | Чужой профиль одним запросом: карточка с датой вступления и стажем, дата регистрации аккаунта, репутация, голоса по предложениям, передачи доверия; пустые блоки объяснены | `BR-JOIN-9`, `BR-VOTE-16`, `BR-LEGIT-8`, `BR-WEB-13` |
| [`web/src/shared/format.ts`](../web/src/shared/format.ts) | `formatDate` — дата без времени, `formatTenure` — стаж «дни / месяцы / годы с остатком» по присланной дате; рядом с `formatDateTime`, `formatDeadline`, `plural` | `BR-JOIN-8`, `BR-WEB-5` |
| [`web/src/features/members/memberSort.ts`](../web/src/features/members/memberSort.ts) | Три порядка списка членов (`name`, `joined`, `reputation`) и запись выбора в `localStorage` под `peerflow.members.sort` | `BR-WEB-14` |
| [`web/src/features/profile/`](../web/src/features/profile/) | Профиль на одном агрегате: правка имени и описания, замена и удаление фото, репутация, кому передано доверие со стадией предмета, свои голоса на обсуждении со сроком решения, свои задачи с мандатом лидера, подзадачи, где человек исполнитель | `BR-REP-2`, `BR-LEGIT-2`, `BR-LEGIT-7`, `BR-WEB-10`, `BR-WEB-11`, `BR-VOTE-14`, `BR-VOTE-15`, `BR-LEADER-12`, `BR-SUB-11` |

### Выбор миниатюры

Фото режется в браузере, а не на сервере: сервер принимает готовый квадрат
512×512 и не знает, что было на исходном снимке (`BR-WEB-9`). Пикер
([`AvatarPicker.tsx`](../web/src/shared/ui/AvatarPicker.tsx)) показывает фото
в площадке, поверх неё — **квадратную** область выбора и **круглую** маску того
же размера: человек видит, как кадр будет выглядеть аватаром, ещё до отправки.
Форма хранения — квадрат, форма показа — круг; это одна и та же геометрия,
поэтому круг на экране всегда совпадает с итоговым аватаром.

Арифметика области вынесена в [`avatarCrop.ts`](../web/src/shared/ui/avatarCrop.ts)
(`initialCrop`, `moveCrop`, `resizeCrop`, `zoomCrop`, `cropRect`, `cropSide`):
там же зажимы масштаба и границ, поэтому жест не может увести кадр за фото.
Область двигают за середину, а размер меняют перетаскиванием любого из четырёх
углов: точка захвата — противоположный угол — стоит на месте, сторона квадрата
равна большему смещению по осям. Угол виден точкой 12 px с зоной захвата 28 px,
поэтому жест работает и пальцем; рамка и затемнение не перекрывают ручки.
Площадка не слушает колесо: прокрутка страницы над фото остаётся прокруткой.
Клавиатура дублирует жест — стрелки, `Shift`+стрелки и `+`/`-` с видимым
фокусом (`BR-WEB-2`). На выходе — `File` с квадратным кадром; исходный файл на
сервер не уходит.

### Экран профиля

Профиль — один экран об одном человеке в один момент времени, поэтому он
читает **один** ответ `GET /api/me/overview`, а не собирает блоки отдельными
запросами (`BR-WEB-11`). Блоки: профиль, репутация, «Кому передано доверие»,
«Мои голоса на обсуждении», «Задачи, где я лидер», «Подзадачи, где я
исполнитель». Блоки без данных не исчезают: показывают объяснение, почему там
пусто, — иначе человек не отличит «нет данных» от «не загрузилось».

Статусы и сроки приезжают готовыми (`stage`, `votingStatus`, `decideAt`,
`secondsRemaining`) и показываются как есть (`BR-WEB-5`): клиент не выводит
стадию из дат и не считает остаток сам, иначе экран и сервер разошлись бы на
границе окна голосования. Ошибка сводки не стирает уже показанную карточку:
человек видит причину и может повторить, а не пустой экран.

Правка имени и описания уходит `PATCH /api/auth/me`; если сервер отказал,
прежние значения и введённый текст сохраняются, а причина показывается рядом
(`BR-WEB-10`). Фото меняется и удаляется отдельными запросами
(`POST`/`DELETE /api/me/avatar`), после любого изменения экран
перезапрашивает сводку и профиль в сессии — шапка и профиль не расходятся.
Живые события (`BR-WEB-6`) инвалидируют сводку, поэтому чужой голос или
передача доверия появляются без перезагрузки страницы.

### Раздел «Члены» и чужой профиль

Раздел «Члены» отвечает на вопрос «кто в сообществе» (`BR-JOIN-8`), профиль —
«как участвует этот человек» (`BR-JOIN-9`). Поэтому путей два:
`GET /api/members` отдаёт краткие карточки — фото, имя, описание, дата
вступления и репутация, — а `GET /api/members/{userId}/overview` отдаёт один
профиль: карточку, репутацию, голоса по предложениям (`BR-VOTE-16`) и передачи
доверия (`BR-LEGIT-8`). Список не тянет голоса и доверие: иначе переход в
профиль не приносил бы ничего нового, а экран состава читал бы всю историю
сообщества на каждую строку.

Краткая карточка и подробный профиль — две формы одного человека, но не два
источника правды: обе собирает
[`MemberDirectoryService`](../backend/src/main/java/ru/peerflow/community/service/MemberDirectoryService.java)
из сервисов-владельцев. Он не считает ни репутации, ни голосов, ни передач:
каждый блок приходит от того, кто владеет правилом. Это требование
корректности, а не стиль — закрытие голосования и выбор лидера применяются при
чтении (`BR-VOTE-9`, `BR-LEADER-9`), и приводить данные в актуальное состояние
обязан владелец правила. Поэтому транзакция чужого профиля не `readOnly`: блоки
досчитывают истёкшие голосования, как и в сводке своего профиля.

Видно только действующих членов своего сообщества. Непринятый, удалённый и
человек из другого сообщества дают одинаковый `404` (`BR-PRIV-1`): ответ не
подтверждает даже существование чужого аккаунта. Видимость голосования пока не
настраивается — это осознанно отложено (`BR-LIMIT-8`), поэтому профиль
показывает то же, что видит сообщество на карточке предложения.

Порядок списка — единственное, что клиент упорядочивает сам (`BR-WEB-14`):
по имени, по дате вступления или по репутации, с запоминанием выбора в
`localStorage`. Сами значения (репутация, дата) по-прежнему считает сервер
(`BR-WEB-5`). Поэтому обе величины видны в самой строке: сортировать по дате,
которой человек не видит, нечем проверить. Дата вступления показывается как
`дд.мм.гггг`, а стаж рядом — «в сообществе с 01.10.2026 · 2 месяца» — считает
`formatTenure` из [`shared/format`](../web/src/shared/format.ts): дни до месяца,
месяцы до года, дальше годы с остатком месяцев. Стаж — подпись к присланной
дате, а не правило, поэтому он вычисляется на клиенте; месяц считается как 30
суток, чтобы подпись не тянула за собой календарную арифметику.

Дата регистрации аккаунта — отдельное поле профиля (`registeredAt`), а не
краткой карточки: строка списка не повторяет профиль (`BR-JOIN-9`), и различать
«когда зарегистрировался» и «когда приняли» — дело профиля. Обе даты лежат в
`app_user` (`created_at`, `joined_at`), миграций не потребовалось.

Строка списка — одна горизонтальная карточка (`.member-row` в `index.css`):
крупное фото `lg`, имя с описанием и справа дата со стажем и репутация. Это
`grid` из трёх зон, а не `card card-link row`: `.card-link` объявляет
`flex-direction: column` и стоит в таблице стилей позже `.row`, поэтому такая
комбинация классов рисовала столбец с полями 16 px — отсюда огромные карточки с
пустым местом. Общий `.card-link` не менялся: на карточках предложений и задач
столбец правилен. На узком экране (`720`) подписи уходят под имя, а описание
обрезается до двух строк — полный текст живёт в профиле.

### Фото человека в карточках

Фото показывается везде, где веб-версия называет человека (`BR-WEB-12`): шапка
и профиль, ветка обсуждения, отчёты и комментарии, журнал трат, доска
легитимности, списки предложений и задач, шапка задачи, очередь заявок,
переданное доверие. Формы ответов несут признак наличия фото (`authorHasAvatar`,
`leaderHasAvatar`, `memberHasAvatar`, `hasAvatar`, `recipientHasAvatar`): по нему
клиент либо запрашивает файл, либо сразу рисует инициалы, не делая заведомо
пустой запрос на каждую карточку списка.

Ссылками владеет общий на сессию склад
([`avatarCache.ts`](../web/src/shared/ui/avatarCache.ts)): ключ — вид записи,
человек и ревизия файла. Ветка из двадцати сообщений одного автора даёт один
запрос и один `objectURL`, а не двадцать; карточки подписаны на появление
ссылки, поэтому прокрутка не перезапрашивает кадр. Склад ограничен по числу
записей и очищается при выходе (`BR-WEB-4`), чтобы фото прошлого человека не
осталось следующему вошедшему. `PersonAvatar` и `ApplicantAvatar`
([`PersonAvatar.tsx`](../web/src/shared/ui/PersonAvatar.tsx)) собирают пару
«признак + ссылка» одинаково на всех экранах.

Размер задаёт место показа, а не самый мелкий вариант оформления: `Avatar`
принимает `size` — `md` (40 px, по умолчанию) для карточек и списков, `sm`
(32 px) для шапки приложения и вложенных ответов, `lg` (72 px) для шапки своего
профиля. Ступени живут в `index.css` (`.avatar`, `.avatar-sm`, `.avatar-lg`)
вместе с размером инициалов; файл на сервере — квадрат 512×512, поэтому
увеличение на экране качество не теряет.

Имя человека рядом с фото — ссылка в его профиль (`BR-WEB-13`), кроме очереди
заявок: у заявителя профиля ещё нет (`BR-JOIN-8`), и ссылка вела бы в `404`.
Ссылку рисует `PersonName` из того же [`PersonAvatar.tsx`](../web/src/shared/ui/PersonAvatar.tsx),
поэтому «фото + имя» ведут себя одинаково на всех экранах и не появляются
заново при добавлении новой поверхности.

До приёма заявки фото принадлежит заявке, а не профилю: у неё свой адрес
`GET /api/join-requests/{requestId}/avatar` с тем же доступом, что у списка
заявок, и тем же `no-store` (`BR-PRIV-1`). Профиль заявителя в этот момент ещё
не существует, поэтому `/api/avatars/{userId}` его не отдаст.

### Соглашения веб-клиента

- **Серверные данные** — TanStack Query: кэш, перезапрос при возврате фокуса,
  инвалидация по SSE. Правило «что показать» остаётся на сервере.
- **Формы** — `react-hook-form` + `zod` (`@hookform/resolvers`). Поля становятся
  неуправляемыми, поэтому `TextInput` и `TextArea` пробрасывают `ref`. Правила
  полей описаны схемой `zod` рядом с экраном: подписи полей рисуются из неё,
  а не из состояния — в экране нет `useState` на каждое поле.
  Клиентская схема **повторяет** серверную валидацию и не заменяет её:
  окончательное слово за сервером.
- **Типы API** — `npm run api:types` генерирует `src/shared/api/generated.ts`
  из живого OpenAPI-описания сервера (`/v3/api-docs`). Генерация требует
  запущенного `bootRun`; файл нужен, чтобы расхождение полей ловила сборка
  TypeScript. Ручные типы в `types.ts` пока остаются: в них живут комментарии с
  ID требований и ими пользуется весь клиент, поэтому замена — отдельный шаг,
  а не побочный эффект.
- **Ошибки** — один класс на ответ сервера: человеку показывается `detail`,
  сеть и `401` различаются, поэтому «нет связи» не выглядит как «нет прав».
- **Сессия** — единая точка: ни один экран не решает сам, что делать при
  истечении токена.
- **Доступность** — нативные `button`/`input`/`label`, видимый фокус,
  `aria-pressed` и `aria-current` у переключателей и навигации (`BR-WEB-2`).
- **Тесты** — Vitest + Testing Library; сеть не поднимается, `fetch` и API
  подменяются, поэтому проверяется поведение экрана, а не моки HTTP.

### Дерево подзадач на веб-клиенте

Раздел «Задачи» показывает дерево подзадач по кнопке «раскрыть»
([`TaskListScreen.tsx`](../web/src/features/task/TaskListScreen.tsx), `BR-WEB-8`).
Дерево не приходит вместе со списком: список тянет только два числа прогресса,
а полное дерево каждой задачи — это запрос на строку ради случая, когда
раскроют одну. Поэтому раскрытие запрашивает `GET /api/tasks/{id}/subtasks`.

Ответ — плоский список подзадач с `depth`, стадией и исполнителем
([`SubtaskList.tsx`](../web/src/features/subtask/SubtaskList.tsx)). Клиент рисует
отступ по `depth` и не собирает вложенность сам: иначе порядок и уровни
разъехались бы с серверными (`BR-WEB-5`). Закрытые подзадачи остаются в дереве с
пометкой стадии — история работы не пропадает. Отдельной страницы у дерева нет:
строка ведёт на `SubtaskScreen`, где живут отчёты, комментарии и действия.

### Дальше на веб-клиенте

Push-уведомления, офлайн-режим и PWA осознанно вне MVP. Поведение веб-клиента
записано отдельной спекой — `BR-WEB-1`…`BR-WEB-14`. Мобильные приложения
отложены отдельно (`BR-CLIENT-1`): они вернутся, когда веб-клиент
стабилизируется и им начнут пользоваться люди.

---

## 5. Сервер

### Общая часть

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`backend/build.gradle.kts`](../backend/build.gradle.kts) | Java 21, Spring Boot 3.5.16, Gradle 9.8.2 (wrapper); Lombok, MapStruct, springdoc | Инфраструктура |
| [`backend/…/shared/domain/BaseEntity.java`](../backend/src/main/java/ru/peerflow/shared/domain/BaseEntity.java) | `@MappedSuperclass`: `id` и единственные в проекте `equals`/`hashCode` — по идентификатору и с поправкой на прокси Hibernate | — |
| [`backend/…/shared/mapper/BaseMapperConfig.java`](../backend/src/main/java/ru/peerflow/shared/mapper/BaseMapperConfig.java) | Общие настройки MapStruct: `spring`, `unmappedTargetPolicy = ERROR` | — |
| [`backend/…/config/OpenApiConfig.java`](../backend/src/main/java/ru/peerflow/config/OpenApiConfig.java) | Описание API из контроллеров; `/v3/api-docs` — источник типов для `web/` | — |
| [`backend/…/PeerflowApplication.java`](../backend/src/main/java/ru/peerflow/PeerflowApplication.java) | Точка входа, `@ConfigurationPropertiesScan` | — |
| [`backend/…/config/PeerflowThresholds.java`](../backend/src/main/java/ru/peerflow/config/PeerflowThresholds.java) | Типизированные пороги MVP с проверкой границ, включая окно ожидания оценки `relevanceWindow` | `BR-LIMIT-3`, `BR-LIMIT-5`, `BR-LIMIT-6`, `BR-LIMIT-7` |
| [`backend/…/config/ClockConfig.java`](../backend/src/main/java/ru/peerflow/config/ClockConfig.java) | Бин `Clock`: единственный источник «сейчас» | `BR-VOTE-9` |
| [`backend/…/config/SecurityConfig.java`](../backend/src/main/java/ru/peerflow/config/SecurityConfig.java) | Безопасность: health, `/api/auth/register|login` и оболочка клиента (`GET /**`) открыты; `/api/**` требует JWT; сессий нет | `BR-PRIV-1`, `BR-WEB-1` |
| [`backend/…/config/WebClientConfig.java`](../backend/src/main/java/ru/peerflow/config/WebClientConfig.java) | Раздача собранного клиента из `static/` и SPA-фолбэк на `index.html` для путей роутера; `/api/**` и файлы с расширением не подменяются | `BR-WEB-1` |
| [`backend/…/config/JwtProperties.java`](../backend/src/main/java/ru/peerflow/config/JwtProperties.java), [`JwtConfig.java`](../backend/src/main/java/ru/peerflow/config/JwtConfig.java) | Настройки и бин разбора JWT (HS256) | `BR-JOIN-1` |
| [`backend/…/web/ApiExceptionHandler.java`](../backend/src/main/java/ru/peerflow/web/ApiExceptionHandler.java) | Перевод доменных исключений в `ProblemDetail` с русским текстом | — |
| [`backend/src/main/resources/application.yml`](../backend/src/main/resources/application.yml) | Рабочие умолчания БД для локальной разработки, JPA `validate`, Flyway, Actuator, секрет JWT, `relevance-window: PT5H` | `BR-LIMIT-7` |
| [`backend/src/main/resources/application-local.yml.example`](../backend/src/main/resources/application-local.yml.example) | Шаблон локального переопределения настроек БД | — |
| [`backend/…/support/PostgresTestBase.java`](../backend/src/test/java/ru/peerflow/support/PostgresTestBase.java) | База интеграционных тестов: настоящий PostgreSQL в контейнере, настройки подставляет `@ServiceConnection` | — |
| `backend/README.md` | Как настроить локальный PostgreSQL и запустить сервер | — |

### Соглашения кода сервера

Правило одно: **строка кода должна говорить о поведении**. Всё, что ничего не
сообщает о домене — конструкторы, геттеры, перенос полей, — отдаётся
генерации.

- **Lombok в сущностях** — `@Getter`, `@Setter`, `@NoArgsConstructor(PROTECTED)`.
  Никаких `@Data`, `@Builder`, `@EqualsAndHashCode`: `equals`/`hashCode`
  унаследованы от [`BaseEntity`](../backend/src/main/java/ru/peerflow/shared/domain/BaseEntity.java),
  иначе ломается работа с прокси Hibernate. Геттер, за которым стоит правило
  (`isActiveMember()`, `remainingBudget()`), пишется руками и закрывает
  сгенерированный через `@Getter(AccessLevel.NONE)` на этом поле — тогда
  видно, что поле вычисляется, а не хранится.
- **Lombok в сервисах и контроллерах** — только `@RequiredArgsConstructor` на
  `final`-полях. Внедрение через конструктор остаётся, но 12 строк присваивания
  не пишутся.
- **MapStruct** — для ответов, где поля просто переносятся
  ([`AuthMapper`](../backend/src/main/java/ru/peerflow/auth/web/mapper/AuthMapper.java),
  [`ReportMapper`](../backend/src/main/java/ru/peerflow/report/web/mapper/ReportMapper.java)).
  Если ответ требует вычисления (`BR-*`: «может ли смотреть отчёт», «сколько
  осталось бюджета», «по делу ли метка»), он собирается в сервисе вручную:
  маппер с `if` прячет правило от того, кто ищет его по спеке.
  `unmappedTargetPolicy = ERROR` в [`BaseMapperConfig`](../backend/src/main/java/ru/peerflow/shared/mapper/BaseMapperConfig.java)
  не даёт новому полю ответа молча приехать клиенту как `null`.
- **DTO — `record`.** Неизменяемы, без геттеров, с `jakarta.validation` на
  компонентах. Lombok для них не нужен и не применяется.
- **OpenAPI** — не пишется руками. `/v3/api-docs` собирается из контроллеров
  и DTO, поэтому не может устареть отдельно от кода; `web/` берёт из него типы.

### Домен `auth`

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/auth/service/AuthService.java`](../backend/src/main/java/ru/peerflow/auth/service/AuthService.java) | Регистрация и вход: проверка занятости логина, сверка пароля, выпуск токена; правка своего профиля `updateProfile` — частичное тело, `null` означает «не менять», пустое имя отклоняется | `BR-JOIN-1`, `BR-JOIN-6` |
| [`…/auth/service/TokenService.java`](../backend/src/main/java/ru/peerflow/auth/service/TokenService.java) | Подпись и разбор JWT (HS256), срок жизни токена | `BR-JOIN-1` |
| [`…/auth/web/AuthController.java`](../backend/src/main/java/ru/peerflow/auth/web/AuthController.java) | `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/auth/me`, `PATCH /api/auth/me` (правка имени и описания; логин не меняется) | `BR-JOIN-1`, `BR-JOIN-6` |
| [`…/auth/web/dto/`](../backend/src/main/java/ru/peerflow/auth/web/dto) | Запросы регистрации, входа и правки профиля (`UpdateProfileRequest`), ответ с токеном и профилем (`ProfileResponse.hasAvatar` — признак наличия фото) | `BR-JOIN-1`, `BR-JOIN-6`, `BR-WEB-12` |
| [`…/auth/web/MyAvatarController.java`](../backend/src/main/java/ru/peerflow/auth/web/MyAvatarController.java) | `POST /api/me/avatar` (замена своего фото), `DELETE /api/me/avatar` (удаление), `GET /api/avatars/{userId}` (отдача файла действующему члену сообщества) | `BR-JOIN-7`, `BR-PRIV-1`, `BR-WEB-12` |
| [`…/auth/service/AvatarNotFoundException.java`](../backend/src/main/java/ru/peerflow/auth/service/AvatarNotFoundException.java) | Единый `404` для «фото нет» и «чужое сообщество» — ответы неразличимы (`BR-PRIV-1`) | `BR-PRIV-1` |
| [`…/auth/web/MyOverviewController.java`](../backend/src/main/java/ru/peerflow/auth/web/MyOverviewController.java) | `GET /api/me/overview` — сводка экрана профиля одним ответом: профиль, репутация, передачи доверия, свои открытые голоса, свои задачи с мандатом лидера, подзадачи, где я исполнитель | `BR-WEB-11`, `BR-REP-2`, `BR-LEGIT-2`, `BR-VOTE-14`, `BR-LEADER-12`, `BR-SUB-11` |
| [`…/auth/service/ProfileOverviewService.java`](../backend/src/main/java/ru/peerflow/auth/service/ProfileOverviewService.java) | Склейка блоков сводки из сервисов-владельцев; для не-члена сообщества отдаёт профиль и пустые списки | `BR-WEB-11`, `BR-SUB-11` |
| [`…/auth/web/dto/MyOverviewResponse.java`](../backend/src/main/java/ru/peerflow/auth/web/dto/MyOverviewResponse.java) | Форма сводки: `profile`, `reputation`, `delegations`, `openVotes`, `leaderTasks`, `executingSubtasks` | `BR-WEB-11`, `BR-SUB-11` |
| [`…/proposal/web/dto/MyOpenVoteResponse.java`](../backend/src/main/java/ru/peerflow/proposal/web/dto/MyOpenVoteResponse.java), [`…/legitimacy/web/dto/MyLeaderTaskResponse.java`](../backend/src/main/java/ru/peerflow/legitimacy/web/dto/MyLeaderTaskResponse.java), [`…/subtask/web/dto/MyExecutingSubtaskResponse.java`](../backend/src/main/java/ru/peerflow/subtask/web/dto/MyExecutingSubtaskResponse.java) | Строки блоков «мои голоса на обсуждении», «мои задачи лидера» и «подзадачи, где я исполнитель» | `BR-VOTE-14`, `BR-VOTE-15`, `BR-LEADER-12`, `BR-SUB-11` |
| [`…/community/service/AvatarStorage.java`](../backend/src/main/java/ru/peerflow/community/service/AvatarStorage.java) | Сохранение файла аватара на диск, в БД — только путь; ревизия в имени файла при каждой замене, проверка типа и размера; `StoredAvatar` — путь и имя файла для отдачи | `BR-PRIV-2`, `BR-JOIN-7`, `BR-WEB-7`, `BR-WEB-12` |

### Домен `community`

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/community/domain/Community.java`](../backend/src/main/java/ru/peerflow/community/domain/Community.java) | Сообщество (в MVP одно) | `BR-JOIN-2` |
| [`…/community/domain/User.java`](../backend/src/main/java/ru/peerflow/community/domain/User.java), [`UserStatus.java`](../backend/src/main/java/ru/peerflow/community/domain/UserStatus.java) | Аккаунт, профиль, статус членства; `updateProfile` держит инварианты имени и описания (непустое имя, до 100 и 1000 символов), `updateAvatarPath` — путь к своему фото или `null` | `BR-JOIN-1`, `BR-JOIN-6`, `BR-JOIN-7`, `BR-PRIV-2` |
| [`…/community/domain/JoinRequest.java`](../backend/src/main/java/ru/peerflow/community/domain/JoinRequest.java), [`JoinVote.java`](../backend/src/main/java/ru/peerflow/community/domain/JoinVote.java), [`JoinRequestStatus.java`](../backend/src/main/java/ru/peerflow/community/domain/JoinRequestStatus.java) | Агрегат заявки: сама заявка и её голоса | `BR-JOIN-4`, `BR-JOIN-5`, `BR-VOTE-8` |
| [`…/community/service/JoinRequestService.java`](../backend/src/main/java/ru/peerflow/community/service/JoinRequestService.java) | Подача заявки, голосование, подсчёт порога, досрочное отклонение | `BR-JOIN-3`–`BR-JOIN-5`, `BR-LIMIT-3` |
| [`…/community/web/JoinRequestController.java`](../backend/src/main/java/ru/peerflow/community/web/JoinRequestController.java) | `POST /api/join-requests`, `GET /api/join-requests/mine`, `POST /api/join-requests/{id}/votes`, `GET /api/join-requests/{id}/avatar` (фото заявки до приёма) | `BR-JOIN-2`–`BR-JOIN-5`, `BR-WEB-12` |
| [`…/community/repo/JoinRequestRepository.java`](../backend/src/main/java/ru/peerflow/community/repo/JoinRequestRepository.java), [`UserRepository.java`](../backend/src/main/java/ru/peerflow/community/repo/UserRepository.java), [`CommunityRepository.java`](../backend/src/main/java/ru/peerflow/community/repo/CommunityRepository.java) | Доступ к данным, подсчёт действующих членов, поиск ожидающей заявки; `findAllForCommunity` — действующие члены сообщества одним запросом | `BR-JOIN-4`, `BR-JOIN-8` |
| [`…/community/service/MemberDirectoryService.java`](../backend/src/main/java/ru/peerflow/community/service/MemberDirectoryService.java) | Список состава с репутацией (два запроса, без N+1) и чужой профиль одним ответом; блоки берёт у владельцев правил, отказ на непринятого и чужое сообщество | `BR-JOIN-8`, `BR-JOIN-9`, `BR-VOTE-16`, `BR-LEGIT-8` |
| [`…/community/service/MemberNotFoundException.java`](../backend/src/main/java/ru/peerflow/community/service/MemberNotFoundException.java) | Единый `404` для «нет такого человека» и «чужое сообщество» (`BR-PRIV-1`) | `BR-JOIN-9`, `BR-PRIV-1` |
| [`…/community/web/MemberDirectoryController.java`](../backend/src/main/java/ru/peerflow/community/web/MemberDirectoryController.java) | `GET /api/members`, `GET /api/members/{userId}/overview` | `BR-JOIN-8`, `BR-JOIN-9`, `BR-WEB-13` |
| [`…/community/web/dto/MemberSummaryResponse.java`](../backend/src/main/java/ru/peerflow/community/web/dto/MemberSummaryResponse.java), [`MemberProfileResponse.java`](../backend/src/main/java/ru/peerflow/community/web/dto/MemberProfileResponse.java) | Краткая карточка (фото, имя, описание, дата вступления, репутация) и профиль (карточка, дата регистрации аккаунта, репутация, голоса, передачи доверия) | `BR-JOIN-8`, `BR-JOIN-9`, `BR-WEB-13` |

**Правило профиля.** Своё имя, описание и фото человек правит сам, без
голосования (`BR-JOIN-6`, `BR-JOIN-7`). Логин — часть входа, а не визитка,
поэтому правкой профиля не меняется (`BR-JOIN-1`). Частичное тело `PATCH`
трактуется так: отсутствующее поле — «не менять», пустая строка описания —
«стереть», пустая строка имени — ошибка клиента. Проверки живут в домене
([`User.updateProfile`](../backend/src/main/java/ru/peerflow/community/domain/User.java)),
а не только в DTO: те же инварианты нужны любому будущему вызывающему.

**Хранение и отдача фото.** В БД лежит только относительный путь (`app_user.avatar_path`),
сам файл — на диске под `peerflow.storage.root` в каталоге `avatars/`. Имя файла
содержит ревизию — `<userId>-<ревизия>.<ext>`, поэтому каждая замена даёт новый
путь: старый URL перестаёт отдавать чужое фото даже при кэше на промежуточном
слое. Ревизия монотонна в пределах процесса (`AvatarStorage.nextRevision`),
две замены подряд не могут совпасть по имени. Старый файл удаляется только
после коммита транзакции: если удалять раньше, откат оставил бы профиль со
ссылкой на несуществующий файл. Отдача (`GET /api/avatars/{userId}`) требует
токена и закрыта для чужих сообществ (`BR-PRIV-1`); ответ помечен
`Cache-Control: private, no-store` и `Content-Disposition: inline`, чтобы фото
не оседало в общих кэшах. Отсутствие фото и чужое сообщество дают одинаковый
`404`: по ответу нельзя узнать, есть ли у человека фото. Принимаются только
`png`, `jpg`, `jpeg`, `webp` — отказ по типу и размеру приходит `400` с
человеческим текстом (`BR-WEB-7`).

**Фото заявки.** Пока заявку не приняли, её фото — отдельный файл
(`join_request.avatar_path`), а не фото профиля: у заявителя профиля ещё нет.
Поэтому у него свой адрес — `GET /api/join-requests/{requestId}/avatar`.
Доступ тот же, что у списка заявок (`BR-PRIV-1`): действующий член сообщества,
в которое подана заявка; остальным — тот же `404`, что и при отсутствии файла.
Ответ помечен `Cache-Control: private, no-store` и `Content-Disposition: inline`.
После приёма фото переносится в профиль, и карточка заявки уходит из очереди.

**Сводка профиля.** `GET /api/me/overview` — один ответ на весь экран: `profile`
(тот же `ProfileResponse`, что у `GET /api/auth/me`), `reputation`, `delegations`,
`openVotes`, `leaderTasks`. Профиль — один момент времени (`BR-WEB-11`), поэтому
экран не собирается из пяти параллельных запросов: голосование могло закрыться
между ответами, и блоки противоречили бы друг другу.

Сверку сроков агрегатор не выполняет. Она остаётся у владельца правила:
[`ProposalService.myOpenVotes`](../backend/src/main/java/ru/peerflow/proposal/service/ProposalService.java)
зовёт свой `closeExpired`, [`TaskService.myLeaderTasks`](../backend/src/main/java/ru/peerflow/task/service/TaskService.java)
зовёт `reconcile` на каждой задаче. [`ProfileOverviewService`](../backend/src/main/java/ru/peerflow/auth/service/ProfileOverviewService.java)
только складывает готовые блоки — поэтому новый потребитель не может забыть
порядок «сверка → чтение», потому что порядок живёт в одном месте.

Блок «мои голоса» содержит только обсуждения, где человек уже проголосовал
(`BR-VOTE-14`): сторона, текущий перевес, `decideAt` и неотрицательный
`secondsRemaining` (`BR-VOTE-15`). Остаток считает сервер: клиент не выводит
срок из дат (`BR-WEB-5`). Блок «мои задачи лидера» содержит задачи в работе с
действующим мандатом: поддержка, бюджет лидера и момент вступления
(`BR-LEADER-12`). Передачи доверия приходят в той же форме, что у
`GET /api/me/legitimacy`, — со стадией предмета и признаком открытого закрытия.
Не-член сообщества получает профиль и пустые списки: экран не ошибается, а
показывает, что поводов ещё нет.

### Домен `proposal`

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/proposal/domain/Proposal.java`](../backend/src/main/java/ru/peerflow/proposal/domain/Proposal.java), [`ProposalStage.java`](../backend/src/main/java/ru/peerflow/proposal/domain/ProposalStage.java) | Агрегат предложения: бюджет, стадия `DISCUSSION`/`ACCEPTED`/`REJECTED`, голоса, метки «по делу»; фабрика `create` требует действующего члена и положительный бюджет; `react` запрещает метку своего предложения и запись после решения | `BR-LIFE-1`, `BR-LIFE-2`, `BR-BUDGET-2`, `BR-VOTE-1`, `BR-REL-1`, `BR-TASK-1` |
| [`…/proposal/domain/ProposalReaction.java`](../backend/src/main/java/ru/peerflow/proposal/domain/ProposalReaction.java) | Метка «по делу» на предложении: одна на человека, вид `UP` / `DOWN` | `BR-REL-1`, `BR-RANK-6` |
| [`…/proposal/domain/DecisionVote.java`](../backend/src/main/java/ru/peerflow/proposal/domain/DecisionVote.java), [`DecisionTally.java`](../backend/src/main/java/ru/peerflow/proposal/domain/DecisionTally.java) | Голос «делаем / не делаем» и сводка голосов | `BR-VOTE-4`, `BR-VOTE-13` |
| [`…/proposal/domain/VotingRules.java`](../backend/src/main/java/ru/peerflow/proposal/domain/VotingRules.java), [`VotingOutcome.java`](../backend/src/main/java/ru/peerflow/proposal/domain/VotingOutcome.java) | Правило закрытия голосования: срок, досрочное закрытие при активности и перевесе, отказ без голосов | `BR-VOTE-9`–`BR-VOTE-12`, `BR-LIMIT-5`, `BR-LIMIT-6` |
| [`…/proposal/service/ProposalService.java`](../backend/src/main/java/ru/peerflow/proposal/service/ProposalService.java) | Создание, список предложений без решения со своими сортировками, карточка, голосование, метки «по делу», один `now` на список; ленивое закрытие истёкших голосований; при `ACCEPT` — создание задачи и перенос кандидатур (ровно одной); `memberVotes` — голоса конкретного человека по предложениям сообщества со сверкой сроков на чтении | `BR-OVER-2`, `BR-RANK-4`–`BR-RANK-6`, `BR-VOTE-4`, `BR-VOTE-16`, `BR-REL-1`–`BR-REL-3`, `BR-TASK-1` |
| [`…/proposal/web/dto/MemberVoteResponse.java`](../backend/src/main/java/ru/peerflow/proposal/web/dto/MemberVoteResponse.java) | Строка блока «голоса по предложениям»: предложение, тема, стадия, сторона, перевес, состояние голосования, срок и задача | `BR-VOTE-16`, `BR-WEB-13` |
| [`…/proposal/service/ProposalSort.java`](../backend/src/main/java/ru/peerflow/proposal/service/ProposalSort.java) | Разбор параметра `sort`: `relevant`, `budget`, `new`; неизвестное значение — ошибка клиента | `BR-RANK-4` |
| [`…/proposal/web/ProposalController.java`](../backend/src/main/java/ru/peerflow/proposal/web/ProposalController.java) | `GET /api/proposals?sort=`, `GET /api/proposals/{id}`, `POST /api/proposals`, `POST /api/proposals/{id}/votes`, `POST /api/proposals/{id}/marks`; только предложения без решения — задачи живут на своём адресе | `BR-OVER-2`, `BR-RANK-5`, `BR-RANK-6`, `BR-VOTE-4`, `BR-REL-1` |
| [`…/proposal/repo/ProposalRepository.java`](../backend/src/main/java/ru/peerflow/proposal/repo/ProposalRepository.java) | Запросы с `fetch join` голосов: список по сообществу и стадиям, карточка | `BR-RANK-5` |

### Домен `task` (работа по принятому предложению)

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/task/domain/Task.java`](../backend/src/main/java/ru/peerflow/task/domain/Task.java), [`TaskStage.java`](../backend/src/main/java/ru/peerflow/task/domain/TaskStage.java) | Отдельный агрегат работы: ссылка на предложение, потолок, цена лидера, стадия `IN_WORK`/`CLOSED`; `openClosure`, `abortClosure`, `assignTaskBudget`, `close`; закрытие не в работе запрещено | `BR-TASK-1`, `BR-TASK-2`, `BR-TASK-4`, `BR-TASK-5`, `BR-LIFE-8` |
| [`…/task/domain/ClosureVote.java`](../backend/src/main/java/ru/peerflow/task/domain/ClosureVote.java), [`ClosureTally.java`](../backend/src/main/java/ru/peerflow/task/domain/ClosureTally.java) | Голос «выполнено / нет» и его сводка по задаче | `BR-LIFE-9`, `BR-VOTE-5` |
| [`…/task/service/TaskService.java`](../backend/src/main/java/ru/peerflow/task/service/TaskService.java) | Список задач в работе и карточка: прогресс подзадач из агрегата, приведение легитимности и закрытия при чтении; флаги `leader` и `canDecompose` для текущего человека | `BR-TASK-2`, `BR-TASK-3`, `BR-TASK-4`, `BR-SUB-8` |
| [`…/task/service/ClosureService.java`](../backend/src/main/java/ru/peerflow/task/service/ClosureService.java) | Запуск закрытия лидером, голосование, итог, начисление репутации, сброс голосов при смене лидера | `BR-LIFE-8`, `BR-LIFE-9`, `BR-VOTE-5`, `BR-REP-1` |
| [`…/task/service/TaskSort.java`](../backend/src/main/java/ru/peerflow/task/service/TaskSort.java) | Разбор параметра `sort`: `price`, `new`; `comparator()` — nulls last для задач без лидера, тай-брейк по дате создания; неизвестное значение — ошибка клиента | `BR-RANK-4`, `BR-RANK-5` |
| [`…/task/web/TaskController.java`](../backend/src/main/java/ru/peerflow/task/web/TaskController.java), [`ClosureController.java`](../backend/src/main/java/ru/peerflow/task/web/ClosureController.java) | `GET /api/tasks?sort=`, `GET /api/tasks/{id}`, `GET/POST /api/tasks/{id}/closure`, `POST /api/tasks/{id}/closure/votes` | `BR-TASK-3`, `BR-RANK-5`, `BR-LIFE-8`, `BR-LIFE-9`, `BR-VOTE-5` |

**Правило задачи.** Предложение отвечает на вопрос «делать ли», задача — «как
идёт работа» (`BR-TASK-1`). Задача создаётся тем же действием, что и решение
«делаем», и ровно одна на предложение: это держит `UNIQUE (proposal_id)`, а не
проверка в сервисе, поэтому повторное применение решения при чтении списка не
плодит дубли (`BR-TASK-1`). Отклонённое предложение задачи не создаёт.

Задача остаётся в работе, пока сообщество её не закроет (`BR-TASK-4`): конец
мандата лидера не возвращает задачу на переголосование и не требует нового
решения «делаем». Закрытая задача только читается — отчёты, комментарии и итог
видны, новые отчёты, комментарии, метки, траты и голоса не принимаются
(`BR-TASK-5`).

### Домен `subtask` (дерево работы внутри задачи)

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/subtask/domain/Subtask.java`](../backend/src/main/java/ru/peerflow/subtask/domain/Subtask.java) | Подзадача: задача, родитель (дерево любой глубины), заголовок, описание, явный исполнитель (`null` — действующий лидер), стадия, время создания/заявки/закрытия; `claim`, `confirmClose`, `returnToWork`, `executor()` | `BR-SUB-1`, `BR-SUB-2`, `BR-SUB-3`, `BR-SUB-5` |
| [`…/subtask/domain/SubtaskStage.java`](../backend/src/main/java/ru/peerflow/subtask/domain/SubtaskStage.java) | Три стадии `IN_WORK` / `ON_REVIEW` / `CLOSED` и подпись для человека | `BR-SUB-5` |
| [`…/subtask/domain/SubtaskTree.java`](../backend/src/main/java/ru/peerflow/subtask/domain/SubtaskTree.java) | Обход дерева в порядке «родитель раньше ребёнка» и проставление `depth` | `BR-SUB-1`, `BR-SUB-8` |
| [`…/subtask/repo/SubtaskRepository.java`](../backend/src/main/java/ru/peerflow/subtask/repo/SubtaskRepository.java) | Выборка дерева задачи, прогресс одним `group by task_id, stage` на список задач, подзадачи исполнителя для сводки профиля | `BR-SUB-8`, `BR-SUB-11` |
| [`…/subtask/service/SubtaskAccess.java`](../backend/src/main/java/ru/peerflow/subtask/service/SubtaskAccess.java) | Кто есть кто: `leaderOf(task)`, `isExecutor`, `isLead`; «ведущий» = исполнитель или действующий лидер задачи | `BR-SUB-2`, `BR-SUB-3`, `BR-SUB-4` |
| [`…/subtask/service/SubtaskService.java`](../backend/src/main/java/ru/peerflow/subtask/service/SubtaskService.java) | Создание, назначение и снятие исполнителя, заявка готовности, подтверждение, возврат в работу, чтение дерева и карточки; проверка стадии задачи по корню; `myExecutingSubtasks` | `BR-SUB-1`–`BR-SUB-9`, `BR-SUB-11` |
| [`…/subtask/web/SubtaskController.java`](../backend/src/main/java/ru/peerflow/subtask/web/SubtaskController.java) | `GET /api/tasks/{taskId}/subtasks`, `GET …/{subtaskId}`, `POST …/subtasks`, `PUT …/{subtaskId}/executor`, `POST …/{subtaskId}/claim`, `POST …/close`, `POST …/reopen` | `BR-SUB-1`–`BR-SUB-5`, `BR-SUB-8` |

**Зачем отдельная сущность.** Задача — обещание сообществу, подзадача — способ
его выполнить (`BR-SUB-1`). Шаги работы не должны становиться решениями
сообщества: иначе каждая мелочь шла бы через голосование, а лидер терял бы
возможность работать. Поэтому у подзадачи своё дерево, свой исполнитель и своя
стадия, а политика сообщества (кто ведёт задачу, выполнена ли она) остаётся на
задаче.

**Три стадии, а не две.** `IN_WORK` → `ON_REVIEW` → `CLOSED` (`BR-SUB-5`).
Без «на проверке» заявление исполнителя и подтверждение лидера были бы одним
действием, и правило «лидер закрывает только заявленную подзадачу» нечем
проверить. При закрытии подзадачи лидер не наследует право объявить задачу
выполненной (`BR-RISK-2`): выполненность решает сообщество по `BR-OVER-9`.

**Пустой исполнитель значит лидера.** `subtask.executor_id = NULL` читается как
«исполняет действующий лидер задачи» (`BR-SUB-3`). Это не «исполнителя нет»:
пока у задачи есть лидер, работа над подзадачей не висит в воздухе. Поэтому
`SubtaskResponse` отдаёт и `executorId`, и `executorAssigned` — клиент
показывает, назначен человек явно или исполняет по мандату.

**Заморозка по корню.** Действия над подзадачей смотрят на стадию задачи, а не
на свою (`BR-SUB-9`): закрытая задача переводит всю ветку в режим чтения.
Каскадно ставить детям `CLOSED` нельзя — при решении «не выполнено» задачу
возвращают в работу, и восстанавливать прежние стадии пришлось бы по истории.
Поэтому режим чтения клиент берёт из признака `frozen` в ответе, а не из стадии
подзадачи: подзадача в работе и подзадача в закрытой задаче выглядят одинаково,
а ведут себя по-разному.

**Один прогресс на список.** Числа «закрыто из всего» для раздела задач
считаются одним агрегатным запросом `group by task_id, stage` (`BR-SUB-8`), а не
обходом деревьев: список из десятков задач иначе делал бы запрос на строку.

**Чего у подзадачи нет.** У неё нет своего бюджета, цены и остатка (`BR-SUB-6`):
траты по-прежнему пишет только действующий лидер задачи, и выполняются они в
бюджете задачи (`BR-BUDGET-4`). Исполнитель не получает денежного рычага через
подзадачу — иначе цена лидера и потолок бюджета перестали бы что-то значить.
Закрытие подзадачи не начисляет репутацию и не трогает мандат (`BR-SUB-7`):
репутация остаётся следом закрытия задачи (`BR-REP-1`), а подзадача — только
стадией.

**Подзадача не удаляется.** Действия «удалить» нет ни у лидера, ни у
исполнителя (`BR-SUB-10`): отменённая работа должна остаться историей, а её
закрытие и возврат идут теми же переходами стадий (`BR-SUB-5`). Удаление
утащило бы за собой отчёты, а вместе с ними — след работы и трат.

### Домен `relevance` (значимость и очередь внимания)

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/relevance/domain/Relevance.java`](../backend/src/main/java/ru/peerflow/relevance/domain/Relevance.java) | Значимость как пара «ждёт оценки + перевес меток» и общий компаратор `ORDER`: неоценённое выше, затем по убыванию значимости, при равенстве — по возрастанию даты создания | `BR-REL-2`, `BR-REL-3`, `BR-LIMIT-7` |
| [`…/relevance/domain/RelevanceMark.java`](../backend/src/main/java/ru/peerflow/relevance/domain/RelevanceMark.java) | Вид метки: `UP` («по делу»), `DOWN` («не по делу»); третьего состояния нет | `BR-REL-1` |
| [`…/config/PeerflowThresholds.java`](../backend/src/main/java/ru/peerflow/config/PeerflowThresholds.java) | `relevanceWindow` — окно ожидания оценки, умолчание `PT5H` | `BR-LIMIT-7` |

### Где живёт правило значимости

Одна шкала для сообщений и предложений: значимость = «вверх» минус «вниз»,
неоценённое (ровно ноль меток) стоит выше оценённых, пока не истекло окно от
`created_at`. Ключ порядка собирает [`Relevance`](../backend/src/main/java/ru/peerflow/relevance/domain/Relevance.java),
потребители его не дублируют: сообщения — через `MessageOrder`, предложения —
через `ProposalService.comparatorFor`. Клиент приходящий порядок не
пересортировывает, а флаг `waitingForReview` использует только как повод
нарисовать заголовок секции. Сами правила — в спеке
[`relevance`](../openspec/specs/relevance/spec.md).

### Домен `discussion`

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/discussion/domain/Message.java`](../backend/src/main/java/ru/peerflow/discussion/domain/Message.java) | Сообщение под предложением: текст, автор, родитель для ответа; метки — часть агрегата, `react` запрещает метку своего сообщения | `BR-DISC-1`, `BR-DISC-3`, `BR-REL-1` |
| [`…/discussion/domain/Reaction.java`](../backend/src/main/java/ru/peerflow/discussion/domain/Reaction.java) | Метка члена на сообщении: `UP` или `DOWN`, ровно одна на человека | `BR-REL-1` |
| [`…/discussion/domain/MessageOrder.java`](../backend/src/main/java/ru/peerflow/discussion/domain/MessageOrder.java) | Порядок сообщений: `relevant` (компаратор из `Relevance`) и `NEWEST` | `BR-DISC-5`, `BR-DISC-7`, `BR-REL-2` |
| [`…/discussion/service/DiscussionService.java`](../backend/src/main/java/ru/peerflow/discussion/service/DiscussionService.java) | Создание сообщения и ответа, метки, сборка дерева; один `now` на ветку, скрытия нет | `BR-DISC-1`–`BR-DISC-3`, `BR-DISC-6`, `BR-DISC-7`, `BR-REL-1` |
| [`…/discussion/service/MessageSort.java`](../backend/src/main/java/ru/peerflow/discussion/service/MessageSort.java) | Разбор параметра `sort`: `relevant`, `new`; неизвестное значение — ошибка клиента | `BR-DISC-5` |
| [`…/discussion/web/DiscussionController.java`](../backend/src/main/java/ru/peerflow/discussion/web/DiscussionController.java) | `GET/POST /api/proposals/{id}/messages`, `POST /api/messages/{id}/reactions` | `BR-DISC-1`–`BR-DISC-3`, `BR-REL-1` |
| [`…/discussion/repo/MessageRepository.java`](../backend/src/main/java/ru/peerflow/discussion/repo/MessageRepository.java) | Ветка с авторами и метками одним запросом | `BR-DISC-1` |

### Где живёт правило дискуссии

Порядок и вложенность считает сервер, клиент показывает дерево как есть.
Компаратор — `MessageOrder.relevant(now, window)`; метка «вниз» только опускает
аргумент. Ответ приходит одним списком `messages` — счётчика скрытых больше нет.
Сами правила — в спеке [`discussion`](../openspec/specs/discussion/spec.md).

### Домен `legitimacy` (легитимность и лидер)

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/legitimacy/domain/LegitimacyEvent.java`](../backend/src/main/java/ru/peerflow/legitimacy/domain/LegitimacyEvent.java), [`LegitimacyEventKind.java`](../backend/src/main/java/ru/peerflow/legitimacy/domain/LegitimacyEventKind.java) | Событие журнала «передал / отозвал»; `seq` (identity) задаёт порядок, а не время | `BR-LEGIT-2`, `BR-LEGIT-5` |
| [`…/legitimacy/domain/LegitimacyStanding.java`](../backend/src/main/java/ru/peerflow/legitimacy/domain/LegitimacyStanding.java) | Свёртка журнала в текущее состояние: кому передано, кто поддерживает кандидата, сколько всего передано | `BR-LEGIT-3`, `BR-LEGIT-6` |
| [`…/legitimacy/domain/Candidate.java`](../backend/src/main/java/ru/peerflow/legitimacy/domain/Candidate.java) | Кандидат в лидеры конкретной задачи и его цена | `BR-LEADER-1`, `BR-LEADER-8`, `BR-BUDGET-8` |
| [`…/legitimacy/domain/Candidacy.java`](../backend/src/main/java/ru/peerflow/legitimacy/domain/Candidacy.java) | Кандидатура по предложению, пока задачи ещё нет; при решении «делаем» переезжает в `candidate` | `BR-LEADER-1`, `BR-LEADER-2`, `BR-TASK-1` |
| [`…/legitimacy/domain/LeaderElection.java`](../backend/src/main/java/ru/peerflow/legitimacy/domain/LeaderElection.java) | Выбор лидера: поддержка → репутация → дата вступления → id | `BR-LEGIT-4`, `BR-REP-4` |
| [`…/legitimacy/domain/LeaderMandate.java`](../backend/src/main/java/ru/peerflow/legitimacy/domain/LeaderMandate.java), [`MandateEndReason.java`](../backend/src/main/java/ru/peerflow/legitimacy/domain/MandateEndReason.java) | Мандат лидера: изначальная поддержка, завершение по `OVERTAKEN` / `UNSUPPORTED` / `TASK_CLOSED` | `BR-LEADER-3`, `BR-LEADER-9`, `BR-LEADER-10`, `BR-LIFE-9` |
| [`…/legitimacy/service/LegitimacyService.java`](../backend/src/main/java/ru/peerflow/legitimacy/service/LegitimacyService.java) | Передача и отзыв доверия, выдвижение по предложению и по задаче, доска (`proposalId`/`taskId`), выбор лидера и обгон при чтении, личная легитимность; `legitimacyOf` — та же форма для другого члена (`BR-LEGIT-8`) | `BR-LEGIT-1`–`BR-LEGIT-8`, `BR-LEADER-1`–`BR-LEADER-11` |
| [`…/legitimacy/web/LegitimacyController.java`](../backend/src/main/java/ru/peerflow/legitimacy/web/LegitimacyController.java), [`TaskLegitimacyController.java`](../backend/src/main/java/ru/peerflow/legitimacy/web/TaskLegitimacyController.java), [`MyLegitimacyController.java`](../backend/src/main/java/ru/peerflow/legitimacy/web/MyLegitimacyController.java) | `GET/POST/DELETE /api/proposals/{id}/legitimacy`, `POST …/candidates`, то же для `/api/tasks/{id}/legitimacy`, `GET /api/me/legitimacy` | `BR-LEGIT-2`–`BR-LEGIT-7`, `BR-REP-2` |
| [`…/legitimacy/repo/`](../backend/src/main/java/ru/peerflow/legitimacy/repo) | Журнал по задаче и сразу по нескольким задачам, кандидатуры предложения, кандидаты задачи, мандаты | `BR-LEGIT-3` |
| [`…/reputation/domain/ReputationEntry.java`](../backend/src/main/java/ru/peerflow/reputation/domain/ReputationEntry.java), [`ReputationService.java`](../backend/src/main/java/ru/peerflow/reputation/service/ReputationService.java) | Журнал репутации и её сумма; причина `TASK_CLOSED`, начисление на `task_id` | `BR-REP-1`, `BR-REP-2`, `BR-REP-4` |

**Правило легитимности.** Легитимность — не «голос», а право распоряжаться
своей долей решения по одной задаче (`BR-LEGIT-1`): передал — значит твой голос
учитывается вместе с голосом кандидата. Поэтому журнал только дописывается
(`DELEGATE` / `REVOKE`), а текущее состояние — последнее событие по паре «задача
+ член». Порядок задаёт `seq`, а не время: передача и отзыв в одну миллисекунду
иначе упорядочивались бы случайно.

Передача себе запрещена (`BR-LEGIT-5`): «передать себе» — это и есть текущее
состояние, отдельного события не нужно. Повторная передача тому же кандидату и
отзыв без передачи в журнал не пишутся — двойное нажатие не создаёт истории.

**Форма профильной передачи.** `GET /api/me/legitimacy` отдаёт
`DelegationResponse` на каждую задачу и каждое предложение, а не на каждую
передачу: строка есть и там, где доверие осталось у себя (`recipientId` = `null`),
иначе «не передавал» выглядело бы как «предметов нет». Ровно одно из полей
`taskId` / `proposalId` заполнено — клиенту нужно знать, куда вести по ссылке.

Стадия предмета приходит **подписью в строке** (`stage`), а не перечислением
(`BR-LEGIT-7`). Стадий две и они из разных доменов: `TaskStage` у задачи,
`ProposalStage` у предложения. Общий тип ради одного бейджа заставил бы клиент
сводить два перечисления к одной подписи, то есть выводить статус самому —
этого не разрешает `BR-WEB-5`. Поэтому `LegitimacyService` кладёт в поле
`task.getStage().label()` или `proposal.getStage().label()`. Рядом идёт
`closureOpen` — признак идущего голосования о закрытии (`BR-LIFE-8`); у
предложения и у закрытой задачи он `false`.

**Кандидатура до задачи.** Выдвинуться можно ещё на обсуждении, когда задачи
нет (`BR-LEADER-1`, `BR-LEADER-2`). Такая кандидатура живёт в `candidacy` с
`proposal_id`, а `candidate` закреплён за `task_id`: у строки один владелец, а
не два необязательных. При решении «делаем» строки копируются в `candidate`
задачи, и переданное доверие продолжает действовать уже по задаче
(`BR-LEGIT-2`).

**Правило лидера.** Лидер — кандидат, за которым больше всего переданной
легитимности; при равенстве — больше репутации, затем раньше вступивший, затем
меньший id (`LeaderElection`, `BR-LEGIT-4`, `BR-REP-4`). Порога удержания
больше нет (`BR-LIMIT-1` удалено): мандат кончается обгоном или концом
поддержки. Обгон — только при **строго большей** поддержке (`BR-LEADER-9`):
равная поддержка оставляет действующего лидера, иначе двое с одинаковой
поддержкой выбивали бы друг друга при каждом чтении. При обгоне прежний мандат
завершается с `OVERTAKEN`, цена нового лидера становится бюджетом задачи, а
голоса закрытия сбрасываются — прошлый круг относился к другому исполнителю
(`BR-OVER-9`).

Нулевая поддержка завершает мандат с `UNSUPPORTED` (`BR-LEADER-10`), а задача
остаётся в работе без лидера: голосование «делаем / не делаем» заново не
открывается (`BR-TASK-4`), и сообщество не решает повторно, нужна ли задача.

Выбор лидера и проверка мандата происходят **при чтении** карточки, списка и
голосования (`TaskService`, `ProposalService` зовут
`LegitimacyService.reconcile`): планировщика в MVP нет, а итог —
детерминированная функция от данных. Действующий мандат у задачи ровно один —
это держит частичный уникальный индекс `uk_leader_mandate_active`; обгон
поэтому завершает старый мандат и сбрасывает его на диск до вставки нового,
иначе индекс отклонил бы вторую действующую строку.

### Домен `report` (отчёт, вложения, траты бюджета)

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/report/domain/Report.java`](../backend/src/main/java/ru/peerflow/report/domain/Report.java) | Отчёт под задачей или под подзадачей: текст, файлы или то и другое; ровно один владелец (`task_id` xor `subtask_id`), `ownerTask()`, снимок роли автора `authorRole` | `BR-LIFE-7`, `BR-REPORT-1`, `BR-SUB-4` |
| [`…/report/domain/ReportComment.java`](../backend/src/main/java/ru/peerflow/report/domain/ReportComment.java) | Комментарий под отчётом; ответ ведущего — ровно один уровень (`parent_id`); ведущий проверяется по владельцу отчёта | `BR-REPORT-2`, `BR-DISC-8`, `BR-SUB-4` |
| [`…/report/domain/ReportAuthorRole.java`](../backend/src/main/java/ru/peerflow/report/domain/ReportAuthorRole.java) | Кем автор был в момент публикации: `LEADER` или `EXECUTOR`; снимок, а не текущий мандат | `BR-SUB-4` |
| [`…/report/domain/ReportReaction.java`](../backend/src/main/java/ru/peerflow/report/domain/ReportReaction.java), [`ReportCommentReaction.java`](../backend/src/main/java/ru/peerflow/report/domain/ReportCommentReaction.java) | Метки «по делу» на отчёте и комментарии: только счётчики, порядок отчётов не меняют | `BR-REL-1`, `BR-REL-4` |
| [`…/report/domain/Attachment.java`](../backend/src/main/java/ru/peerflow/report/domain/Attachment.java) | Файл отчёта: отчёт, автор, путь на диске, имя, тип, размер | `BR-LIFE-7` |
| [`…/report/domain/BudgetExpense.java`](../backend/src/main/java/ru/peerflow/report/domain/BudgetExpense.java) | Одна трата бюджета задачи: кто, сколько, на что и в рамках какого мандата | `BR-BUDGET-4`, `BR-BUDGET-7` |
| [`…/report/service/ReportStorage.java`](../backend/src/main/java/ru/peerflow/report/service/ReportStorage.java) | Запись файла на диск, белый список расширений, лимит 10 МБ | `BR-LIFE-7`, `BR-BUDGET-5` |
| [`…/report/service/ReportService.java`](../backend/src/main/java/ru/peerflow/report/service/ReportService.java) | Публикация отчёта под задачей и под подзадачей (текст и/или файл в одной транзакции), чтение отчётов, остаток бюджета, запись траты, комментарии и метки, выдача файла; право на отчёт даёт `SubtaskAccess` | `BR-LIFE-7`, `BR-REPORT-1`, `BR-REPORT-2`, `BR-BUDGET-4`, `BR-BUDGET-5`, `BR-SUB-4`, `BR-SUB-6` |
| [`…/report/web/ReportController.java`](../backend/src/main/java/ru/peerflow/report/web/ReportController.java) | `GET /api/tasks/{id}/report`, `POST /api/tasks/{id}/reports` (multipart), `GET /api/tasks/{taskId}/subtasks/{subtaskId}/report`, `POST …/reports`, `POST /api/tasks/{id}/expenses`, `POST /api/reports/{id}/comments`, `POST /api/reports/{id}/marks`, `POST /api/reports/{id}/comments/{commentId}/marks`, `GET /api/attachments/{id}` | `BR-LIFE-7`, `BR-REPORT-2`, `BR-BUDGET-4`, `BR-PRIV-1`, `BR-SUB-4` |

**Правило отчёта.** Отчёт — отдельная запись под задачей или под подзадачей, а
не «что угодно под ними» (`BR-LIFE-7`, `BR-SUB-4`): текст больше не смешивается
с обсуждением предложения, и сообщество отличает исполнителя от комментатора.
Отчёт без текста и без файла не создаётся. Под задачей его публикует действующий
лидер, под подзадачей — исполнитель или действующий лидер задачи (`SubtaskAccess`).
Текст и файл уходят одной multipart-формой, чтобы «отчёт с чеком» не распадался
на два запроса, второй из которых может не дойти. Файл пишется на диск **до**
записи в БД: при недоступном диске в базе не остаётся битого вложения.

У отчёта ровно один владелец: `report.task_id` xor `report.subtask_id`, и это
держит `CHECK` в базе, а не только сервис. Второй владелец понадобился, потому
что «отчёт о работе» — одно правило с одной механикой (файлы, метки,
комментарии, порядок по дате), а место показа разное. Роль автора хранится
снимком в `report.author_role` (`LEADER`/`EXECUTOR`): к моменту чтения мандат
мог смениться, а отчёт остаётся отчётом того, кто его написал. Поэтому роль
автора не выводится из текущего состояния задачи.

Порядок отчётов фиксирован датой создания (`BR-REPORT-1`): метки «по делу» —
только счётчики и место отчёта не меняют (`BR-REL-4`). Поэтому у отчётов свои
таблицы меток, а не общая шкала значимости: иначе внутри правила значимости
пришлось бы делать исключение «этот вид не сортировать».

**Правило комментария.** Комментарий принадлежит конкретному отчёту и имеет
непустой текст (`BR-REPORT-2`). Ответ даёт только ведущий отчёта и ровно одним
уровнем (`BR-DISC-8`): под отчётом задачи ведущий — её действующий лидер, под
отчётом подзадачи — её исполнитель или действующий лидер задачи (`BR-SUB-4`).
Вложенность — два уровня, а не произвольное дерево; порядок комментариев внутри
уровня задан значимостью. Комментировать и ставить метки может любой член, пока
задача в работе; в закрытой задаче всё только читается (`BR-TASK-5`,
`BR-SUB-9`).

**Правило бюджета.** Бюджет в MVP виртуальный — это учёт, а не касса
(`BR-BUDGET-1`): траты пишутся журналом `budget_expense`, остаток считается
сервером как `max(0, бюджет − потрачено)` и приходит готовым числом. Считать
его на клиенте значило бы иметь два разных остатка на двух экранах. Тратить
может только действующий лидер (`BR-BUDGET-4`, `BR-LEGIT-4`), и трата не может
превысить остаток.

**Две суммы вместо одной.** У задачи две разные величины, и путать их нельзя:
`task.ceiling` — **потолок**, утверждённый сообществом (`BR-BUDGET-2`,
`BR-BUDGET-3`), он не меняется никогда; `task.task_budget` — **цена
действующего лидера** (`BR-LIFE-6`), которую тот назвал при выдвижении
(`BR-BUDGET-8`). Кандидат задаёт цену в `candidate.price`, и она не может
превышать потолок; при выдаче мандата цена победителя становится
`task.task_budget`. Пока лидера нет, бюджет задачи пуст, а отчёт показывает
потолок как ожидаемый бюджет (`BR-BUDGET-10`) — тратить всё равно некому.

**Траты принадлежат мандату.** `budget_expense.mandate_id` привязывает трату к
попытке выполнить задачу, а не к задаче целиком. Поэтому после смены лидера
(`BR-BUDGET-7`) остаток считается заново от цены нового лидера, а траты
прошлого остаются в журнале как история: деньги действительно были потрачены,
но новый лидер не наследует чужой счёт без решения сообщества.

### Домен `realtime` (живые обновления)

| Место в коде | Что делает | Отношение к требованиям |
|---|---|---|
| [`…/realtime/EventType.java`](../backend/src/main/java/ru/peerflow/realtime/EventType.java) | Виды событий: `MESSAGE_POSTED`, `VOTE_CHANGED`, `REPORT_POSTED`, `TASK_CLOSED` | `BR-DISC-1`, `BR-VOTE-4`, `BR-LIFE-7` |
| [`…/realtime/ProposalEvent.java`](../backend/src/main/java/ru/peerflow/realtime/ProposalEvent.java) | Событие: вид, задача, время. Данных задачи нет — клиент перезапрашивает экран | `BR-DISC-1` |
| [`…/realtime/EventPublisher.java`](../backend/src/main/java/ru/peerflow/realtime/EventPublisher.java) | Подписки в памяти процесса с привязкой к сообществу, публикация после коммита транзакции | `BR-PRIV-1`, `BR-DISC-1` |
| [`…/realtime/EventController.java`](../backend/src/main/java/ru/peerflow/realtime/EventController.java) | `GET /api/events` (`text/event-stream`), только действующему члену сообщества | `BR-PRIV-1` |

**Правило realtime.** Поток односторонний: сервер говорит «что изменилось», а
клиент перезапрашивает экран. Данные в событие не кладутся — иначе клиент
показывал бы устаревшую копию, а формат события пришлось бы менять вместе с
форматом ответов. Событие публикуется **после коммита**: отправленное раньше
приглашало бы клиента прочитать то, чего в базе ещё нет. Подписка привязана к
сообществу, поэтому события чужого сообщества не утекают даже как «что-то
произошло» (`BR-PRIV-1`). `REPORT_POSTED` и `TASK_CLOSED` несут `taskId`, а не
`proposalId`: после разделения клиент перезапрашивает задачу, а не предложение
(`BR-TASK-1`, `BR-REPORT-1`). In-memory достаточно, пока сервер один; при
переходе к нескольким узлам меняется только `EventPublisher`.

### Где живёт правило голосования

Правило закрытия — одна функция от времени и голосов
(`VotingOutcome.evaluate`), поэтому итог одинаков при чтении списка, открытии
карточки и голосовании. Закрытия «по расписанию» нет: планировщика в MVP нет, а
итог детерминирован, поэтому он пересчитывается в момент чтения. Порядок
проверок, пороги и условия досрочного закрытия — в спеке
[`voting`](../openspec/specs/voting/spec.md).

Голос один на человека; повторное нажатие меняет сторону, а не добавляет голос.
Уникальный индекс `(proposal_id, voter_id)` держит это на уровне БД, а не только
в коде.

### Где живёт правило закрытия задачи

Закрытие — отдельное голосование (`closure_vote`), а не переиспользование
голосов «делаем / не делаем»: вопрос другой. Правила голосования общие
(`VotingOutcome`/`VotingRules`). Лидер лишь открывает процедуру
(`ClosureService`), решает сообщество. Ответ «не выполнено» возвращает задачу в
работу с очищенными голосами; обгон лидера тоже сбрасывает голоса прошлого
круга (`BR-OVER-9`). Закрытая задача только читается (`BR-TASK-5`), и
голосование «делаем / не делаем» по ней заново не открывается (`BR-TASK-4`).
При закрытии остаток легитимности лидера становится репутацией; защита от
повторного начисления — уникальный индекс `uk_reputation_ledger_task`, а не
проверка в коде. Обойдённый лидер репутацию не получает (`BR-LEADER-11`). Само
правило — в спеке [`task-closure`](../openspec/specs/task-closure/spec.md).

Декомпозиция в это правило не входит (`BR-RISK-2`): закрытые подзадачи —
внутренний ход работы лидера, а не доказательство выполнения. `ClosureService`
не смотрит на дерево подзадач вовсе, поэтому «все подзадачи закрыты» не
приближает задачу к закрытию и не заменяет голосование сообщества.

### Где живёт правило порога вступления

Порог считает только сервер: `requiredAccepts = max(1,
ceil(активныеЧлены × joinAcceptRatio))`, `joinAcceptRatio` по умолчанию `0.30`.
Деление — `BigDecimal` с `RoundingMode.CEILING`, чтобы дробный порог не «терял»
голос. Заявитель в счёт не входит: по своей заявке он не голосует, а сразу
после принятия сам становится активным членом — без вычета порог вырос бы от её
же принятия. Правило — в спеке
[`membership`](../openspec/specs/membership/spec.md).

Голоса идемпотентны: частичный уникальный индекс
`uk_join_request_pending_applicant WHERE status = 'PENDING'` не даёт завести
вторую ожидающую заявку, а пара «заявка + голосующий» — проголосовать дважды.

Подключение к БД: **локально установленный PostgreSQL**. В `application.yml`
прописаны рабочие умолчания для локальной разработки —
`jdbc:postgresql://localhost:5432/peerflow`, пользователь `usr`. Они
переопределяются переменными окружения (`PEERFLOW_DB_URL`,
`PEERFLOW_DB_USERNAME`, `PEERFLOW_DB_PASSWORD`) или файлом
`application-local.yml` (в `.gitignore`, шаблон —
`application-local.yml.example`). Схему создаёт и меняет только Flyway,
Hibernate её сверяет (`ddl-auto=validate`). Если PostgreSQL недоступен,
сервер не стартует (fail-fast) — это осознанное поведение, оно описано в
[`backend/README.md`](../backend/README.md).

Структура пакетов — по доменам, слои внутри домена:

- **Существующие домены:** `auth` (вход и токены), `community` (члены,
  заявки, голоса), `proposal` (предложения, потолок бюджета, голосование по
  решению), `task` (работа по принятому предложению: лидер, бюджет, закрытие),
  `subtask` (дерево подзадач, исполнитель, стадии подзадачи), `discussion`
  (сообщения, метки «по делу»), `relevance` (общая шкала значимости и очередь
  внимания), `legitimacy` (доверие, кандидаты, мандат), `reputation` (журнал
  репутации), `report` (отчёты, комментарии, вложения, траты бюджета),
  `realtime` (SSE-поток событий); общая конфигурация — `config`, сквозные
  HTTP-ошибки — `web`.
- **Слои внутри домена:** `web` (HTTP + DTO), `service` (правила), `domain`
  (сущности и перечисления), `repo` (доступ к данным).
- **Миграции БД:** Flyway, по одной на домен.

### Схема БД и миграции

Единственный источник схемы — Flyway: файлы в
`backend/src/main/resources/db/migration`, имена `V<номер>__<тема>.sql`.
Flyway накатывает неприменённое до старта контекста Spring и ведёт историю в
таблице `flyway_schema_history`; применённые файлы не редактируются (Flyway
сверяет контрольную сумму — изменение ломает старт). Hibernate схему не
создаёт: `spring.jpa.hibernate.ddl-auto=validate`, расхождение сущностей и
таблиц — ошибка старта, а не автоправка.

| Миграция | Что создаёт | Требования |
|---|---|---|
| `V1__baseline.sql` | Расширение `pgcrypto` → функция `gen_random_uuid()`: основа UUID-ключей всех доменных таблиц | `BR-PRIV-2` |
| `V2__user_community.sql` | `app_user` (логин, хеш пароля, имя, «о себе», путь к аватару, статус, сообщество) и `community` (название) | `BR-JOIN-1`, `BR-JOIN-2`, `BR-PRIV-2` |
| `V3__join_request.sql` | `join_request` (заявитель, «о себе», путь к аватару, статус, время решения) и `join_vote` (голос члена), частичный уникальный индекс ожидающей заявки | `BR-JOIN-4`, `BR-JOIN-5`, `BR-VOTE-8` |
| `V4__proposal.sql` | `proposal` (автор, сообщество, тема, описание, бюджет, стадия, время создания и решения), проверки «бюджет > 0» и допустимой стадии, индекс по сообществу и стадии | `BR-LIFE-1`, `BR-BUDGET-2`, `BR-BUDGET-3` |
| `V5__decision_vote.sql` | `proposal_decision_vote` (предложение, голосующий, «за/против», время голоса и изменения), уникальность пары «предложение + голосующий» | `BR-VOTE-4`, `BR-VOTE-13` |
| `V6__discussion.sql` | `message` (предложение, автор, родитель, текст, время) и `message_reaction` (сообщение, член, вид, время создания и изменения), уникальность пары «сообщение + член», проверка «текст не пустой» | `BR-DISC-1`–`BR-DISC-3` |
| `V7__legitimacy.sql` | `legitimacy_event` (задача, член, кандидат, вид, время) с колонкой `seq` для порядка, индекс по `(proposal_id, seq)`; триггер запрещает `UPDATE` | `BR-LEGIT-2`, `BR-LEGIT-3`, `BR-LEGIT-5` |
| `V8__leader.sql` | `candidate` (задача + член, уникальность пары), `leader_mandate` (изначальная поддержка, начало, конец и причина), частичный уникальный индекс действующего мандата, `proposal.voting_opened_at` | `BR-LEADER-1`, `BR-LEADER-3` |
| `V9__reputation.sql` | `reputation_ledger` (член, задача, очки, причина), уникальность начисления на задачу, триггер запрещает `UPDATE` | `BR-REP-1`, `BR-REP-4` |
| `V10__report.sql` | `attachment` (задача, автор, путь, имя, тип, размер, время; проверки непустых размера/пути/имени) и `budget_expense` (задача, член, сумма, пояснение, время; проверка «сумма > 0») | `BR-LIFE-7`, `BR-BUDGET-4` |
| `V11__closure.sql` | `closure_vote` (задача, голосующий, «выполнено/нет», время создания и изменения), уникальность пары «задача + голосующий»; `proposal.closure_opened_at` | `BR-LIFE-9`, `BR-VOTE-5` |
| `V12__candidate_price.sql` | `candidate.price` (цена кандидата, «> 0»), `proposal.task_budget` (бюджет текущего мандата, «> 0 или пусто»); существующим строкам цена проставляется из потолка | `BR-BUDGET-2`, `BR-BUDGET-3`, `BR-BUDGET-8`, `BR-LEADER-1` |
| `V13__expense_mandate.sql` | `budget_expense.mandate_id` (мандат, в рамках которого сделана трата) с внешним ключом и индексом; существующие траты привязываются к действовавшему мандату | `BR-BUDGET-4`, `BR-BUDGET-7` |
| `V14__relevance_marks.sql` | Метки переведены на две стрелки: строки `message_reaction` удалены (старые `MINUS`/`SPAM` не отображаются в новую шкалу), ограничение `ck_message_reaction_kind` заменено на `('UP', 'DOWN')`; создана `proposal_reaction` (предложение, член, вид, время) с уникальностью пары «предложение + член» и индексом по предложению | `BR-REL-1`, `BR-REL-2`, `BR-RANK-6` |
| `V15__task.sql` | `task` (предложение `UNIQUE`, сообщество, стадия, цена лидера, время создания, решения и начала закрытия), проверки стадии и бюджета, индекс по `(community_id, stage, created_at)`; задачи переносятся из принятых предложений | `BR-TASK-1`, `BR-TASK-2`, `BR-TASK-4`, `BR-TASK-5`, `BR-BUDGET-3` |
| `V16__reports.sql` | `report` (задача, автор, текст, время) с индексом по `(task_id, created_at)`, `report_comment` (отчёт, автор, родитель, непустой текст), `report_reaction` и `report_comment_reaction`, `attachment.report_id`; текст и файлы прежних отчётов становятся строками `report` через `legacy_attachment_id` | `BR-LIFE-7`, `BR-REPORT-1`, `BR-REPORT-2`, `BR-DISC-8`, `BR-REL-1`, `BR-REL-4` |
| `V17__move_ownership.sql` | `candidacy` для выдвижения по предложению; `candidate`, `leader_mandate`, `closure_vote`, `budget_expense` и `reputation_ledger` переведены с `proposal_id` на `task_id`; строки перенесены, `NOT NULL` выставлен после | `BR-LEADER-1`, `BR-LEADER-9`, `BR-BUDGET-3`, `BR-BUDGET-4`, `BR-LIFE-9`, `BR-REP-1` |
| `V18__proposal_stages.sql` | `IN_WORK`/`CLOSED` предложения переведены в `ACCEPTED`, `CHECK` стадий сужен до `DISCUSSION`/`ACCEPTED`/`REJECTED`, удалены `proposal.task_budget` и `proposal.closure_opened_at` | `BR-LIFE-2`, `BR-LIFE-4`, `BR-TASK-1`, `BR-BUDGET-3` |
| `V19__subtask.sql` | `subtask` (задача, родитель self-FK, заголовок, описание, исполнитель nullable, стадия, время создания/заявки/закрытия), проверки непустых заголовка и описания и допустимой стадии, индексы `(task_id, parent_id, created_at)` и `executor_id` | `BR-SUB-1`–`BR-SUB-3`, `BR-SUB-5`, `BR-SUB-8`, `BR-SUB-11` |
| `V20__report_owner.sql` | `report.task_id` стал nullable, добавлены `report.subtask_id` (FK) и `report.author_role` с проверкой; `CHECK` «ровно один владелец», индекс `(subtask_id, created_at)` | `BR-LIFE-7`, `BR-SUB-4` |

Соглашения для последующих миграций:

- Первичные ключи — `uuid` со значением по умолчанию `gen_random_uuid()`.
- Время — `timestamptz`, приложение пишет в UTC (`hibernate.jdbc.time_zone=UTC`),
  в API — ISO-8601.
- Удаление аккаунта — не `DELETE`, а пометка статуса (`BR-PRIV-2`).


Ниже — заметки о решениях, которые уже приняты и должны соблюдаться.

### Модель данных (набросок)

Таблицы без пометки — уже существуют и накатаны миграциями; с пометкой
«план» — появятся вместе со своими доменами.

| Таблица | Назначение | Требования |
|---|---|---|
| `app_user` | Аккаунт, профиль, статус | `BR-JOIN-*`, `BR-PRIV-2` |
| `community` | Сообщество (в MVP одно) | `BR-JOIN-2` |
| `join_request`, `join_vote` | Заявки на вступление и голоса | `BR-JOIN-4`, `BR-JOIN-5`, `BR-VOTE-8` |
| `proposal` | Предложение: стадия `DISCUSSION`/`ACCEPTED`/`REJECTED`, потолок бюджета (`budget`) | `BR-LIFE-1`, `BR-BUDGET-2`, `BR-LIFE-4` |
| `task` | Работа по принятому предложению: стадия, цена лидера, время решения и начала закрытия | `BR-TASK-1`, `BR-TASK-2`, `BR-TASK-5` |
| `subtask` | Дерево работы внутри задачи: родитель, заголовок, описание, исполнитель (`null` — лидер), стадия подзадачи | `BR-SUB-1`–`BR-SUB-3`, `BR-SUB-5` |
| `proposal_decision_vote` | Голос «делаем / не делаем» | `BR-LIFE-4`, `BR-VOTE-4`, `BR-VOTE-13` |
| `message` | Сообщения дискуссии и ответы | `BR-DISC-1`, `BR-DISC-3` |
| `message_reaction` | Метки «по делу» на сообщения: «вверх» / «вниз» | `BR-REL-1` |
| `proposal_reaction` | Метки «по делу» на предложениях: «вверх» / «вниз» | `BR-REL-1`, `BR-RANK-6` |
| `candidacy` | Кандидатуры по предложению, пока задачи нет | `BR-LEADER-1`, `BR-LEADER-2` |
| `candidate` | Кандидаты в лидеры задачи и их цена | `BR-LEADER-1`, `BR-BUDGET-8` |
| `leader_mandate` | Мандаты лидера задачи: поддержка, начало, конец и причина | `BR-LEADER-3`, `BR-LEADER-9`, `BR-LEADER-10` |
| `legitimacy_event` | Журнал передачи и отзыва легитимности (по предложению; задача одна на предложение) | `BR-LEGIT-2`, `BR-LEGIT-5` |
| `report`, `report_comment` | Отчёты под задачей или подзадачей (`CHECK` «ровно один владелец») и комментарии к ним; роль автора отчёта — снимок | `BR-LIFE-7`, `BR-REPORT-1`, `BR-REPORT-2`, `BR-SUB-4` |
| `report_reaction`, `report_comment_reaction` | Метки «по делу» на отчётах и комментариях: только счётчики | `BR-REL-1`, `BR-REL-4` |
| `attachment` | Файлы отчётов лидера (`report_id`) | `BR-LIFE-7` |
| `budget_expense` | Журнал трат бюджета задачи, с привязкой к мандату | `BR-BUDGET-4`, `BR-BUDGET-7` |
| `closure_vote` | Голос «выполнено / нет» по задаче | `BR-LIFE-9`, `BR-VOTE-5` |
| `reputation_ledger` | Начисления репутации по задаче | `BR-REP-1` |

### Принятые технические решения

- **Голоса идемпотентны:** уникальные ограничения не дают повторным нажатиям
  создавать дубли. Касается меток «по делу», голосов по решению и по закрытию.
- **Легитимность — журнал только на добавление:** пишем события «передал /
  отозвал», текущее состояние считаем из них. Даёт аудит и воспроизводимость.
- **Пороги — константы конфигурации**, не «зашиты» в логику: `BR-LIMIT-3`,
  `BR-LIMIT-5`, `BR-LIMIT-6`, `BR-LIMIT-7`.
- **Файлы отчётов** хранятся на диске сервера, в БД — только описание файла.
- **Realtime** — только для «горячих» поверхностей: лента дискуссии, счётчики
  голосов, уведомления.
- **Обработчики ошибок в `ApiExceptionHandler` точечные.** Spring подбирает
  `@ExceptionHandler` и по типу исключения, и по его *причине*
  (`ExceptionHandlerMethodResolver`). Поэтому общий обработчик
  `@ExceptionHandler(IOException.class)` (ошибки записи файла) перехватывал бы
  `HttpMessageNotReadableException` — у неё причина `JsonParseException`, тоже
  наследник `IOException` — и битый JSON отдавал бы `500`. От этого защищает
  отдельный обработчик `HttpMessageNotReadableException` → `400`, объявленный
  явно.
- **Бойлерплейт генерируется, правило пишется руками.** Геттеры/сеттеры и
  конструкторы — Lombok; перенос полей в плоский ответ — MapStruct; описание
  API — springdoc. Если поле ответа требует вычисления, маппер не
  используется: правило остаётся видимым в сервисе рядом с `BR-*`.
- **`equals`/`hashCode` — только в `BaseEntity`.** Сущность не переопределяет
  их сама: сравнение идёт по `id`, а класс берётся с учётом прокси Hibernate —
  иначе `Set`/`Map` с ленивыми связями работают непредсказуемо.
- **Отчёт — одна механика на два владельца.** Полиморфный владелец
  (`task_id` xor `subtask_id`, `CHECK` в базе) выбран вместо отдельной таблицы
  отчётов подзадач: файлы, метки, комментарии и порядок по дате одинаковы, и
  вторая таблица разошлась бы с первой в мелочах. Цена — проверка «ровно один
  владелец» и парные запросы в репозитории.
- **Дерево подзадач приходит плоским списком с `depth`.** Вложенные `children`
  заставили бы клиент собирать дерево сам, и порядок с вложенностью разъехались
  бы с серверными; плоский список с глубиной рисуется отступом и одинаково
  читается диктором.

---

## 6. Трассировка: требование → код

Таблица «требование → код» руками не ведётся: она устаревает быстрее, чем её
успевают править. Вместо неё — два источника, которые не могут разойтись с кодом.

**Где правило реализовано.** Каждый класс и тест ссылается на ID требования в
javadoc/KDoc (`{@code BR-DISC-5}`), поэтому трассировка получается запросом:

```powershell
# все места, где упомянуто требование (код, тесты, клиент)
Get-ChildItem backend\src,web\src,android\app\src -Recurse -Include *.java,*.ts,*.tsx,*.kt |
    Select-String -Pattern "BR-DISC-5" |
    ForEach-Object { "{0}:{1}" -f $_.Filename, $_.LineNumber }
```

**Что затронет правка.** Обратный запрос — какие требования зависят от класса:

```powershell
Select-String -Path backend\src\main\java\ru\peerflow\discussion\domain\MessageOrder.java -Pattern "BR-"
```

Правило работает, потому что 131 из 133 требования упомянуты хотя бы одной
ссылкой — в коде, тестах или конфигурации развёртывания (`BR-ENV-1` живёт в
[`backend/compose.prod.yaml`](../backend/compose.prod.yaml)), а ссылок на
требования — около 2300. Единственное исключение — `BR-SPAM-2`: это правило о
том, чего в системе намеренно нет, и ссылаться в коде ему не на что. Ссылка на
требование — часть определения «сделано»: код без неё не считается реализацией
правила.

### Правила без кода

Единственное, что запросом не получить, — правила, которых в системе намеренно
нет. Их немного, и они перечислены здесь, чтобы отсутствие кода не выглядело
забывчивостью. У четырёх из них есть javadoc-упоминание — но именно как
«намеренно не делаем», а не как реализация; `BR-SPAM-2` не упомянут нигде, кроме
этой таблицы:

| Требование | Что именно отсутствует и почему |
|---|---|
| `BR-SPAM-2` | Защиты от сговора массовыми метками «вниз» нет — ждём реального кейса |
| `BR-BUDGET-6` | Реальных денег, платёжной интеграции и эскроу нет — бюджет только учётный |
| `BR-RISK-1` | Кворум не требуется — решение проходит большинством проголосовавших |
| `BR-LIMIT-4` | Пороги не меняются через предложение — они конфигурация сервера |
| `BR-LIMIT-8` | Настройки видимости голосования и передач доверия нет — они открыты всегда; настройка возможна только отдельным изменением поведения |

Основание — спека [`product-baseline`](../openspec/specs/product-baseline/spec.md).

---

## 7. Технологический стек

| Часть | Технологии |
|---|---|
| Клиент Android | Android (compileSdk 37, minSdk 26), Kotlin 2.3, Jetpack Compose (Material 3), Hilt, Navigation Compose, Retrofit 3 + OkHttp 5 + kotlinx-serialization |
| Веб-клиент | React 18 + TypeScript, Vite 6, TanStack Query, React Router, `react-hook-form` + `zod` (`@hookform/resolvers`) для форм; `openapi-typescript` для типов из `/v3/api-docs`; сборка — статика, раздаётся сервером |
| Сервер | Java 21, Spring Boot 3.5.16, Gradle 9.8.2 (wrapper), Spring Security 6 (stateless JWT HS256), Lombok (геттеры, конструкторы), MapStruct 1.6 (плоские ответы), springdoc-openapi 2.8 (`/v3/api-docs`, Swagger UI) |
| Данные | PostgreSQL (локальная установка), Flyway, JPA/Hibernate |
| Тесты | Бэкенд: JUnit 5, Testcontainers с PostgreSQL 16 (`PostgresTestBase`). Android: JUnit 4, kotlinx-coroutines-test, фейки репозиториев. Веб: Vitest, Testing Library, jsdom на фейковом `fetch` |
| Realtime | SSE (односторонний поток «сервер → клиент»): Spring `SseEmitter`; Android — OkHttp с построчным разбором, веб — `fetch` + `ReadableStream` |

Техническое обоснование выбора стека — в истории решений (при необходимости
заведём журнал решений отдельно).

---

## 8. Развёртывание

Окружения:

| Окружение | Адрес | Что это |
|---|---|---|
| Локальная разработка | `http://localhost:8080` | PostgreSQL локально, `bootRun`; тот же адрес отдаёт веб-клиент |
| Разработка веб-клиента | `http://localhost:5173` | `npm run dev`, запросы `/api` проксируются на `8080` |
| Эмулятор | `http://10.0.2.2:8080/` | хост компьютера с точки зрения эмулятора |
| **Тестовый сервер** | `https://demiapp.ru:8443/` | временная площадка для проверки на реальном устройстве и в браузере |
| Кооперативный сервер | `https://mayakspace.com/` | будущий постоянный хост, пока недоступен |

Сервер на тестовой площадке поднимается как два контейнера (PostgreSQL +
backend), наружу публикуется только хост-nginx на порту `8443` с существующим
сертификатом `demiapp.ru`. Отдельный порт выбран потому, что 443 уже занят
другим приложением, а поддомен требует новых DNS-записей.

| Место | Что задаёт |
|---|---|
| [`backend/Dockerfile`](../backend/Dockerfile) | Сборка образа: клиент собирается в `node:22-alpine` и попадает в статику сервера, затем temurin 21 и непривилегированный пользователь; `gradle.properties` в образ не копируется |
| [`backend/compose.prod.yaml`](../backend/compose.prod.yaml) | Стек `postgres` + `backend`, контекст сборки — корень репозитория (нужны и `backend/`, и `web/`), named volumes `postgres_data` и `attachments`, лимит памяти JVM, публикация базы на `POSTGRES_PORT` (по умолчанию `55432`) |
| [`.dockerignore`](../.dockerignore) | Что не попадает в контекст: `node_modules`, `dist`, сборочный мусор, секреты, документация |
| [`backend/.env.example`](../backend/.env.example) | Шаблон секретов (`POSTGRES_PASSWORD`, `PEERFLOW_JWT_SECRET`, `POSTGRES_PORT`) |
| [`backend/deploy/nginx-peerflow.conf`](../backend/deploy/nginx-peerflow.conf) | Проксирование `8443` → `127.0.0.1:8082`; без буферизации, чтобы SSE шёл сразу |
| [`backend/deploy.sh`](../backend/deploy.sh) | Обновление: `git pull` + пересборка и перезапуск стека на сервере |
| [`backend/deploy/README.md`](../backend/deploy/README.md) | Инструкция: первый запуск, обновление, откат |

Данные хранятся в named volumes, а не в каталогах на хосте: Docker сам
выставляет владельца из образа. Bind-mount каталога вложений принадлежал бы
`root`, а backend пишет под непривилегированным пользователем, и загрузка
аватара падала бы с `500`.

База стенда доступна с ПК: `postgres` публикует порт `55432`
(`POSTGRES_PORT` в `.env`) на всех интерфейсах сервера, а не только внутри
docker-сети. Порт `5432` занят базой соседнего приложения `groupdating`.
Это граница тестовой площадки (`BR-ENV-1`): боевое окружение порт БД наружу
не публикует. Удалённые подключения требуют пароля — в `pg_hba.conf` образа
`trust` выдан только `127.0.0.1` и `::1`.

Обновление кода на сервере — `bash backend/deploy.sh` из клона репозитория
(`/opt/peerflow/app`); секреты (`.env`) лежат вне клона.

Адрес сервера в Android задаётся на сборке (`BASE_URL` из `BuildConfig`,
переопределяется свойствами `-PpeerflowDebugBaseUrl` / `-PpeerflowReleaseBaseUrl`)
— код при смене окружения не правится.

Развёртывание и CI/CD осознанно вне рамок MVP (см. спеку
[`product-baseline`](../openspec/specs/product-baseline/spec.md)): эти файлы
нужны только для ручной проверки на реальном устройстве.
