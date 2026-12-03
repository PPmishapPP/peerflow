# PeerFlow — сервер

Бэкенд сообщества: Java 21 + Spring Boot 4.2, PostgreSQL, Flyway, JPA/Hibernate.
Правила продукта живут в [`openspec/specs/`](../openspec/specs/), устройство
системы — в [`docs/architecture.md`](../docs/architecture.md).

## Требования

- JDK 21 (`C:/Program Files/Java/jdk-21`, путь зафиксирован в `gradle.properties`).
- Локально установленный PostgreSQL 13+ (Docker не обязателен для запуска;
  проверено на 13.3).
- Docker — **только для тестов**: они поднимают настоящий PostgreSQL
  в контейнере (Testcontainers).

## Настройка подключения к БД

В [`src/main/resources/application.yml`](src/main/resources/application.yml)
прописаны **рабочие умолчания для локальной разработки**, поэтому сервер
поднимается сразу после установки PostgreSQL — без дополнительной настройки:

| Параметр | Значение по умолчанию |
|---|---|
| `spring.datasource.url` | `jdbc:postgresql://localhost:5432/peerflow` |
| `spring.datasource.username` | `usr` |
| `spring.datasource.password` | `usr` |

Если ваши значения отличаются, переопределите их — двумя способами, оба
не попадают в репозиторий:

1. Локальный файл `src/main/resources/application-local.yml` (в `.gitignore`).
   За основу можно взять шаблон
   [`application-local.yml.example`](src/main/resources/application-local.yml.example):

   ```yaml
   spring:
     datasource:
       url: jdbc:postgresql://localhost:5432/peerflow
       username: usr
       password: usr
   ```

   Запуск: `.\gradlew.bat bootRun --args="--spring.profiles.active=local"`.

2. Переменные окружения (имеют приоритет над умолчаниями):

   | Переменная | Что задаёт |
   |---|---|
   | `PEERFLOW_DB_URL` | JDBC-URL, например `jdbc:postgresql://localhost:5432/peerflow` |
   | `PEERFLOW_DB_USERNAME` | пользователь БД |
   | `PEERFLOW_DB_PASSWORD` | пароль БД |
   | `PEERFLOW_STORAGE_ROOT` | каталог вложений; у сквозного прогона — `storage-e2e`, чтобы файлы не смешивались с ручным стендом |

Схему создаёт и меняет только Flyway (`spring.jpa.hibernate.ddl-auto=validate`),
при старте Hibernate лишь сверяет сущности с таблицами.

Если PostgreSQL не запущен или база/пользователь не созданы, сервер не
стартует — с ошибкой подключения к DataSource. Это fail-fast, а не дефект:
сервер без БД бесполезен, и лучше увидеть это сразу, чем получить «работающее»
приложение, которое молча теряет данные.

Подготовка базы (один раз, из `psql` под суперпользователем):

```sql
CREATE USER usr WITH PASSWORD 'usr';
CREATE DATABASE peerflow OWNER usr;
```

Расширение `pgcrypto` создаётся миграцией `V1__baseline.sql` от имени владельца
базы, поэтому прав суперпользователя для этого не нужно — достаточно, чтобы
база принадлежала `usr`, как в примере выше.

## Миграции БД

Схему создаёт и меняет **только Flyway**. Миграции лежат в
[`src/main/resources/db/migration`](src/main/resources/db/migration),
имена — `V<номер>__<тема>.sql`. Hibernate схему не трогает:
`spring.jpa.hibernate.ddl-auto=validate`, поэтому расхождение сущности и таблицы
роняет старт сервера с явной ошибкой — это защита, а не дефект.

