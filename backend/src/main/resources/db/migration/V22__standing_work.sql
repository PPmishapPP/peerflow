-- V22__standing_work.sql
--
-- Постоянная работа: тип задачи, ставка, подписка, период и претензия
-- (BR-WORK-1 – BR-WORK-8, BR-TASK-6, BR-TASK-7, BR-BUDGET-11,
-- BR-VOTE-17, BR-RECOG-2).
--
-- Почему тип, а не отдельная сущность. Всё, что нужно постоянной работе, уже
-- есть у задачи: кандидаты, доверие, мандат, отчёты, подзадачи, обсуждение.
-- Отдельная таблица продублировала бы каждое из этих правил и потребовала бы
-- решать, какое из двух применяется. Кроме того, сущность с бессрочным сроком
-- противоречила бы BR-OVER-5: «постоянная должность» появилась бы под другим
-- именем.
--
-- Почему ставка и срок живут у предложения, а не у задачи. Тип и стоимость
-- утверждает то же голосование «делаем» (BR-WORK-2, BR-LIFE-4), а после
-- решения они не меняются. Копия в задаче стала бы вторым источником правды
-- ровно там, где меняться уже нельзя: задача читает их через предложение так
-- же, как потолок бюджета (BR-TASK-6).

------------------------------------------------------------------
-- 1. Вид работы у предложения: разовая или постоянная
------------------------------------------------------------------

ALTER TABLE proposal
    ADD COLUMN kind varchar(16) NOT NULL DEFAULT 'ONE_OFF';

ALTER TABLE proposal
    ADD CONSTRAINT ck_proposal_kind
        CHECK (kind IN ('ONE_OFF', 'STANDING'));

COMMENT ON COLUMN proposal.kind IS
    'Вид работы: разовая или постоянная (BR-WORK-1, BR-TASK-6)';

-- Обязанности и срок. У разовой работы их нет: описание уже отвечает «что
-- делаем», а конца у работы не бывает до решения сообщества (BR-WORK-7).
ALTER TABLE proposal
    ADD COLUMN duties text;

ALTER TABLE proposal
    ADD COLUMN term_end timestamptz;

COMMENT ON COLUMN proposal.duties IS
    'Обязанности постоянной работы; у разовой пусто (BR-WORK-1)';
COMMENT ON COLUMN proposal.term_end IS
    'Срок постоянной работы; пусто — бессрочная (BR-WORK-1, BR-WORK-7)';

-- Ставка признания в сутки вместо потолка бюджета (BR-WORK-2).
--
-- Nullable, а не «ноль по умолчанию»: отсутствие ставки — состояние разовой
-- работы, и нулевая ставка не должна выглядеть как «работа ничего не стоит».
ALTER TABLE proposal
    ADD COLUMN rate bigint;

ALTER TABLE proposal
    ADD CONSTRAINT ck_proposal_rate CHECK (rate IS NULL OR rate > 0);

COMMENT ON COLUMN proposal.rate IS
    'Ставка признания в сутки у постоянной работы (BR-WORK-2)';

-- Потолок у постоянной работы отсутствует (BR-BUDGET-11). Колонка остаётся
-- обязательной: у разовой работы её значение — само правило BR-BUDGET-2, а
-- ноль — явный признак «потолка нет», который проверяется одной связкой ниже.
-- Ноль вместо nullable выбран осознанно: бюджет читают сортировка, отчёты и
-- ответ клиента, и nullable-значение разошлось бы по десятку мест, где ноль
-- уже означает «лидера нет» (task_budget).
ALTER TABLE proposal
    DROP CONSTRAINT ck_proposal_budget_positive;

ALTER TABLE proposal
    ADD CONSTRAINT ck_proposal_budget_positive CHECK (budget >= 0);

-- Согласованность вида работы и стоимости. Одно правило на два поля: либо
-- потолок и ни ставки, ни обязанностей, либо ставка, обязанности и никакого
-- потолка. Иначе в базе появилось бы состояние «постоянная работа с потолком»,
-- которое ни один экран не умеет показать.
ALTER TABLE proposal
    ADD CONSTRAINT ck_proposal_work
        CHECK ((kind = 'ONE_OFF'
                AND budget > 0
                AND rate IS NULL
                AND duties IS NULL
                AND term_end IS NULL)
            OR (kind = 'STANDING'
                AND budget = 0
                AND rate IS NOT NULL
                AND rate > 0
                AND duties IS NOT NULL
                AND length(btrim(duties)) > 0));

------------------------------------------------------------------
-- 2. Причина окончания задачи
------------------------------------------------------------------

-- Задача помнит, почему закончилась (BR-TASK-7). Причина не выводится из
-- стадии: «выполнена», «прекращена сообществом» и «срок истёк» — разные
-- события, и человеку важно, что именно произошло.
ALTER TABLE task
    ADD COLUMN end_reason varchar(16);

