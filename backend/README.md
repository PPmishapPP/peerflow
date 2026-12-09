# PeerFlow — сервер

Бэкенд сообщества: Java 21 + Spring Boot 4.2, PostgreSQL, Flyway, JPA/Hibernate.
Правила продукта живут в [`openspec/specs/`](../openspec/specs/); здесь — только
как его поднять, настроить и чем он отвечает наружу. Где в коде живёт правило,
подскажет поиск по ID требования: каждый класс и тест ссылается на `BR-…` в
`javadoc`.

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

Каждая миграция описывает себя в собственном заголовке: что создаёт, почему так и
на какие требования опирается (`BR-…`). Отдельного списка миграций здесь нет —
он дублировал бы файлы и устаревал бы при каждой новой.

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
.\gradlew.bat test        # все тесты (Testcontainers поднимает PostgreSQL)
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

Таблица ниже — карта ручек для человека: что где лежит и какие требования за
этим стоят. Машинный источник — `/v3/api-docs`: он собирается из контроллеров,
поэтому точные поля и коды ответов сверяются там, а не здесь.

| Метод | Путь | Доступ | Что делает |
|---|---|---|---|
| `POST` | `/api/auth/register` | открыт | Регистрация: `multipart/form-data`, часть `request` (JSON) + необязательный файл `avatar`. `201` с токеном. Поле `rememberMe` (необязательное, умолчание `false`) выпускает токен без срока жизни (`BR-WEB-4`). Первый зарегистрировавшийся становится членом сообщества (`BR-JOIN-3`) |
| `POST` | `/api/auth/login` | открыт | Вход по логину и паролю, `200` с токеном. Неверная пара — `401` без подсказки, что именно неверно (`BR-JOIN-1`). Поле `rememberMe` (необязательное, умолчание `false`): `true` — токен без срока жизни, `expiresAt: null` в ответе (`BR-WEB-4`) |
| `GET` | `/api/auth/me` | токен | Профиль владельца токена, в том числе признак членства (`BR-JOIN-4`) |
| `POST` | `/api/join-requests` | токен | Подать заявку: `multipart/form-data`, часть `request` + необязательный `avatar`. `201`; повторная заявка при уже поданной — `409` |
| `GET` | `/api/join-requests` | токен + членство | Заявки в состоянии `PENDING` на рассмотрение (`BR-JOIN-4`, `BR-VOTE-1`) |
| `GET` | `/api/join-requests/mine` | токен | Последняя своя заявка в любом состоянии; `200` с телом или `204`, если заявок не было |
| `GET` | `/api/join-requests/{requestId}/avatar` | токен + членство | Фото из заявки для рассматривающих: без файла и для чужой заявки — `404` (`BR-PRIV-1`) |
| `POST` | `/api/join-requests/{id}/votes` | токен + членство | Голос «за»/«против» (`{"accept": true}`). Повторный голос — `409` (`BR-VOTE-2`), отсутствующая заявка — `404` |
| `GET` | `/api/tasks?sort=` | токен + членство | Раздел «Задачи»: только задачи в работе; `sort` — `price` (по умолчанию, задачи без лидера в конце), `new`. В строке — прогресс подзадач и признак «могу дробить» (`BR-RANK-5`, `BR-SUB-8`, `BR-WEB-8`) |
| `GET` | `/api/proposals?sort=` | токен + членство | Раздел «Предложения»: только предложения без решения; `sort` — `relevant` (по умолчанию), `budget`, `new` (`BR-RANK-4`, `BR-RANK-5`, `BR-WEB-8`) |
| `GET` | `/api/proposals/{id}` | токен + членство | Карточка предложения: счётчики, свой голос, стадия, метки «по делу», картинки и опросы описания (`BR-VOTE-4`, `BR-REL-1`, `BR-FORMAT-3`, `BR-POLL-4`) |
| `POST` | `/api/proposals` | токен + членство | Внести предложение: тема, описание (markdown, до 40 000 знаков), бюджет, необязательные `polls` (`BR-LIFE-1`, `BR-BUDGET-2`, `BR-FORMAT-1`, `BR-POLL-2`) |
| `POST` | `/api/proposals/images` | токен + членство | Загрузка картинки описания (`multipart/form-data`, поле `file`): `png`, `jpg`, `jpeg`, `webp`, до 10 МБ. `201`; автор вставляет `[[image:<id>]]` в описание (`BR-FORMAT-3`) |
| `GET` | `/api/proposals/images/{imageId}` | токен + членство | Файл картинки описания: до привязки — только загрузившему, после — сообществу. Нет файла или доступа — `404` (`BR-FORMAT-3`, `BR-PRIV-1`) |
| `POST` | `/api/proposals/{id}/polls/{pollKey}/votes` | токен + членство | Ответ на совещательный опрос: `{"optionId": "…"}`, повторный меняет выбор. После решения предложения — `409` (`BR-POLL-3`, `BR-POLL-5`) |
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
| `DELETE` | `/api/tasks/{id}/legitimacy/candidates` | токен + членство | Отозвать свою кандидатуру к задаче; поддержка возвращается владельцам, повтор идемпотентен (`BR-LEADER-1`) |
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
| `POST` | `/api/tasks/{id}/subscription` | токен + членство | Подписаться на постоянную работу: доля ставки входит в дневную норму признания (`BR-WORK-3`) |
| `DELETE` | `/api/tasks/{id}/subscription` | токен + членство | Отписаться от постоянной работы |
| `POST` | `/api/tasks/{id}/confirm` | токен + держатель | Держатель подтверждает продолжение за прошедшие сутки (`BR-WORK-5`) |
| `POST` | `/api/tasks/{id}/complaints` | токен + членство | Претензия к постоянной работе: одна открытая на работу (`BR-WORK-6`) |
| `POST` | `/api/tasks/{id}/complaints/votes` | токен + членство | Голос «продолжать / прекратить» по претензии (`BR-VOTE-17`) |
| `GET` | `/api/members` | токен + членство | Раздел «Члены»: краткие карточки с датой вступления и репутацией (`BR-JOIN-8`) |
| `GET` | `/api/members/{userId}/overview` | токен + членство | Чужой профиль одним ответом: карточка, репутация записями, голоса, передачи доверия (`BR-JOIN-9`) |
| `GET` | `/api/me/overview` | токен | Сводка своего профиля: профиль, репутация, запас признания, доверие, открытые голоса, задачи лидера, подзадачи исполнителя (`BR-WEB-11`) |
| `PATCH` | `/api/auth/me` | токен | Правка своего имени и описания; отсутствующее поле — «не менять» (`BR-JOIN-6`) |
| `POST` | `/api/me/avatar` | токен | Замена своего фото (`BR-JOIN-7`) |
| `DELETE` | `/api/me/avatar` | токен | Удаление своего фото (`BR-JOIN-7`) |
| `GET` | `/api/avatars/{userId}` | токен; чужое — + членство | Файл фото профиля: своё всегда, чужое — действующему члену того же сообщества. Нет файла или доступа — `404` (`BR-JOIN-7`, `BR-PRIV-1`, `BR-WEB-12`) |
| `GET` | `/api/events` | токен + членство | SSE-поток событий сообщества (`text/event-stream`): `MESSAGE_POSTED`, `VOTE_CHANGED`, `REPORT_POSTED`, `TASK_CLOSED`; события отчёта и закрытия несут `taskId` (`BR-DISC-1`, `BR-VOTE-4`) |

