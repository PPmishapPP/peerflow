-- V21__recognition.sql
--
-- Признание — вторая величина рядом с репутацией (BR-RECOG-1 – BR-RECOG-4).
--
-- Почему отдельная таблица, а не поле в app_user. Запас признания
-- возобновляется по норме в сутки и сгорает сверх потолка (BR-RECOG-2).
-- Хранить только «сколько осталось» нельзя: остаток зависит от того, когда он
-- считался, и без момента последнего пополнения человек, вернувшийся через
-- месяц, получил бы ноль вместо потолка. Поэтому хранятся два числа — остаток
-- на момент пополнения и сам момент, — а текущий запас считается при чтении
-- (design.md, решение 1). Планировщика в MVP нет, и второго места, где живёт
-- правило пополнения, быть не должно.
--
-- Почему журнал жестов отдельный, а не только строка репутации. Журнал
-- репутации отвечает «что я получил», а нужен ещё ответ «кто отдал и что
-- потратил» (BR-RECOG-4). Без отдельной записи происхождение было бы
-- односторонним: получатель видит сумму, но проверить, что дающий
-- действительно имел это признание, нечем.
--
-- Предмет жеста — задача или подзадача (BR-RECOG-3). Ссылка полиморфная
-- (subject_kind + subject_id) осознанно: две nullable-колонки дали бы схеме
-- состояние «жест сразу за двумя работами». Работы в продукте не удаляются —
-- у задачи и подзадачи нет операции удаления, — поэтому внешнего ключа на
-- полиморфную пару не требуется.
CREATE TABLE recognition_gift (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    from_member_id uuid        NOT NULL,
    to_member_id   uuid        NOT NULL,
    subject_kind   varchar(16) NOT NULL,
    subject_id     uuid        NOT NULL,
    points         bigint      NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_recognition_gift_from
        FOREIGN KEY (from_member_id) REFERENCES app_user (id),
    CONSTRAINT fk_recognition_gift_to
        FOREIGN KEY (to_member_id) REFERENCES app_user (id),

    CONSTRAINT ck_recognition_gift_subject_kind
        CHECK (subject_kind IN ('TASK', 'SUBTASK')),
    -- BR-RECOG-3: жест передаёт признание, а не забирает его.
    CONSTRAINT ck_recognition_gift_points_positive CHECK (points > 0),
    -- BR-RECOG-3: признать себя невозможно.
    CONSTRAINT ck_recognition_gift_not_self
        CHECK (from_member_id <> to_member_id)
);

COMMENT ON TABLE recognition_gift IS
    'Жест признания: кто, кому, за какую работу и сколько (BR-RECOG-3)';

-- Провенанс читается по получателю («за что мне начислили») и по дающему
-- («что я потратил»); оба разреза ведут от человека и времени.
CREATE INDEX idx_recognition_gift_to
    ON recognition_gift (to_member_id, created_at);

CREATE INDEX idx_recognition_gift_from
    ON recognition_gift (from_member_id, created_at);

-- Запас признания: остаток на момент последнего пополнения и сам момент.
-- Строки может не быть — тогда запас равен потолку: новый член и человек,
-- вернувшийся после долгого отсутствия, получают одинаковый максимум
-- (BR-RECOG-2).
CREATE TABLE recognition_account (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    member_id    uuid        NOT NULL,
    balance      bigint      NOT NULL,
    topped_up_at timestamptz NOT NULL,

    CONSTRAINT uk_recognition_account_member UNIQUE (member_id),
    CONSTRAINT fk_recognition_account_member
        FOREIGN KEY (member_id) REFERENCES app_user (id),

    CONSTRAINT ck_recognition_account_balance CHECK (balance >= 0)
);

COMMENT ON TABLE recognition_account IS
    'Запас признания: остаток на момент пополнения (BR-RECOG-2)';

------------------------------------------------------------------
-- Журнал репутации: новый источник и ссылка на жест
------------------------------------------------------------------

-- BR-REP-1: репутация появляется из признания, а не из остатка поддержки.
-- Старые строки TASK_CLOSED остаются как история: они честно описывают, что
-- в прежней модели считалось достижением, и переписывать прошлое нельзя.
ALTER TABLE reputation_ledger
    DROP CONSTRAINT ck_reputation_reason;

ALTER TABLE reputation_ledger
    ADD CONSTRAINT ck_reputation_reason
        CHECK (reason IN ('TASK_CLOSED', 'RECOGNITION'));

-- Ссылка на жест, которым начислена репутация. У строк TASK_CLOSED её нет.
ALTER TABLE reputation_ledger
    ADD COLUMN recognition_gift_id uuid;

-- Работа у записи признания берётся у жеста: она может быть подзадачей, и
-- task_id у такой строки пуст. Требование «у записи есть работа» остаётся, но
-- проверяется оно по одному из двух владельцев.
ALTER TABLE reputation_ledger
    ALTER COLUMN task_id DROP NOT NULL;

ALTER TABLE reputation_ledger
    ADD CONSTRAINT ck_reputation_work
        CHECK (task_id IS NOT NULL OR recognition_gift_id IS NOT NULL);

ALTER TABLE reputation_ledger
    ADD CONSTRAINT fk_reputation_recognition_gift
        FOREIGN KEY (recognition_gift_id)
        REFERENCES recognition_gift (id) ON DELETE CASCADE;

-- Один жест даёт ровно одну запись репутации (BR-REP-1).
CREATE UNIQUE INDEX uk_reputation_ledger_gift
    ON reputation_ledger (recognition_gift_id);

-- BR-REP-1: одна и та же работа приносит репутацию каждый раз, когда её
-- признают, поэтому «одна запись на задачу» больше не правило.
DROP INDEX uk_reputation_ledger_task;