| Миграция | Что делает |
|---|---|
| [`V1__baseline.sql`](src/main/resources/db/migration/V1__baseline.sql) | Базовая: расширение `pgcrypto` (функция `gen_random_uuid()` для UUID-ключей) |
| [`V2__user_community.sql`](src/main/resources/db/migration/V2__user_community.sql) | Аккаунты и сообщество: `app_user` (логин, хэш пароля, статус, `BR-JOIN-1`/`BR-JOIN-2`), `community` |
| [`V3__join_request.sql`](src/main/resources/db/migration/V3__join_request.sql) | Заявки и голоса: `join_request`, `join_vote`; частичный уникальный индекс `uk_join_request_pending_applicant` (одна заявка «в работе» на человека), уникальность пары «заявка + голосующий» (`BR-VOTE-2`) |
| [`V4__proposal.sql`](src/main/resources/db/migration/V4__proposal.sql) | Предложения: `proposal` (автор, сообщество, тема, описание, бюджет, стадия), проверки «бюджет > 0» и допустимой стадии (`BR-LIFE-1`, `BR-BUDGET-2`) |
| [`V5__decision_vote.sql`](src/main/resources/db/migration/V5__decision_vote.sql) | Голоса «делаем / не делаем»: `proposal_decision_vote`, уникальность пары «предложение + голосующий» (`BR-VOTE-13`) |
| [`V6__discussion.sql`](src/main/resources/db/migration/V6__discussion.sql) | Дискуссия: `message` и `message_reaction`, одна метка на человека (`BR-DISC-1`–`BR-DISC-3`) |
| [`V7__legitimacy.sql`](src/main/resources/db/migration/V7__legitimacy.sql) | Журнал легитимности `legitimacy_event` с колонкой `seq` (порядок событий); триггер запрещает `UPDATE` (`BR-LEGIT-2`, `BR-LEGIT-3`) |
| [`V8__leader.sql`](src/main/resources/db/migration/V8__leader.sql) | `candidate`, `leader_mandate` (частичный уникальный индекс действующего мандата), `proposal.voting_opened_at` (`BR-LEADER-1`, `BR-LEADER-3`) |
| [`V10__report.sql`](src/main/resources/db/migration/V10__report.sql) | Отчёты: `attachment` (файлы лидера) и `budget_expense` (журнал трат; сумма > 0) (`BR-LIFE-7`, `BR-BUDGET-4`) |
| [`V11__closure.sql`](src/main/resources/db/migration/V11__closure.sql) | `closure_vote` (голос «выполнено / нет», уникальность пары «задача + голосующий») и `proposal.closure_opened_at` (`BR-LIFE-9`, `BR-VOTE-5`) |
| [`V12__candidate_price.sql`](src/main/resources/db/migration/V12__candidate_price.sql) | Бюджет как обязательство исполнителя: `candidate.price` (цена кандидата, > 0) и `proposal.task_budget` (цена действующего лидера) (`BR-BUDGET-2`, `BR-BUDGET-3`, `BR-BUDGET-8`, `BR-LEADER-1`) |
| [`V13__expense_mandate.sql`](src/main/resources/db/migration/V13__expense_mandate.sql) | `budget_expense.mandate_id`: трата принадлежит попытке выполнить задачу, поэтому после смены лидера остаток считается заново, а прошлые траты остаются в журнале (`BR-BUDGET-4`, `BR-BUDGET-7`) |
| [`V14__relevance_marks.sql`](src/main/resources/db/migration/V14__relevance_marks.sql) | Метки переведены на две стрелки: строки `message_reaction` удалены, ограничение вида заменено на `('UP', 'DOWN')`, создана `proposal_reaction` с уникальностью «предложение + человек» (`BR-REL-1`, `BR-RANK-6`) |
| [`V15__task.sql`](src/main/resources/db/migration/V15__task.sql) | Задача как отдельная таблица `task`: предложение (`UNIQUE`), сообщество, стадия `IN_WORK`/`CLOSED`, цена лидера, время создания, решения и начала закрытия; задачи переносятся из принятых предложений (`BR-TASK-1`, `BR-TASK-2`, `BR-TASK-4`, `BR-TASK-5`) |
| [`V16__reports.sql`](src/main/resources/db/migration/V16__reports.sql) | Отчёт как запись: `report` (задача, автор, текст, время), `report_comment` (родитель для ответа лидера), `report_reaction`, `report_comment_reaction`, `attachment.report_id`; прежние тексты и файлы становятся строками `report` (`BR-LIFE-7`, `BR-REPORT-1`, `BR-REPORT-2`, `BR-DISC-8`) |
| [`V17__move_ownership.sql`](src/main/resources/db/migration/V17__move_ownership.sql) | Владение работой переезжает на задачу: `candidacy` для выдвижения по предложению, `candidate`/`leader_mandate`/`closure_vote`/`budget_expense`/`reputation_ledger` получают `task_id` вместо `proposal_id`, строки перенесены, `NOT NULL` выставлен после (`BR-LEADER-1`, `BR-LEADER-9`, `BR-BUDGET-4`, `BR-LIFE-9`, `BR-REP-1`) |
| [`V18__proposal_stages.sql`](src/main/resources/db/migration/V18__proposal_stages.sql) | Предложение остаётся архивом решения: `IN_WORK`/`CLOSED` переведены в `ACCEPTED`, `CHECK` сужен до `DISCUSSION`/`ACCEPTED`/`REJECTED`, удалены `proposal.task_budget` и `proposal.closure_opened_at` (`BR-LIFE-2`, `BR-LIFE-4`, `BR-TASK-1`) |
| [`V19__subtask.sql`](src/main/resources/db/migration/V19__subtask.sql) | Дерево работы внутри задачи: `subtask` (задача, родитель self-FK, заголовок, описание, исполнитель nullable, стадия), `CHECK` непустых полей и стадии `IN_WORK`/`ON_REVIEW`/`CLOSED`, индекс `(task_id, parent_id, created_at)`, индекс по исполнителю (`BR-SUB-1`–`BR-SUB-3`, `BR-SUB-5`, `BR-SUB-8`, `BR-SUB-11`) |
| [`V20__report_owner.sql`](src/main/resources/db/migration/V20__report_owner.sql) | Отчёт получает второго владельца: `report.task_id` стал nullable, добавлены `report.subtask_id` и снимок `report.author_role` (`LEADER`/`EXECUTOR`), `CHECK` «ровно один владелец», индекс `(subtask_id, created_at)` (`BR-LIFE-7`, `BR-SUB-4`) |
| [`V21__recognition.sql`](src/main/resources/db/migration/V21__recognition.sql) | Признание: `recognition_gift` (кто, кому, за какую работу, сколько; «не себе», очки «> 0») и `recognition_account` (остаток на момент расчёта); `reputation_ledger.recognition_gift_id` с `UNIQUE`, `task_id` стал nullable, `CHECK` «работа или жест», прежний `UNIQUE (task_id)` удалён, причина `RECOGNITION` (`BR-RECOG-1`–`BR-RECOG-4`, `BR-REP-1`) |

Что делает миграция при запуске:

- Flyway накатывает всё неприменённое **до старта** контекста Spring;
  `spring.flyway.baseline-on-migrate=true` позволяет подключиться к уже
  существующей базе без истории Flyway (она станет базовой точкой).
