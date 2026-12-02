-- V19__subtask.sql
--
-- Подзадача — внутренняя единица работы внутри задачи (BR-SUB-1 – BR-SUB-11).
--
-- Почему отдельная таблица, а не task с parent_id. Тогда task.getProposal()
-- перестаёт быть обязательным, а лидерство, бюджет и закрытие начинают
-- отвечать «применимо ли это к ветке». С отдельной сущностью задача остаётся
-- ровно тем, чем была, а подзадача не может случайно получить мандат, бюджет
-- или голосование сообщества.
--
-- parent_id — ссылка на другую подзадачу той же задачи: дерево любой глубины
-- (BR-SUB-1). task_id есть у каждой строки независимо от глубины, поэтому
-- заморозка ветки проверяется по корню без обхода дерева (BR-SUB-9).
--
-- executor_id nullable осознанно (BR-SUB-3): пустое поле значит не «никто», а
-- «тот, кто сейчас ведёт задачу». При смене лидера исполняющий меняется сам,
-- и переписывать подзадачу не нужно.
CREATE TABLE subtask (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id     uuid        NOT NULL,
    parent_id   uuid,
    title       text        NOT NULL,
    description text        NOT NULL,
    executor_id uuid,
    stage       varchar(16) NOT NULL DEFAULT 'IN_WORK',
    created_at  timestamptz NOT NULL DEFAULT now(),
    claimed_at  timestamptz,
    closed_at   timestamptz,

    CONSTRAINT fk_subtask_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE,
    CONSTRAINT fk_subtask_parent
        FOREIGN KEY (parent_id) REFERENCES subtask (id) ON DELETE CASCADE,
    CONSTRAINT fk_subtask_executor
        FOREIGN KEY (executor_id) REFERENCES app_user (id),

    -- BR-SUB-1: подзадача без заголовка или описания не создаётся.
    CONSTRAINT ck_subtask_title_not_blank CHECK (btrim(title) <> ''),
    CONSTRAINT ck_subtask_description_not_blank CHECK (btrim(description) <> ''),

    -- BR-SUB-5: стадии подзадачи.
    CONSTRAINT ck_subtask_stage
        CHECK (stage IN ('IN_WORK', 'ON_REVIEW', 'CLOSED'))
);

COMMENT ON TABLE subtask IS
    'Внутренняя единица работы внутри задачи: лидер дробит работу сам (BR-SUB-1)';
COMMENT ON COLUMN subtask.parent_id IS
    'Родительская подзадача той же задачи; пусто — верхний уровень (BR-SUB-1)';
COMMENT ON COLUMN subtask.executor_id IS
    'Назначенный исполнитель; пусто — исполняет действующий лидер задачи (BR-SUB-3)';
COMMENT ON COLUMN subtask.stage IS
    'IN_WORK — в работе, ON_REVIEW — ждёт подтверждения лидера, CLOSED — закрыта (BR-SUB-5)';

-- Дерево задачи читается одним запросом и раскладывается по родителю: индекс
-- ведёт от задачи к родителю и порядку создания.
CREATE INDEX idx_subtask_task_parent_created_at
    ON subtask (task_id, parent_id, created_at, id);

-- BR-SUB-11: профиль показывает подзадачи, где человек исполнитель.
CREATE INDEX idx_subtask_executor_id
    ON subtask (executor_id);
