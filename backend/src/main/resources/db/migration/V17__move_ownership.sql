-- V17__move_ownership.sql
--
-- Владение работой переезжает с предложения на задачу
-- (BR-TASK-1, BR-LEADER-1, BR-LEADER-9, BR-BUDGET-3, BR-BUDGET-4,
-- BR-LIFE-8, BR-LIFE-9, BR-REP-1).
--
-- Правило разделения: всё, что существует только после решения «делаем»,
-- принадлежит задаче; всё, что бывает до решения, — предложению. Отсюда две
-- группы изменений в этом файле.
--
-- 1. Кандидатуры. Выдвинуться можно и до решения (BR-LEADER-1, BR-LEADER-2),
--    и тогда задачи ещё нет. Поэтому кандидатура по предложению живёт в
--    отдельной таблице candidacy, а candidate остаётся за задачей. Двух
--    владельцев у строки нет: nullable-ссылка на задачу сделала бы «кандидата
--    без задачи» законным состоянием схемы.
--
-- 2. Мандаты, голоса закрытия, траты и репутация. Они появляются только у
--    задачи, поэтому proposal_id заменяется на task_id.
--
-- Журнал доверия (legitimacy_event) остаётся на proposal_id осознанно: он
-- защищён триггером «только дописывать» (BR-LEGIT-5), и перепривязка
-- потребовала бы UPDATE, то есть ослабления гарантии ради одной миграции.
-- Задача ровно одна на предложение (uk_task_proposal), поэтому журнал
-- предложения и есть журнал задачи, и независимость по задачам сохраняется
-- (BR-LEGIT-3, BR-LEADER-8).

------------------------------------------------------------------
-- 1. Кандидатуры по предложению
------------------------------------------------------------------

CREATE TABLE candidacy (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    proposal_id uuid        NOT NULL,
    member_id   uuid        NOT NULL,
    price       bigint      NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_candidacy_proposal
        FOREIGN KEY (proposal_id) REFERENCES proposal (id) ON DELETE CASCADE,
    CONSTRAINT fk_candidacy_member
        FOREIGN KEY (member_id) REFERENCES app_user (id),

    -- BR-LEADER-1: одна кандидатура на человека по предложению; повторное
    -- выдвижение обновляет цену, а не добавляет строку.
    CONSTRAINT uk_candidacy_proposal_member UNIQUE (proposal_id, member_id),

    CONSTRAINT ck_candidacy_price CHECK (price > 0)
);

COMMENT ON TABLE candidacy IS
    'Кандидатура по предложению до решения «делаем» (BR-LEADER-1, BR-LEADER-2)';

CREATE INDEX idx_candidacy_proposal ON candidacy (proposal_id, created_at);

-- Кандидатуры предложений, которые ещё не стали задачами, переезжают в
-- candidacy.
INSERT INTO candidacy (proposal_id, member_id, price, created_at)
SELECT candidate.proposal_id, candidate.member_id, candidate.price,
       candidate.created_at
FROM candidate
WHERE NOT EXISTS (
    SELECT 1 FROM task WHERE task.proposal_id = candidate.proposal_id
);

DELETE FROM candidate
WHERE NOT EXISTS (
    SELECT 1 FROM task WHERE task.proposal_id = candidate.proposal_id
);

-- Оставшиеся кандидатуры принадлежат задачам: вместо предложения — задача.
ALTER TABLE candidate
    ADD COLUMN task_id uuid;

UPDATE candidate
SET task_id = task.id
FROM task
WHERE task.proposal_id = candidate.proposal_id;

ALTER TABLE candidate
    ALTER COLUMN task_id SET NOT NULL,
    ADD CONSTRAINT fk_candidate_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE;

ALTER TABLE candidate
    DROP CONSTRAINT fk_candidate_proposal,
    DROP COLUMN proposal_id;

DROP INDEX IF EXISTS uk_candidate_proposal_member;

-- BR-LEADER-1: одна кандидатура на человека по задаче.
CREATE UNIQUE INDEX uk_candidate_task_member
    ON candidate (task_id, member_id);

CREATE INDEX idx_candidate_task ON candidate (task_id, created_at);

------------------------------------------------------------------
-- 2. Мандаты, закрытие, траты, репутация — на task_id
------------------------------------------------------------------

-- Мандаты лидера (BR-LEGIT-4, BR-LEADER-9).
ALTER TABLE leader_mandate
    ADD COLUMN task_id uuid;

UPDATE leader_mandate
SET task_id = task.id
FROM task
WHERE task.proposal_id = leader_mandate.proposal_id;

-- Мандат без задачи в корректных данных невозможен: лидер появляется только
-- у созданной задачи. Если такие строки есть — данные противоречат правилу,
-- и молча терять их нельзя.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM leader_mandate WHERE task_id IS NULL) THEN
        RAISE EXCEPTION
            'мандат без задачи: лидер может быть только у созданной задачи';
    END IF;
END $$;

