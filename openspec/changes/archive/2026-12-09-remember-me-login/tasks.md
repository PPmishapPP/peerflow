# Tasks

## 1. Сервер: признак «запомнить» в запросах и в токене

- [x] 1.1 Добавить необязательное поле `rememberMe` в `LoginRequest` и
  `RegisterRequest`: отсутствие поля означает `false`, чтобы старый клиент без
  выбора сохранял прежнее поведение (`design.md`, раздел Risks). Проверить
  тестами `AuthControllerTest`: вход без поля проходит и выдаёт токен со сроком,
  вход с `rememberMe: false` — тоже.
- [x] 1.2 `TokenService.issue(user, remember)`: при `remember = true` claim `exp`
  не ставится вообще, `IssuedToken.expiresAt` — `null`; при `false` — прежний
  `now + properties.ttl()`. Проверить unit-тестами: у бессрочного токена нет
  `exp`, у обычного он равен ожидаемому моменту.
- [x] 1.3 Прокинуть флаг из `AuthService.login` и `AuthService.register` в
  `TokenService`; `AuthResponse.expiresAt` становится nullable. Проверить тестом:
  регистрация с `rememberMe: true` возвращает `expiresAt: null` и непустой
  токен, регистрация без поля — непустой `expiresAt` (`BR-JOIN-1`).

## 2. Сервер: приём бессрочного токена

- [x] 2.1 `JwtConfig.jwtDecoder` собрать через
  `JwtValidators.createDefaultWithValidators(...)` с явным
  `JwtTimestampValidator` и `setAllowEmptyExpiryClaim(true)`
  (`design.md`, решение 2). Проверить тестом на контейнере: токен из 1.2 без
  `exp` принимается `GET /api/auth/me`, а токен с истёкшим `exp` по-прежнему
  отклоняется `401` — чтобы разрешение не превратилось в «любой токен годится».

## 3. Клиент: хранилище по выбору, сессия без потерь

- [x] 3.1 `TokenStore.write(token, remember)`: `localStorage` при `true`,
  `sessionStorage` иначе; `read()` проверяет оба хранилища; `clear()` чистит
  оба. Обновить `createMemoryTokenStore` тем же флагом. Проверить unit-тестами
  `tokenStore`: запись с галочкой и без попадает в разные хранилища, чтение
  находит оба, очистка убирает оба, недоступное хранилище не бросает исключение
  (`BR-WEB-4`).
- [x] 3.2 `SessionProvider.signedIn(token, remember)` пробрасывает флаг в
  хранилище; `AuthResponse.expiresAt` в `types.ts` — `string | null`. Проверить
  тестом `SessionProvider`: вход с `remember = true` оставляет токен после
  создания нового провайдера, вход с `false` — тоже (в пределах того же
  хранилища), и токен не пишется в оба места одновременно.
- [x] 3.3 `SessionProvider.loadProfile` различает `401` и прочие ошибки: `401`
  стирает токен и объясняет конец сессии, сетевая ошибка оставляет токен и
  показывает состояние «нет связи» с повтором (`design.md`, решение 5).
  Проверить тестами: `NetworkError` при старте не очищает `tokenStore` и не
  показывает «Сессия истекла»; повтор после возврата связи приводит в
  `authenticated` без нового входа.

## 4. Клиент: галочка на экранах входа и регистрации

- [x] 4.1 Добавить в `shared/ui/components.tsx` элемент галочки в стиле
  остальных полей (подпись, `id`, доступность с клавиатуры). Проверить тестом
  компонента: клик по подписи переключает, состояние читается по `aria-checked`
  или `checked`.
- [x] 4.2 `LoginScreen`: галочка «Запомнить меня», нажата по умолчанию; выбор
  уходит в `api.login(login, password, remember)` и дальше в `signedIn`.
  Проверить тестами: по умолчанию запрос содержит `remember: true`; снятая
  галочка отправляет `false`; отсутствие отправленного поля в теле не
  случается (значение всегда явное).
- [x] 4.3 `RegisterScreen`: та же галочка, нажата по умолчанию, значение
  добавляется в JSON-часть multipart-запроса. Проверить тестом: тело
  зарегистрированной формы содержит `rememberMe: true`, снятая галочка —
  `false` (`BR-JOIN-1`, `BR-WEB-4`).

## 5. Документация

- [x] 5.1 Описать `rememberMe` в `backend/README.md` для `/api/auth/login` и
  `/api/auth/register`: необязательное поле, умолчание `false`, смысл для срока
  токена. Проверить, что таблица совпадает с фактическим контрактом из 1.3 и
  2.1 (ручная сверка с `LoginRequest`/`AuthResponse`).

## 6. Сквозная проверка

- [x] 6.1 Дополнить `scripts/e2e/run.mjs` шагом: вход с `rememberMe: true`
  даёт непустой токен и `expiresAt: null`, этот токен проходит
  `GET /api/auth/me`. Прогнать
  `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/e2e/reset-db.ps1 -Force`,
  затем `start-server.ps1` и `node scripts/e2e/run.mjs` — прогон зелёный.
- [x] 6.2 Прогнать `cd backend; .\gradlew.bat test` и `cd web; npm test`,
  затем `openspec validate --all --strict`.

## Workflow follow-up

- Заархивировать change после ревью: `openspec archive remember-me-login --yes`.
- Проверить, что дельта влилась в `openspec/specs/membership` и
  `openspec/specs/web-client` и что README с командами не разошёлся с
  реализацией.