Коды состояний по смыслу: `400` — некорректные данные, слишком большой файл
или трата сверх остатка, `401` — нет/просрочен токен либо аккаунт недоступен,
`403` — действие требует членства или мандата лидера, `404` — объекта нет или
он в чужом сообществе (неразличимо осознанно, `BR-PRIV-1`), `409` — действие
уже невозможно (заявка подана, голос уже подан, голосование не идёт).

Ошибки приходят в формате `application/problem+json` (`title`, `detail`,
`status`, `timestamp`), поэтому клиент показывает `detail` человеку.

## Правило приёма в сообщество

Порог приёма — требования `BR-JOIN-5` и `BR-LIMIT-3`; расчёт живёт в
[`JoinRequestService.requiredAccepts`](src/main/java/ru/peerflow/community/service/JoinRequestService.java)
(округление вверх, минимум один голос, заявитель не считается, досрочный отказ
при недостижимом пороге). Доля настраивается свойством
`peerflow.thresholds.join-accept-ratio`.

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
  кладёт аватары в подкаталог `avatars/` под именем `<id>.<ext>` (при замене
  фото — `<id>-<время>.<ext>`, чтобы ссылка менялась вместе с файлом).
  Принимаются только `png`, `jpg`, `jpeg`, `webp`, размер — не больше 5 МБ.
