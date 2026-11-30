-- V18__proposal_stages.sql
--
-- Предложение перестаёт изображать работу (BR-LIFE-2, BR-LIFE-4, BR-TASK-1).
--
-- Стадии IN_WORK и CLOSED означали «работа идёт» и «работа закрыта» — это
-- состояния задачи, а не предложения. После разделения у предложения остаётся
-- ровно три состояния: идёт обсуждение, решение «делаем», решение «не делаем».
--
-- Почему ACCEPTED, а не «оставить IN_WORK»: имя стадии — это правило, и
-- IN_WORK говорило бы, что предложение само по себе в работе. Принятое
-- предложение — архив решения (BR-LIFE-2); работа идёт по задаче.
--
-- Порядок важен: сначала снимается прежнее ограничение, и только потом
-- переводятся строки. Прежний ck_proposal_stage знал IN_WORK и CLOSED, но не
-- ACCEPTED, поэтому UPDATE до DROP падал на первом же принятом предложении
-- («новая строка нарушает ограничение-проверку ck_proposal_stage»). На пустой
-- базе такой ошибки не видно — обновлять нечего.
ALTER TABLE proposal
    DROP CONSTRAINT ck_proposal_stage;

UPDATE proposal
SET stage = 'ACCEPTED'
WHERE stage IN ('IN_WORK', 'CLOSED');

ALTER TABLE proposal
    ADD CONSTRAINT ck_proposal_stage
        CHECK (stage IN ('DISCUSSION', 'ACCEPTED', 'REJECTED'));

COMMENT ON COLUMN proposal.stage IS
    'DISCUSSION — идёт обсуждение; ACCEPTED — сообщество решило «делаем» (BR-LIFE-4); REJECTED — «не делаем»';

-- Бюджет задачи и начало закрытия переехали в task (V15). Держать их ещё и
-- здесь значило бы иметь два источника правды о цене лидера и начале
-- процедуры закрытия (BR-BUDGET-3, BR-BUDGET-7, BR-LIFE-8).
ALTER TABLE proposal
    DROP CONSTRAINT ck_proposal_task_budget;

ALTER TABLE proposal
    DROP COLUMN task_budget,
    DROP COLUMN closure_opened_at;

-- Стадия задачи живёт в task (V15), и её итог тоже проверяется базой.
COMMENT ON TABLE proposal IS
    'Предложение сообщества: вопрос «делаем ли»; работа по нему — в task (BR-TASK-1)';

