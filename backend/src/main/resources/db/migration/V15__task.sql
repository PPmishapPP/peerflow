-- V15__task.sql
--
-- Задача как отдельная сущность (BR-TASK-1, BR-TASK-2, BR-TASK-4, BR-TASK-5).
--
-- Почему отдельная таблица, а не ещё одна стадия proposal. У задачи другой
-- владелец лидера, бюджета, отчётов и закрытия, и они должны исчезать вместе с
-- задачей, а не с предложением. Предложение после решения остаётся читаемым
-- архивом (BR-LIFE-2, BR-TASK-2), а задача живёт своей жизнью: её можно
-- закрыть, она может остаться без лидера (BR-TASK-4), и закрытая задача только
-- читается (BR-TASK-5).
--
-- UNIQUE (proposal_id) — это и есть правило «одно решение — одна задача»
-- (BR-TASK-1): идемпотентность создания держит база, а не проверка в сервисе.
-- Поэтому же задачу нельзя создать «из воздуха»: без предложения строки нет.
--
-- Почему community_id продублирован. Список задач фильтруется по сообществу
-- (BR-PRIV-1, BR-RANK-5), и без этой колонки каждый запрос списка джойнил бы
-- proposal только ради фильтра. Значение выводится из предложения и после
-- создания не меняется — второго источника правды здесь нет.
--
-- Стадии задачи: IN_WORK — работа идёт, CLOSED — сообщество признало её
-- выполненной (BR-LIFE-9). Стадия предложения после решения — ACCEPTED, и
-- итог работы живёт именно здесь.
CREATE TABLE task (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    proposal_id       uuid        NOT NULL,
    community_id      uuid        NOT NULL,
    stage             varchar(16) NOT NULL DEFAULT 'IN_WORK',
    task_budget       bigint,
    created_at        timestamptz NOT NULL DEFAULT now(),
    decided_at        timestamptz,
    closure_opened_at timestamptz,

    CONSTRAINT fk_task_proposal
        FOREIGN KEY (proposal_id) REFERENCES proposal (id) ON DELETE CASCADE,
    CONSTRAINT fk_task_community
        FOREIGN KEY (community_id) REFERENCES community (id),

    -- BR-TASK-1: одно решение — одна задача.
    CONSTRAINT uk_task_proposal UNIQUE (proposal_id),

    CONSTRAINT ck_task_stage
        CHECK (stage IN ('IN_WORK', 'CLOSED')),

    -- Бюджет задачи — цена действующего лидера (BR-BUDGET-3, BR-BUDGET-7).
    -- Пусто, пока лидера нет: задача может ждать поддержанного кандидата
    -- (BR-TASK-4), и ноль вместо «не назначен» выглядел бы как нулевая цена.
    CONSTRAINT ck_task_budget CHECK (task_budget IS NULL OR task_budget > 0)
);

COMMENT ON TABLE task IS
    'Работа по принятому предложению: лидер, бюджет, отчёты и закрытие (BR-TASK-1)';
COMMENT ON COLUMN task.stage IS
    'IN_WORK — работа идёт, CLOSED — сообщество признало работу выполненной (BR-LIFE-9)';
COMMENT ON COLUMN task.task_budget IS
    'Цена действующего лидера (BR-BUDGET-3, BR-BUDGET-7); пусто, пока лидера нет';

-- Раздел «Задачи» сортируется по новизне и по цене (BR-RANK-4), а закрытые
-- задачи из него уходят (BR-RANK-5) — поэтому индекс ведёт от сообщества,
-- стадии и даты создания.
CREATE INDEX idx_task_community_stage_created_at
    ON task (community_id, stage, created_at DESC);

-- Перенос данных: у каждого принятого предложения появляется задача.
--
-- Стадия берётся из предложения (IN_WORK или CLOSED): итог работы уже
-- состоялся, и терять его при разделении нельзя. created_at — момент решения,
-- а не внесения: задача начинается тогда, когда сообщество сказало «делаем».
-- Бюджет задачи — цена действовавшего лидера; он переезжает вместе с задачей.
INSERT INTO task (proposal_id, community_id, stage, task_budget, created_at,
                  decided_at, closure_opened_at)
SELECT proposal.id,
       proposal.community_id,
       proposal.stage,
       proposal.task_budget,
       coalesce(proposal.decided_at, proposal.created_at),
       proposal.decided_at,
       proposal.closure_opened_at
FROM proposal
WHERE proposal.stage IN ('IN_WORK', 'CLOSED');