- Успешные миграции записываются в служебную таблицу `flyway_schema_history` —
  повторно они не применяются.
- Файл миграции после применения **не редактируется**: Flyway сверяет
  контрольную сумму. Изменилось правило — добавьте новую миграцию
  `V<n+1>__…`, а не правьте старую.

Проверить, что накатилось, можно прямо в базе:

```sql
SELECT installed_rank, version, description, success
FROM flyway_schema_history
ORDER BY installed_rank;
```

## Команды

```powershell
cd backend
.\gradlew.bat test        # модульные + smoke-тесты
.\gradlew.bat bootRun     # запуск сервера на :8080
.\gradlew.bat build       # сборка и тесты
```

## Проверка живости

`GET http://localhost:8080/actuator/health` — открыт без аутентификации,
возвращает `{"status":"UP"}`. Остальные эндпоинты требуют токен (`BR-PRIV-1`):
без него или с просроченным — `401`, с действующим, но без нужных прав —
`403`. Оба ответа приходят как `application/problem+json`.

## Веб-клиент

Сервер раздаёт веб-клиент из [`web/`](../web/README.md): собранный `web/dist`
попадает в `static/` и отдаётся по корню (`BR-WEB-1`). Поэтому открыть
сообщество можно просто по адресу сервера — `http://localhost:8080/`.

- Пути клиентского роутера (`/proposals/{id}`, `/profile`, …) возвращают
  `index.html`, чтобы перезагрузка страницы не давала `404`.
- `/api/**` этим фолбэком не подменяется и остаётся закрытым.
- Файл с расширением, которого нет в сборке, даёт честный `404`, а не HTML.

Локально клиент подхватывается из `web/dist`, если он собран. Собрать его:

```powershell
cd web; npm ci; npm run build
# или из backend, если Node и npm в PATH:
cd backend; .\gradlew.bat webBuild
```

В образе клиент собирается первым шагом `Dockerfile`; контекст сборки —
корень репозитория, потому что нужны и `web/`, и `backend/`.

## API