ALTER TABLE leader_mandate
    ALTER COLUMN task_id SET NOT NULL,
    ADD CONSTRAINT fk_leader_mandate_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE;

ALTER TABLE leader_mandate
    DROP CONSTRAINT fk_leader_mandate_proposal,
    DROP COLUMN proposal_id;

DROP INDEX IF EXISTS uk_leader_mandate_active;
DROP INDEX IF EXISTS idx_leader_mandate_proposal;

-- BR-LEGIT-4: действующий мандат у задачи ровно один.
CREATE UNIQUE INDEX uk_leader_mandate_active
    ON leader_mandate (task_id)
    WHERE ended_at IS NULL;

CREATE INDEX idx_leader_mandate_task
    ON leader_mandate (task_id, started_at);

-- Причины завершения мандата (BR-LEADER-9, BR-LEADER-10).
--
-- MANDATE_LOST означал «поддержка упала ниже порога удержания». Порога больше
-- нет: мандат кончается, когда лидера обошли или когда поддержка кончилась.
-- Две разные причины вместо одной — чтобы человек видел, что именно случилось.
ALTER TABLE leader_mandate
    DROP CONSTRAINT ck_leader_mandate_reason;

ALTER TABLE leader_mandate
    ADD CONSTRAINT ck_leader_mandate_reason
        CHECK (end_reason IS NULL
            OR end_reason IN ('OVERTAKEN', 'UNSUPPORTED', 'TASK_CLOSED'));

-- Голоса «выполнено / не выполнено» (BR-OVER-9, BR-LIFE-9): вопрос задачи.
ALTER TABLE closure_vote
    ADD COLUMN task_id uuid;

UPDATE closure_vote
SET task_id = task.id
FROM task
WHERE task.proposal_id = closure_vote.proposal_id;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM closure_vote WHERE task_id IS NULL) THEN
        RAISE EXCEPTION
            'голос закрытия без задачи: закрывают только созданную задачу';
    END IF;
END $$;

ALTER TABLE closure_vote
    ALTER COLUMN task_id SET NOT NULL,
    ADD CONSTRAINT fk_closure_vote_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE;

ALTER TABLE closure_vote
    DROP CONSTRAINT fk_closure_vote_proposal,
    DROP COLUMN proposal_id;

DROP INDEX IF EXISTS uk_closure_vote_proposal_voter;

-- BR-VOTE-2: один голос на человека по задаче.
CREATE UNIQUE INDEX uk_closure_vote_task_voter
    ON closure_vote (task_id, voter_id);

-- Траты бюджета (BR-BUDGET-4, BR-BUDGET-7).
ALTER TABLE budget_expense
    ADD COLUMN task_id uuid;

UPDATE budget_expense
SET task_id = task.id
FROM task
WHERE task.proposal_id = budget_expense.proposal_id;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM budget_expense WHERE task_id IS NULL) THEN
        RAISE EXCEPTION
            'трата без задачи: бюджет тратит только лидер созданной задачи';
    END IF;
END $$;

ALTER TABLE budget_expense
    ALTER COLUMN task_id SET NOT NULL,
    ADD CONSTRAINT fk_budget_expense_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE;

ALTER TABLE budget_expense
    DROP CONSTRAINT fk_budget_expense_proposal,
    DROP COLUMN proposal_id;

DROP INDEX IF EXISTS idx_budget_expense_proposal;

CREATE INDEX idx_budget_expense_task
    ON budget_expense (task_id, created_at);

-- Репутация (BR-REP-1). Начисляется за закрытую задачу, поэтому владелец —
-- задача, а не предложение.
--
-- Триггер append-only (V9) снимается на время переноса: это единственное
-- допустимое изменение журнала — смена владельца при разделении сущностей,
-- сами очки и причина не меняются. После переноса гарантия возвращается.
DROP TRIGGER trg_reputation_ledger_no_update ON reputation_ledger;

ALTER TABLE reputation_ledger
    ADD COLUMN task_id uuid;

UPDATE reputation_ledger
SET task_id = task.id
FROM task
WHERE task.proposal_id = reputation_ledger.proposal_id;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM reputation_ledger WHERE task_id IS NULL) THEN
        RAISE EXCEPTION
            'начисление репутации без задачи: репутацию дают только за задачу';
    END IF;
END $$;

ALTER TABLE reputation_ledger
    ALTER COLUMN task_id SET NOT NULL,
    ADD CONSTRAINT fk_reputation_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE;

ALTER TABLE reputation_ledger
    DROP CONSTRAINT fk_reputation_proposal,
    DROP COLUMN proposal_id;

DROP INDEX IF EXISTS uk_reputation_ledger_proposal;

-- BR-REP-1: одно начисление на задачу — повторное закрытие не удваивает
-- репутацию.
CREATE UNIQUE INDEX uk_reputation_ledger_task
    ON reputation_ledger (task_id);

CREATE TRIGGER trg_reputation_ledger_no_update
    BEFORE UPDATE ON reputation_ledger
    FOR EACH ROW EXECUTE FUNCTION reputation_ledger_is_append_only();