-- Закрытые до миграции задачи закрывались только решением сообщества о
-- выполнении, поэтому «выполнена» — честная причина для них.
UPDATE task SET end_reason = 'COMPLETED' WHERE stage = 'CLOSED';

ALTER TABLE task
    ADD CONSTRAINT ck_task_end_reason
        CHECK (end_reason IS NULL
            OR end_reason IN ('COMPLETED', 'TERMINATED', 'TERM_EXPIRED'));

-- Причина есть ровно у законченной задачи: незакрытая задача не может
-- «помнить», почему закончилась, а закрытая без причины не отвечает на вопрос
-- «почему».
ALTER TABLE task
    ADD CONSTRAINT ck_task_end_reason_closed
        CHECK ((stage = 'CLOSED') = (end_reason IS NOT NULL));

COMMENT ON COLUMN task.end_reason IS
    'Почему задача закончилась (BR-TASK-7); заполняется один раз';

------------------------------------------------------------------
-- 3. Подписка и подтверждение периода
------------------------------------------------------------------

-- Подписка на постоянную работу (BR-WORK-3). Одна на человека по работе:
-- повторное нажатие — тот же факт, а не второй платёж.
CREATE TABLE standing_subscription (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id    uuid        NOT NULL,
    member_id  uuid        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_standing_subscription_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE,
    CONSTRAINT fk_standing_subscription_member
        FOREIGN KEY (member_id) REFERENCES app_user (id),

    CONSTRAINT uk_standing_subscription_task_member UNIQUE (task_id, member_id)
);

COMMENT ON TABLE standing_subscription IS
    'Подписка члена на постоянную работу (BR-WORK-3)';

-- Доля считается по числу подписчиков — индекс ведёт от задачи.
CREATE INDEX idx_standing_subscription_task
    ON standing_subscription (task_id, created_at, id);

-- Подписки члена по всем работам: сумма долей ограничена нормой признания
-- (BR-WORK-3), и проверка идёт одним запросом на человека.
CREATE INDEX idx_standing_subscription_member
    ON standing_subscription (member_id);

-- Период работы: сутки UTC, которые держатель подтвердил.
--
-- Почему отдельная строка, а не поле в задаче. Периодов много, и каждый
-- подтверждается отдельно (BR-WORK-5); история подтверждений — это и есть
-- ответ «за что начислено за прошедшие сутки» (BR-WORK-4).
CREATE TABLE standing_period (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id      uuid        NOT NULL,
    period_start timestamptz NOT NULL,
    period_end   timestamptz NOT NULL,
    holder_id    uuid        NOT NULL,
    confirmed_at timestamptz NOT NULL,

    CONSTRAINT fk_standing_period_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE,
    CONSTRAINT fk_standing_period_holder
        FOREIGN KEY (holder_id) REFERENCES app_user (id),

    -- Один период — одна отметка: два одновременных подтверждения не создают
    -- двух периодов и не оплачивают сутки дважды (design.md, решение 5).
    CONSTRAINT uk_standing_period_task_start UNIQUE (task_id, period_start),

    CONSTRAINT ck_standing_period_order CHECK (period_start < period_end),

    -- Период — календарные сутки по UTC, а не 24 часа от подтверждения:
    -- иначе оплата уезжала бы за моментом нажатия (BR-RECOG-2).
    CONSTRAINT ck_standing_period_day
        CHECK (period_start =
               date_trunc('day', period_start AT TIME ZONE 'UTC') AT TIME ZONE 'UTC')
);

COMMENT ON TABLE standing_period IS
    'Подтверждённые держателем сутки постоянной работы (BR-WORK-4, BR-WORK-5)';

CREATE INDEX idx_standing_period_task
    ON standing_period (task_id, period_start);

------------------------------------------------------------------
-- 4. Претензия: остановка оплаты и голосование «продолжать / прекратить»
------------------------------------------------------------------

-- Претензия по постоянной работе (BR-WORK-6). Открыта одна на работу: второй
-- жалующийся присоединяется к тому же голосованию, а не открывает второе
-- (design.md, решение 4) — частичный уникальный индекс и есть это правило.
CREATE TABLE standing_complaint (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id     uuid        NOT NULL,
    member_id   uuid        NOT NULL,
    opened_at   timestamptz NOT NULL DEFAULT now(),
    resolved_at timestamptz,
    -- Чем кончился разбор: претензия доказана (работа прекращена) или нет.
    -- Отдельная колонка, а не вывод из стадии задачи: «прекращена» — это
    -- следствие решения, и по ней же видно, за какие периоды оплату не
    -- начислять (BR-VOTE-17, BR-WORK-6).
    terminated  boolean     NOT NULL DEFAULT false,

    CONSTRAINT fk_standing_complaint_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE,
    CONSTRAINT fk_standing_complaint_member
        FOREIGN KEY (member_id) REFERENCES app_user (id)
);

