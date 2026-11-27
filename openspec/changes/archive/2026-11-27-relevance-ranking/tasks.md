# Tasks

## 1. Схема и значения меток

- [x] 1.1 Миграция `V14__relevance_marks.sql`: удалить строки `message_reaction`, сменить ограничение `ck_message_reaction_kind` на `('UP', 'DOWN')`, создать `proposal_reaction` (предложение, член, вид, время) с уникальностью `(proposal_id, member_id)` и внешними ключами; проверить, что `cd backend; .\gradlew.bat test` стартует без ошибок Flyway и Hibernate `validate`.
- [x] 1.2 Переименовать `ReactionKind` в `RelevanceMark` со значениями `UP`, `DOWN` в домене `relevance`; удалить `SPAM` и счётчик скрытий; проверить, что проект компилируется и нет ссылок на `ReactionKind`.
- [x] 1.3 Добавить `PeerflowThresholds.relevanceWindow` с `@DefaultValue("PT5H")`, удалить `spamHideMarks` и строку `spam-hide-marks` из `application.yml`; проверить `PeerflowThresholdsTest` — умолчание 5 часов и отсутствие порога скрытия.

## 2. Правило значимости в домене

- [x] 2.1 Реализовать `Relevance` (признак ожидания, значимость, момент создания) и компаратор, где ноль меток в пределах окна идёт выше, затем по возрастанию даты, затем по убыванию значимости, затем по возрастанию даты; проверить юнит-тестами все пять порядков, включая отрицательную значимость.
- [x] 2.2 Проверить границы окна: объект ровно на 5 часах уже не в блоке ожидания, объект на 4:59 — в блоке; граница определяется `Clock`, а не `Instant.now()`.
- [x] 2.3 Проверить, что `+2/−2` не считается неоценённым и уходит в общий порядок со значимостью 0.

## 3. Метки сообщений

- [x] 3.1 Перевести `Message` на `RelevanceMark`: `upCount`, `downCount`, `relevance()`, запрет метки собственного сообщения в `react`; удалить `spamCount` и `isHidden`; проверить тестами «своё нельзя», «смена метки», «одна на человека».
- [x] 3.2 Переписать `MessageOrder` на компаратор из `relevance`, убрать прежние `POPULAR`/`NEWEST` и их правило «плюсы, затем минусы»; проверить `MessageRankingTest` после переписывания.
- [x] 3.3 Убрать скрытие из `DiscussionService`: не фильтровать ветку, не считать `hidden`, не отдавать его в ответе; удалить поле из `ThreadResponse`, а из `MessageResponse` убрать счётчики «спам/скрыто» и добавить `relevance`, `waitingForReview`, `canMark` — проверить `DiscussionServiceTest` и `DiscussionControllerTest`. *В задаче стояло `justCreated`; поле названо `waitingForReview`, потому что оно означает «ждёт оценки» (`BR-REL-3`), а не «только что создано».*
- [x] 3.4 Переименовать сортировку `popular` → `relevant` в `MessageSort` и `MessageSort.parse`, сохранив `new` и отказ на неизвестном значении; проверить тест на `400` для старого `popular`.

## 4. Метки предложений

- [x] 4.1 Сущность `ProposalMark` с уникальностью «предложение + человек», коллекция в `Proposal`, метод `relevance()` и запрет метки собственного предложения; проверить тестами запрет своего и уникальность на уровне БД. *Сущность названа `ProposalReaction`, таблица — `proposal_reaction`; решение зафиксировано в `design.md`.*
- [x] 4.2 Точка `POST /api/proposals/{id}/marks` с телом `{kind}` и членством по образцу реакций; проверить `ProposalControllerTest` на `200` с обновлённым предложением, на `400` без вида метки и на отказ не члену (`403`). *В задаче стояло `201`; выбран `200` — как у `POST /api/proposals/{id}/votes`, потому что обе точки возвращают изменённый ресурс, а не создают новый по адресу.*
- [x] 4.3 Заменить `Proposal.popularity()` на `relevance()` в `ProposalService.comparatorFor`, убрать `messageAuthors` из ранжирования, оставив `participants` справочно; проверить, что список с прежним `sort=popular` даёт `400`.
- [x] 4.4 Переименовать `ProposalSort.POPULAR` → `RELEVANT` с параметром `relevant`; проверить `ProposalRankingTest` после переписывания, включая сценарий «участники не поднимают» и «голоса не поднимают».
- [x] 4.5 Убрать `popularity` из `ProposalResponse`, добавить `relevance`, `up`, `down`, `waitingForReview`; проверить, что ответ списка и карточки не содержит удалённого поля.

## 5. Клиент

- [x] 5.1 Перевести DTO и модели (`MessageDto`, `MessageDto.plus/minus/spam`, `DiscussionMessage`, `ReactionKind`, `ProposalSummary`) на две метки и значимость; проверить сборку `cd android; .\gradlew.bat :app:assembleDebug`.
- [x] 5.2 Заменить три кнопки реакции на две стрелки в `DiscussionSection`, убрать плашку «N скрыто», добавить подпись «по делу / не по делу»; проверить, что у своего сообщения кнопки недоступны.
- [x] 5.3 Добавить метки и значимость на карточку предложения в списке и в детали, заменить 🔥 популярности на счётчики стрелок, переименовать сортировку в «По делу»; проверить, что заголовок «Ждёт оценки» рисуется по флагу с сервера без пересортировки.
- [x] 5.4 Обновить демо-данные экрана «боль» под две метки или убрать из них третью; проверить `DemoDataTest`.
- [x] 5.5 Переписать клиентские тесты `DiscussionViewModelTest`, `ProposalViewModelTest` и фейки на новую модель; проверить `cd android; .\gradlew.bat :app:testDebugUnitTest`.

## 6. Документация

- [x] 6.1 Обновить `docs/architecture.md`: домен `relevance`, таблица `proposal_reaction`, миграция `V14`, трассировка `BR-REL-*` и `BR-LIMIT-7`, удаление `spam-hiding` и порога скрытия; проверить, что каждая ссылка на спеку ведёт в существующий файл.

## 7. Сквозная проверка

- [x] 7.1 Прогнать `openspec validate --all --strict` и убедиться, что после архива спека `spam-hiding` не осталась пустой.
- [x] 7.2 Прогнать `cd backend; .\gradlew.bat test` и `cd android; .\gradlew.bat :app:testDebugUnitTest`; все тесты проходят, упоминаний «спам» и скрытия в рабочем коде нет.

## Workflow follow-up

- Проверить соответствие дельт и кода на ревью.
- Архивировать change: `openspec archive relevance-ranking --yes`.
- Убедиться, что `openspec/specs/spam-hiding/` удалён целиком, а `relevance` появился в `openspec/specs/`.