Все ответы — JSON, ошибки — `ProblemDetail` (`application/problem+json`,
поля `title`, `detail`, `status`, `timestamp`).

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/api/auth/register` | открыт | Регистрация: `multipart/form-data`, часть `request` (JSON) + необязательный файл `avatar`. `201` с токеном. Первый зарегистрировавшийся становится членом сообщества (`BR-JOIN-3`) |
| `POST` | `/api/auth/login` | открыт | Вход по логину и паролю, `200` с токеном. Неверная пара — `401` без подсказки, что именно неверно (`BR-JOIN-1`) |
| `GET` | `/api/auth/me` | токен | Профиль владельца токена, в том числе признак членства (`BR-JOIN-4`) |
| `POST` | `/api/join-requests` | токен | Подать заявку: `multipart/form-data`, часть `request` + необязательный `avatar`. `201`; повторная заявка при уже поданной — `409` |
| `GET` | `/api/join-requests` | токен + членство | Заявки в состоянии `PENDING` на рассмотрение (`BR-JOIN-4`, `BR-VOTE-1`) |
| `GET` | `/api/join-requests/mine` | токен | Последняя своя заявка в любом состоянии; `200` с телом или `204`, если заявок не было |
| `POST` | `/api/join-requests/{id}/votes` | токен + членство | Голос «за»/«против» (`{"accept": true}`). Повторный голос — `409` (`BR-VOTE-2`), отсутствующая заявка — `404` |
| `GET` | `/api/tasks?sort=` | токен + членство | Раздел «Задачи»: только задачи в работе; `sort` — `price` (по умолчанию, задачи без лидера в конце), `new`. В строке — прогресс подзадач и признак «могу дробить» (`BR-RANK-5`, `BR-SUB-8`, `BR-WEB-8`) |
| `GET` | `/api/proposals?sort=` | токен + членство | Раздел «Предложения»: только предложения без решения; `sort` — `relevant` (по умолчанию), `budget`, `new` (`BR-RANK-4`, `BR-RANK-5`, `BR-WEB-8`) |
| `GET` | `/api/proposals/{id}` | токен + членство | Карточка предложения: счётчики, свой голос, стадия, метки «по делу» (`BR-VOTE-4`, `BR-REL-1`) |
| `POST` | `/api/proposals` | токен + членство | Внести предложение: тема, описание, обязательный бюджет (`BR-LIFE-1`, `BR-BUDGET-2`) |
| `POST` | `/api/proposals/{id}/votes` | токен + членство | Голос «делаем / не делаем», повторный меняет сторону (`BR-VOTE-4`, `BR-VOTE-13`) |
| `POST` | `/api/proposals/{id}/marks` | токен + членство | Метка «по делу» на предложении: `{"kind": "UP"}` или `{"kind": "DOWN"}`, одна на человека; своё — `409` (`BR-REL-1`, `BR-RANK-6`) |
| `GET` | `/api/proposals/{id}/messages?sort=` | токен + членство | Ветка обсуждения деревом; `sort` — `relevant` (по умолчанию), `new` (`BR-DISC-1`–`BR-DISC-3`, `BR-DISC-7`). После решения — только чтение (`BR-LIFE-2`) |
| `POST` | `/api/proposals/{id}/messages` | токен + членство | Сообщение или ответ (`parentId`) (`BR-DISC-1`, `BR-DISC-3`) |
| `POST` | `/api/messages/{id}/reactions` | токен + членство | Метка «по делу» на сообщении: «вверх» или «вниз», одна на человека; своё нельзя (`BR-REL-1`) |
| `GET` | `/api/proposals/{id}/legitimacy` | токен + членство | Доска предложения до решения: кандидатуры и поддержка (`BR-LEGIT-2`, `BR-LEADER-2`) |
| `POST` | `/api/proposals/{id}/legitimacy/{candidateId}` | токен + членство | Передать легитимность кандидатуре предложения (`BR-LEGIT-2`) |
| `DELETE` | `/api/proposals/{id}/legitimacy` | токен + членство | Вернуть свою легитимность себе (`BR-LEGIT-5`) |
| `POST` | `/api/proposals/{id}/legitimacy/candidates` | токен + членство | Выдвинуться кандидатом по предложению, с ценой (`BR-LEADER-1`) |
| `GET` | `/api/tasks/{id}` | токен + членство | Карточка задачи: потолок, бюджет лидера, стадия, флаг «я лидер», прогресс подзадач и «могу дробить» (`BR-TASK-2`, `BR-TASK-3`, `BR-SUB-8`) |
| `GET` | `/api/tasks/{id}/legitimacy` | токен + членство | Доска задачи: кандидаты, лидер, поддержка (`BR-LEGIT-2`, `BR-LEADER-3`) |
| `POST` | `/api/tasks/{id}/legitimacy/{candidateId}` | токен + членство | Передать легитимность кандидату задачи (`BR-LEGIT-2`) |
| `DELETE` | `/api/tasks/{id}/legitimacy` | токен + членство | Вернуть свою легитимность себе (`BR-LEGIT-5`) |
| `POST` | `/api/tasks/{id}/legitimacy/candidates` | токен + членство | Выдвинуться кандидатом в лидеры задачи (`BR-LEADER-1`) |
| `GET` | `/api/tasks/{taskId}/subtasks` | токен + членство | Дерево подзадач плоским списком: порядок обхода и `depth` задаёт сервер (`BR-SUB-8`) |
| `GET` | `/api/tasks/{taskId}/subtasks/{subtaskId}` | токен + членство | Карточка подзадачи: стадия, исполнитель, серверные признаки кнопок, `frozen` (`BR-SUB-2`, `BR-SUB-5`, `BR-SUB-9`) |
| `POST` | `/api/tasks/{taskId}/subtasks` | токен + мандат лидера | Декомпозиция: `{"parentId", "title", "description", "executorId"}`. `201`; в закрытой задаче — `409` (`BR-SUB-1`, `BR-SUB-9`) |
| `PUT` | `/api/tasks/{taskId}/subtasks/{subtaskId}/executor` | токен + мандат лидера | Назначить исполнителя (`{"executorId": "…"}`) или снять (`null`) — тогда исполняет лидер (`BR-SUB-2`, `BR-SUB-3`) |
| `POST` | `/api/tasks/{taskId}/subtasks/{subtaskId}/claim` | токен + членство | Исполнитель заявляет готовность: `IN_WORK` → `ON_REVIEW`. Не ему — `403`, не в работе — `409` (`BR-SUB-5`) |
| `POST` | `/api/tasks/{taskId}/subtasks/{subtaskId}/close` | токен + мандат лидера | Лидер подтверждает закрытие: только из `ON_REVIEW` (`BR-SUB-5`) |
| `POST` | `/api/tasks/{taskId}/subtasks/{subtaskId}/reopen` | токен + мандат лидера | Вернуть на проверке в работу, чтобы заявить готовность снова (`BR-SUB-5`) |
| `GET` | `/api/tasks/{taskId}/subtasks/{subtaskId}/report` | токен + членство | Отчёты подзадачи и признак `frozen`; бюджета и трат здесь нет (`BR-SUB-4`, `BR-SUB-6`) |
| `POST` | `/api/tasks/{taskId}/subtasks/{subtaskId}/reports` | токен + исполнитель или лидер | Отчёт под подзадачей: `multipart/form-data`, поле `text` и/или часть `file`. `201` (`BR-SUB-4`) |
| `GET` | `/api/me/legitimacy` | токен | Своя репутация и кому передана легитимность, по задачам и предложениям (`BR-LEGIT-3`, `BR-REP-2`) |
| `GET` | `/api/recognition` | токен + членство | Свой запас признания: остаток, норма за сутки и потолок (`BR-RECOG-2`) |
| `POST` | `/api/recognition` | токен + членство | Передать признание за работу: `{"subjectKind": "TASK"\|"SUBTASK", "subjectId", "points"}`. `201` с новым остатком; нехватка — `409`, работа без исполнителя — `409`, себе — `400` (`BR-RECOG-3`) |
| `GET` | `/api/tasks/{id}/report` | токен + членство | Отчёты, комментарии, журнал трат, бюджет, потрачено и остаток (`BR-LIFE-7`, `BR-BUDGET-4`) |
| `POST` | `/api/tasks/{id}/reports` | токен + мандат лидера | Опубликовать отчёт: `multipart/form-data`, поле `text` и/или часть `file`. `201` (`BR-LIFE-7`) |
| `POST` | `/api/tasks/{id}/expenses` | токен + мандат лидера | Записать трату (`{"amount": 500, "note": "аренда"}`). Трата сверх остатка — `400` (`BR-BUDGET-4`) |
| `POST` | `/api/reports/{id}/comments` | токен + членство | Комментарий к отчёту (`BR-REPORT-2`). Ответ даёт только ведущий отчёта и одним уровнем (`BR-DISC-8`, `BR-SUB-4`) |
| `POST` | `/api/reports/{id}/marks` | токен + членство | Метка «по делу» на отчёте; своё нельзя (`BR-REL-1`, `BR-REL-4`) |
| `POST` | `/api/reports/{id}/comments/{commentId}/marks` | токен + членство | Метка «по делу» на комментарии отчёта (`BR-REL-1`) |
| `GET` | `/api/attachments/{id}` | токен + членство | Скачать файл отчёта этого сообщества (`BR-LIFE-7`, `BR-PRIV-1`) |
| `GET` | `/api/tasks/{id}/closure` | токен + членство | Состояние голосования «выполнено / нет»: счётчики, срок, свой ответ (`BR-LIFE-9`). Начисленной репутации здесь нет: её даёт только признание (`BR-REP-1`) |
| `POST` | `/api/tasks/{id}/closure` | токен + мандат лидера | Лидер запускает процедуру закрытия. `201`; повторно — `409` (`BR-LIFE-8`) |
| `POST` | `/api/tasks/{id}/closure/votes` | токен + членство | Голос «выполнено / нет», повторный меняет ответ (`BR-VOTE-5`) |
| `GET` | `/api/events` | токен + членство | SSE-поток событий сообщества (`text/event-stream`): `MESSAGE_POSTED`, `VOTE_CHANGED`, `REPORT_POSTED`, `TASK_CLOSED`; события отчёта и закрытия несут `taskId` (`BR-DISC-1`, `BR-VOTE-4`) |

Коды состояний по смыслу: `400` — некорректные данные, слишком большой файл
или трата сверх остатка, `401` — нет/просрочен токен либо аккаунт недоступен,
`403` — действие требует членства или мандата лидера, `404` — объекта нет или
он в чужом сообществе (неразличимо осознанно, `BR-PRIV-1`), `409` — действие
уже невозможно (заявка подана, голос уже подан, голосование не идёт).

Ошибки приходят в формате `application/problem+json` (`title`, `detail`,
`status`, `timestamp`), поэтому клиент показывает `detail` человеку.

## Правило приёма в сообщество

Порог считается от числа **действующих членов** на момент голосования
(`BR-LIMIT-3`):

```
нужно «за» = max(1, ceil(действующих членов × peerflow.thresholds.join-accept-ratio))
```

Считаем в `BigDecimal` с округлением вверх (`CEILING`) — иначе при 10 членах
30 % дали бы 2,999… и порог занизился бы. Минимум 1 — сообщество не может
требовать «дробного» согласия, а первый член уже есть (`BR-JOIN-3`).
Если оставшихся неголосовавших членов не хватает, чтобы порог стал
достижим, заявка отклоняется досрочно, не дожидаясь конца голосования.

## Токен доступа

Токен — JWT с подписью HS256. Сервер его не хранит: состояние отсутствует,
поэтому сессии и CSRF не нужны. Настройки — в
[`application.yml`](src/main/resources/application.yml), префикс
`peerflow.security.jwt`:

| Свойство | Переменная окружения | По умолчанию |
|---|---|---|
| `peerflow.security.jwt.secret` | `PEERFLOW_JWT_SECRET` | `peerflow-local-development-only-secret-key-32+` |
| `peerflow.security.jwt.ttl` | — | `PT12H` |

Секрет из репозитория — **только для локальной разработки**: он лежит в
открытом виде, значит тайной не является. На сервере `PEERFLOW_JWT_SECRET`
обязателен и не совпадает с этим значением; короче 32 символов сервер не
примет (`JwtProperties` падает на старте — HS256 требует 256-битный ключ).

## Файлы вложений

Файлы сохраняются на диск, в БД попадает только путь относительно корня
вложений:

| Свойство | По умолчанию | Что задаёт |
|---|---|---|
| `peerflow.storage.root` | `storage` | каталог вложений, относительный к рабочему каталогу процесса (`backend/`) |

- [`AvatarStorage`](src/main/java/ru/peerflow/community/service/AvatarStorage.java)
  кладёт аватары в подкаталог `avatars/` под именем `UUID.<ext>`. Принимаются
  только `png`, `jpg`, `jpeg`, `webp`, размер — не больше 5 МБ.
- [`ReportStorage`](src/main/java/ru/peerflow/report/service/ReportStorage.java)
  кладёт файлы отчётов в подкаталог `reports/`. Принимаются `pdf`, `txt`, `md`,
  `csv`, `png`, `jpg`, `jpeg`, `webp`, `doc`, `docx`, `xls`, `xlsx`, `ppt`,
  `pptx`, `odt`, `ods`, `odp`, размер — не больше 10 МБ.

Файл пишется на диск **до** записи в БД: при недоступном диске в базе не
остаётся вложения без файла. Каталог `storage/` в `.gitignore`: это данные, а
не исходный код, и он должен попадать в резервное копирование.

## Живые обновления (SSE)

`GET /api/events` открывает односторонний поток `text/event-stream`. Событие
несёт только вид изменения и идентификатор задачи — данных задачи в нём нет:

```
event: MESSAGE_POSTED
data: {"type":"MESSAGE_POSTED","proposalId":"…","at":"2026-11-20T10:00:00Z"}
```

Клиент по такому событию перезапрашивает экран и получает согласованное
состояние, посчитанное сервером. Событие публикуется **после коммита**
транзакции: отправленное раньше приглашало бы клиента прочитать то, чего в
базе ещё нет.

Подписки живут в памяти процесса (`EventPublisher`) и привязаны к сообществу:
события чужого сообщества не приходят (`BR-PRIV-1`). Поток открыт только
действующему члену — `403` для ожидающего, `401` без токена. Первое событие
`ready` подтверждает открытие потока; сервер закрывает его через 30 минут, и
клиент переподписывается сам.

Пока сервер один, внешний брокер (Redis, Kafka) не нужен. При переходе к
нескольким узлам меняется только `EventPublisher`.

## Пороги MVP

Пороги — конфигурация, а не «магические числа» в коде: бин
[`PeerflowThresholds`](src/main/java/ru/peerflow/config/PeerflowThresholds.java)
читает префикс `peerflow.thresholds`, проверяет границы при старте и имеет
значения по умолчанию из бизнес-описания.

| Свойство | По умолчанию | Требование |
|---|---|---|
| `peerflow.thresholds.relevance-window` | `PT5H` | `BR-LIMIT-7` |
| `peerflow.thresholds.join-accept-ratio` | `0.30` | `BR-LIMIT-3` |
| `peerflow.thresholds.proposal-voting-window` | `PT48H` | `BR-LIMIT-5` |
| `peerflow.thresholds.proposal-early-close-ratio` | `0.30` | `BR-LIMIT-6` |
| `peerflow.thresholds.proposal-early-close-lead` | `2` | `BR-VOTE-11` |
| `peerflow.thresholds.recognition-daily-norm` | `100` | `BR-RECOG-2` |
| `peerflow.thresholds.recognition-cap` | `1000` | `BR-RECOG-2` |

## Описание API и типы для веб-клиента

Описание API собирается springdoc из контроллеров и DTO во время работы —
вручную его никто не ведёт, поэтому оно не может разойтись с кодом.

| Адрес | Что это |
|---|---|
| `/swagger-ui/index.html` | Swagger UI: посмотреть ручки и вызвать их с токеном |
| `/v3/api-docs` | То же в JSON — из него генерируются типы для `web/` |

Оба адреса открыты: они попадают под `GET /**` (`BR-WEB-1`), а не под
`/api/**`, поэтому токен для них не нужен. Кнопка «Authorize» принимает JWT,
выданный `POST /api/auth/login`.

Типы для веб-клиента обновляются из **запущенного** сервера:

```powershell
cd web
npm run api:types     # openapi-typescript → src/shared/api/generated.ts
```

Ручные типы в `web/src/shared/api/types.ts` пока остаются: в них записаны
ссылки на `BR-*`, и ими пользуется весь клиент. `generated.ts` — источник
сверки: если поле в DTO переименовали, разница видна при чтении, а сборка
TypeScript ловит несоответствие у тех мест, что уже переведены на
сгенерированный тип.

## Развёртывание (Docker)

Сервер собирается и запускается как контейнер: [`Dockerfile`](Dockerfile) +
[`compose.prod.yaml`](compose.prod.yaml) (PostgreSQL + backend в одном стеке).

```bash
# на сервере, из клона репозитория:
bash backend/deploy.sh
```

- `backend/deploy.sh` — обновляет код из git и пересобирает стек; это же и
  способ деплоя изменений. Подробно — в [`deploy/README.md`](deploy/README.md).
- `Dockerfile` — многоступенчатая сборка: сначала `node:22-alpine` собирает
  веб-клиент, затем `eclipse-temurin:21` собирает сервер и кладёт `web/dist` в
  его статику. Файл `gradle.properties` в образ не копируется (в нём локальный
  путь к JDK Windows, чужой для Linux).
- `compose.prod.yaml` — `postgres:17` и backend; контекст сборки — корень
  репозитория (нужны `web/` и `backend/`), лишнее отсекает
  [`.dockerignore`](../.dockerignore). Наружу публикуется только
  `127.0.0.1:8082`, его проксирует хост-nginx
  ([`deploy/nginx-peerflow.conf`](deploy/nginx-peerflow.conf)).
- Память JVM ограничена (`JAVA_OPTS=-Xmx256m`): сервер делят с другим
  приложением.
- Секреты — в `.env` вне клона (в git не попадает): `POSTGRES_PASSWORD`,
  `PEERFLOW_JWT_SECRET` (не короче 32 символов).
- Вложения (аватары и файлы отчётов) переживают пересоздание контейнеров:
  каталог `peerflow.storage.root` смонтирован named volume
  `peerflow_attachments`.
- Фактическое окружение PeerFlow — `https://demiapp.ru:8443/` (тестовый
  сервер), `mayakspace.com` — будущий кооперативный хост.

## Тесты

Сейчас их **494** в 42 классах. Полный прогон:

```powershell
.\gradlew.bat test
```

| Класс | Тестов | Что проверяет |
|---|---|---|
| `PeerflowApplicationTests` | 3 | Контекст поднимается на PostgreSQL в контейнере, health открыт без аутентификации, подключение действительно к PostgreSQL |
| `AuthControllerTest` | 17 | Регистрация (в том числе первый член сообщества, `BR-JOIN-3`), вход, `GET /api/auth/me`, правка профиля, единый ответ на неверный логин и пароль (`BR-JOIN-1`), `401` без токена (`BR-PRIV-1`), `403` без членства |
| `MyAvatarControllerTest` | 10 | Замена, удаление и отдача фото: чужой тип — `400`, профиль без фото — `404`, кэш запрещён, без токена недоступно (`BR-JOIN-7`, `BR-WEB-12`, `BR-PRIV-1`) |
| `MyOverviewControllerTest` | 12 | Сводка профиля одним ответом: репутация и её записи, запас признания, доверие, свои голоса, задачи с мандатом, подзадачи исполнителя; пустая сводка не ошибочная (`BR-WEB-11`, `BR-SUB-11`, `BR-RECOG-2`, `BR-RECOG-4`) |
| `JoinRequestServiceTest` | 13 | Подача заявки, повторная подача (`409`), порог приёма, досрочное отклонение, агрегат «заявка + голоса», запрет голоса вне сообщества |
| `JoinRequestControllerTest` | 16 | Все четыре эндпоинта заявок: коды `201`/`204`/`400`/`403`/`404`/`409`, содержимое ответов |
| `JoinRequestThresholdTest` | 4 | Арифметика порога `max(1, ceil(действующих × 0.30))`, включая округление вверх |
| `UserRepositoryTest` | 10 | Поиск по логину, подсчёт действующих членов, уникальность логина, статусы `app_user`, список членов без удалённых и непринятых |
| `UserTest` | 5 | Правка имени и описания в домене: обрезка, пустое имя, ограничения длины, логин не меняется (`BR-JOIN-6`) |
| `MemberDirectoryServiceTest` | 12 | Список членов и чужой профиль одним ответом: репутация и её записи, голоса, пустые блоки объяснены, чужая община неразличима (`BR-JOIN-8`, `BR-JOIN-9`, `BR-PRIV-1`, `BR-RECOG-4`) |
| `MemberDirectoryControllerTest` | 8 | Точки «Члены» и чужого профиля: закрытость, форма ответа, `404` на чужого и несуществующего (`BR-JOIN-8`, `BR-JOIN-9`, `BR-PRIV-1`) |
| `PeerflowThresholdsTest` | 8 | Значения по умолчанию (включая окно ожидания `PT5H` и норму признания), переопределение из конфигурации, отказ при выходящих за границы значениях и при потолке меньше нормы; настройки порога удержания больше нет (`BR-LIMIT-1` удалён, `BR-RECOG-2`) |
| `FlywayMigrationTest` | 9 | Миграции накатываются при старте, неприменённых и упавших нет, повторный `migrate()` ничего не меняет, `gen_random_uuid()` создан, в истории Flyway есть успешные записи; владение работой переехало на задачу, `UNIQUE (proposal_id)`, один действующий мандат, `CHECK` владельца отчёта в `pg_constraint` |
| `ProposalStageMigrationTest` | 1 | V18 на непустой базе: накат до V17, вставка предложений в `IN_WORK`/`CLOSED`/`DISCUSSION`/`REJECTED`, затем V18; принятые и закрытые становятся `ACCEPTED`, остальные не меняются. Ловит порядок «снять ограничение, потом обновить строки» |
| `ProposalServiceTest` | 16 | Создание предложения с бюджетом, отказ без бюджета и с неположительным, список только предложений без решения, сортировки, переход стадий, ровно одна задача на решение |
| `ProposalControllerTest` | 22 | `GET`/`POST /api/proposals`, карточка, голосование, метки «по делу», коды ошибок и закрытость точек; принятое предложение в раздел не попадает (`BR-RANK-5`) |
| `ProposalRankingTest` | 16 | Значимость по меткам «вверх/вниз», блок ожидания, сортировки, разделы; задачи по цене лидера (без лидера — в конце) и по новизне; участники и голоса порядок не меняют |
| `DecisionVoteTest` | 15 | Голос «делаем / не делаем», смена стороны, один голос на человека |
| `VotingOutcomeTest` | 15 | Срок, досрочное закрытие (активность + перевес 2:1 + минимум два голоса), отказ без голосов |
| `DiscussionServiceTest` | 20 | Сообщения, ответы, метки «по делу», порядок веток без скрытия, только чтение после решения |
| `DiscussionControllerTest` | 13 | Точки обсуждения и меток: коды, вложенность ответов, закрытость |
| `MessageRankingTest` | 12 | Сортировки «По делу / Новые», блок ожидания, подчинение веток тем же правилам |
| `RelevanceTest` | 12 | Правило значимости: перевес меток, блок ожидания, границы окна 5 часов, `+2/−2` как оценённое |
| `LegitimacyServiceTest` | 21 | Передача и отзыв доверия, независимость по задачам, смена лидера, «себе нельзя», повтор не пишет журнал |
| `LegitimacyControllerTest` | 22 | Точки легитимности по предложению и по задаче, выдвижение, передача, отзыв, `GET /api/me/legitimacy` |
| `LeaderElectionTest` | 23 | Тай-брейкеры выбора лидера, обгон только при строго большей поддержке, конец поддержки, задача без лидера остаётся в работе, обойдённый лидер не получает репутации (`BR-LEADER-9`, `BR-REP-1`) |
| `ReportServiceTest` | 24 | Публикация отчёта (текст, файл, оба), право лидера, порядок отчётов, комментарии и ответ лидера, траты и остаток, закрытая задача только читается |
| `ReportControllerTest` | 13 | `GET /tasks/{id}/report`, `POST /tasks/{id}/reports` (multipart), `POST /reports/{id}/comments` и метки, `POST /tasks/{id}/expenses`, скачивание вложения, коды ошибок |
| `SubtaskReportTest` | 10 | Отчёт под подзадачей: исполнитель и лидер, снимок роли автора, ответ только ведущего, отделение от отчётов задачи, отсутствие бюджета, заморозка закрытой задачей, сквозной сценарий до чтения закрытой ветки (`BR-SUB-4`, `BR-SUB-6`, `BR-SUB-9`, `BR-RISK-2`) |
| `TaskControllerTest` | 9 | Карточка задачи, флаг лидера, задача без лидера, закрытая задача по прямому адресу и её уход из раздела, отказ на адрес предложения |
| `TaskListTest` | 5 | Раздел «Задачи»: сортировки по цене и новизне, задачи без лидера в конце, прогресс подзадач в строке и нулевой прогресс без них, закрытая задача уходит из раздела (`BR-RANK-4`, `BR-RANK-5`, `BR-SUB-8`) |
| `ClosureServiceTest` | 17 | Открытие процедуры, голоса «выполнено / нет», пересчёт итога, отказ от закрытия, сброс голосов при обгоне; закрытие не начисляет репутацию (`BR-LIFE-9`, `BR-REP-1`) |
| `TaskTest` | 8 | Переходы задачи без сервисов: создание только по принятому решению, запуск процедуры один раз, «не выполнено», закрытие, обгон, бюджет внутри потолка |
| `ClosureControllerTest` | 9 | Точки закрытия через HTTP: `201` на открытие, `403` не лидеру, `409` при повторном запуске, изоляция сообществ |
| `SubtaskTest` | 10 | Переходы подзадачи без сервисов: создание и обрезка полей, родитель из той же задачи, заявка, повторная заявка, закрытие только с проверки, возврат в работу, пустой исполнитель значит лидера (`BR-SUB-1`–`BR-SUB-5`) |
| `SubtaskTreeTest` | 4 | Обход дерева: родитель раньше детей, глубина, порядок внутри уровня, сирота не пропадает, пустой набор — пустое дерево (`BR-SUB-8`) |
| `SubtaskRepositoryTest` | 4 | Дерево и прогресс одним `group by` на список задач, задача без подзадач, подзадачи исполнителя для профиля (`BR-SUB-8`, `BR-SUB-11`) |
| `SubtaskAccessTest` | 6 | Кто ведёт подзадачу: явный исполнитель, «по мандату», смена лидера, посторонний; закрытие и назначение — только лидеру (`BR-SUB-2`–`BR-SUB-4`) |
| `SubtaskServiceTest` | 20 | Создание и декомпозиция, назначение исполнителя, заявка и подтверждение, возврат в работу, заморозка закрытой задачей, прогресс ветки, профиль исполнителя, чужая община и подзадача другой задачи (`BR-SUB-1`–`BR-SUB-11`) |
| `SubtaskControllerTest` | 13 | Контракт подзадач через HTTP: плоский список с `depth`, `201` на создание, `PUT` исполнителя, `403`/`404`/`409` на отказы, `frozen` у закрытой задачи, закрытость без токена (`BR-SUB-1`–`BR-SUB-10`, `BR-PRIV-1`) |
| `EventStreamTest` | 8 | SSE-поток: `ready`, событие сообщения и голоса, отчёт и закрытие приходят с `taskId`, изоляция сообществ, `403` не члену, `401` без токена, отписка освобождает подписку |
| `WebClientTest` | 7 | Раздача веб-клиента (`BR-WEB-1`): оболочка и пути роутера открыты без токена, `index.html` отдаётся на прямой заход, отсутствующий `.js` — `404`, `/api/**` закрыт и не подменяется HTML |
| `RecognitionGiftTest` | 4 | Жест признания без сервисов: положительные единицы, непустой предмет, запрет признать себя (`BR-RECOG-3`) |
| `RecognitionSupplyTest` | 9 | Чистый расчёт запаса: первые сутки, повторное чтение, следующий день, месяц отсутствия, потолок, нулевой остаток, календарные сутки по UTC (`BR-RECOG-2`) |
| `RecognitionServiceTest` | 15 | Жест на контейнере: получатель выводится по работе (лидер, последний мандат, исполнитель подзадачи), списание и нехватка запаса, себе нельзя, работа без исполнителя, пополнение по суткам, сценарии `BR-REP-1` |
| `RecognitionControllerTest` | 8 | `GET`/`POST /api/recognition`: остаток и норма, `201` с уменьшенным остатком, `409` на нехватку и на работу без исполнителя, `400` на ноль, `403` не члену, `401` без токена (`BR-RECOG-1`–`BR-RECOG-3`) |

Интеграционные тесты идут на **настоящем PostgreSQL в контейнере**
(Testcontainers), а не на H2: H2 не воспроизводит типы, ограничения и поведение
миграций PostgreSQL, поэтому зелёные тесты на нём ничего не гарантируют.

- База для тестов —
  [`PostgresTestBase`](src/test/java/ru/peerflow/support/PostgresTestBase.java):
  `@Testcontainers`, статический `PostgreSQLContainer` с `@ServiceConnection`.
  Spring Boot сам подставляет URL/логин/пароль контейнера в
  `spring.datasource.*`, поэтому в `src/test/resources/application-test.yml`
  параметров подключения нет.
- Один контейнер переиспользуется всеми классами тестов в рамках JVM.
- Нужен **запущенный Docker**. Если Docker недоступен, тесты падают явной
  ошибкой подключения к Docker API — это осознанно, «тихо» переходить на H2
  нельзя.
- Образ по умолчанию — `postgres:16-alpine`. Версию можно переопределить, чтобы
  прогнать тесты на той же мажорной версии, что и локальный сервер:

  ```powershell
  .\gradlew.bat test -PpeerflowPostgresImage=postgres:13-alpine
  ```