COMMENT ON TABLE standing_complaint IS
    'Претензия к постоянной работе: останавливает оплату и открывает голосование (BR-WORK-6)';

CREATE UNIQUE INDEX uk_standing_complaint_open
    ON standing_complaint (task_id)
    WHERE resolved_at IS NULL;

CREATE INDEX idx_standing_complaint_task
    ON standing_complaint (task_id, opened_at);

-- Голос «прекратить / продолжать» по претензии (BR-VOTE-17). Отдельная
-- таблица, а не переиспользование голосов «делаем / не делаем»: это другой
-- вопрос, и голоса по нему не переносятся (BR-VOTE-5).
CREATE TABLE standing_complaint_vote (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    complaint_id uuid        NOT NULL,
    member_id    uuid        NOT NULL,
    terminate    boolean     NOT NULL,
    updated_at   timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_standing_complaint_vote_complaint
        FOREIGN KEY (complaint_id) REFERENCES standing_complaint (id) ON DELETE CASCADE,
    CONSTRAINT fk_standing_complaint_vote_member
        FOREIGN KEY (member_id) REFERENCES app_user (id),

    CONSTRAINT uk_standing_complaint_vote_member UNIQUE (complaint_id, member_id)
);

COMMENT ON TABLE standing_complaint_vote IS
    'Голос по претензии: прекратить работу или продолжать (BR-VOTE-17)';

------------------------------------------------------------------
-- 5. Период в журнале признания
------------------------------------------------------------------

-- Перевод по подписке — тот же жест признания, но с указанием периода
-- (BR-WORK-4). Новая причина репутации не нужна: растёт она из признания по
-- BR-REP-1, а вид оплаты виден по провенансу записи (design.md, решение 5).
ALTER TABLE recognition_gift
    ADD COLUMN period_start timestamptz;

COMMENT ON COLUMN recognition_gift.period_start IS
    'Сутки, за которые переведена доля подписки (BR-WORK-4); у разового жеста пусто';

-- Идемпотентность оплаты: один подписчик оплачивает один период ровно один
-- раз (BR-WORK-4). Частичный индекс нужен, потому что у разовых жестов
-- периода нет, и они не должны сталкиваться друг с другом.
CREATE UNIQUE INDEX uk_recognition_gift_period
    ON recognition_gift (subject_id, period_start, from_member_id)
    WHERE period_start IS NOT NULL;

-- Цена кандидата у постоянной работы отсутствует (BR-BUDGET-11), поэтому
-- колонка перестаёт быть обязательной. Проверка «больше нуля» остаётся для
-- разовой работы: пусто и ноль — разные вещи, и ноль не должен выглядеть как
-- названная цена.
ALTER TABLE candidate
    DROP CONSTRAINT ck_candidate_price;

ALTER TABLE candidate
    ALTER COLUMN price DROP NOT NULL;

ALTER TABLE candidate
    ADD CONSTRAINT ck_candidate_price CHECK (price IS NULL OR price > 0);

COMMENT ON COLUMN candidate.price IS
    'Цена, за которую кандидат выполнит задачу (BR-BUDGET-8); у постоянной работы пусто (BR-BUDGET-11)';

ALTER TABLE candidacy
    DROP CONSTRAINT ck_candidacy_price;

ALTER TABLE candidacy
    ALTER COLUMN price DROP NOT NULL;

ALTER TABLE candidacy
    ADD CONSTRAINT ck_candidacy_price CHECK (price IS NULL OR price > 0);

COMMENT ON COLUMN candidacy.price IS
    'Цена кандидата по предложению (BR-BUDGET-8); у постоянной работы пусто (BR-BUDGET-11)';

------------------------------------------------------------------
-- 6. Причина завершения мандата: держатель не подтвердил продолжение
------------------------------------------------------------------

-- Уход держателя — не «поддержка кончилась» и не «задачу закрыли»
-- (BR-WORK-5). Причина хранится, чтобы человек видел, почему у работы нет
-- держателя: он перестал подтверждать, а не потерял доверие сообщества.
ALTER TABLE leader_mandate
    DROP CONSTRAINT ck_leader_mandate_reason;

ALTER TABLE leader_mandate
    ADD CONSTRAINT ck_leader_mandate_reason
        CHECK (end_reason IS NULL
            OR end_reason IN ('OVERTAKEN', 'UNSUPPORTED', 'TASK_CLOSED',
                              'CONFIRMATION_MISSED'));

COMMENT ON COLUMN leader_mandate.end_reason IS
    'Почему мандат закончился (BR-LEADER-9, BR-LEADER-10, BR-LIFE-9, BR-WORK-5)';