- [`ReportStorage`](src/main/java/ru/peerflow/report/service/ReportStorage.java)
  кладёт файлы отчётов в подкаталог `reports/`. Принимаются `pdf`, `txt`, `md`,
  `csv`, `png`, `jpg`, `jpeg`, `webp`, `doc`, `docx`, `xls`, `xlsx`, `ppt`,
  `pptx`, `odt`, `ods`, `odp`, размер — не больше 10 МБ.
- [`ProposalImageStorage`](src/main/java/ru/peerflow/proposal/service/ProposalImageStorage.java)
  кладёт картинки описаний предложений в подкаталог `proposals/` под случайным
  именем `<uuid>.<ext>`: файл загружается до внесения предложения, а имя не
  должно угадываться. Принимаются только `png`, `jpg`, `jpeg`, `webp`, размер —
  не больше 10 МБ. Картинка привязывается к предложению в момент его создания по
  якорю `[[image:<id>]]` в описании (`BR-FORMAT-3`).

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
| `peerflow.thresholds.runoff-duration` | `PT24H` | `BR-LIMIT-9`, `BR-VOTE-19` |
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

`generated.ts` — только для сверки вручную: клиент пользуется ручными типами
из `web/src/shared/api/types.ts`, где рядом с полями стоят ссылки на `BR-*`.
Файл не хранится в репозитории: он отражает состояние конкретного запущенного
сервера и пересоздаётся командой выше.

## Развёртывание

Обычный путь — автовыкатка: CI собирает и проверяет образ, `Deploy` ставит его
на стенд без пересборки на сервере. Руками — `Deploy` → **Run workflow**.
Подробности, настройка секретов, откат и доступ к базе стенда — в
[`deploy/README.md`](deploy/README.md).

- [`Dockerfile`](Dockerfile) — многоступенчатая сборка: сначала `node:22-alpine`
  собирает веб-клиент, затем `eclipse-temurin:21` собирает сервер и кладёт
  `web/dist` в его статику. `gradle.properties` в образ не копируется (в нём
  локальный путь к JDK Windows, чужой для Linux).
- [`compose.prod.yaml`](compose.prod.yaml) — `postgres:17` и backend; контекст
  сборки — корень репозитория (нужны `web/` и `backend/`), лишнее отсекает
  [`.dockerignore`](../.dockerignore). Наружу публикуется только
  `127.0.0.1:8082`, его проксирует хост-nginx
  ([`deploy/nginx-peerflow.conf`](deploy/nginx-peerflow.conf)).
- Память JVM ограничена (`JAVA_OPTS=-Xmx256m`): сервер делят с другим
  приложением.
- Секреты — в `.env` вне клона (в git не попадает): `POSTGRES_PASSWORD`,
  `PEERFLOW_JWT_SECRET` (не короче 32 символов).
- Вложения переживают пересоздание контейнеров: `peerflow.storage.root`
  смонтирован named volume `peerflow_attachments`.
- `backend/deploy.sh` — устаревший запасной путь: пересобирает образ на сервере.
  Нужен, только если GHCR недоступен; выкатывать надо проверенный образ, а не
  локальную пересборку.
- Фактическое окружение PeerFlow — `https://demiapp.ru:8443/` (тестовый
  сервер), `mayakspace.com` — будущий кооперативный хост.

## Тесты

```powershell
.\gradlew.bat test
```

Тестов много и они предметные: у каждого домена есть проверки правил, у каждой
точки API — контрактные. Имена классов `*Test` описывают, что проверяется, а в
`javadoc` стоит ID требования (`BR-…`) — по нему от теста находится правило и
наоборот. Перечня классов здесь нет: он устаревает после каждого нового теста.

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

