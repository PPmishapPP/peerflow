-- V23__optional_budget.sql
--
-- Бюджет становится необязательным, цена кандидата получает три состояния, а у
-- постоянной работы появляется денежный бюджет на месяц
-- (BR-BUDGET-2, BR-BUDGET-8, BR-BUDGET-11, BR-BUDGET-12, BR-BUDGET-13,
-- BR-BUDGET-14, BR-LIFE-1, BR-VOTE-7).
--
-- Почему «нет денег» — это NULL, а не ноль. До этой миграции ноль в
-- proposal.budget уже значил «потолка нет» у постоянной работы. Если бы тем же
-- нулём выразить «у разовой работы бюджета нет», два разных состояния
-- схлопнулись бы, и клиент снова показывал бы «0 ₽» там, где денег нет вовсе
-- (design.md, решение 1).
--
-- Почему ноль в цене кандидата теперь разрешён. Пустое значение занято смыслом
-- «согласен с утверждённым потолком», а ноль — осознанный отказ от денег
-- (BR-BUDGET-12). Пока схема запрещала ноль, эти два состояния нельзя было
-- выразить (design.md, решение 2).
--
-- Порядок шагов в файле обязателен: старые ограничения снимаются до перевода
-- budget = 0 в NULL, иначе UPDATE нарушил бы ck_proposal_work.

------------------------------------------------------------------
-- 1. Потолок бюджета становится необязательным
------------------------------------------------------------------

ALTER TABLE proposal
    DROP CONSTRAINT ck_proposal_work;

ALTER TABLE proposal
    DROP CONSTRAINT ck_proposal_budget_positive;

ALTER TABLE proposal
ALTER COLUMN budget DROP NOT NULL;

-- Старое «ноль = потолка нет у постоянной работы» переводится в общее
-- «NULL = денег нет». Разовая работа с нулём в базе существовать не могла
-- (ck_proposal_budget_positive требовал budget > 0 до V22), поэтому UPDATE
-- затрагивает только постоянные работы.
UPDATE proposal
SET budget = NULL
WHERE budget = 0;

ALTER TABLE proposal
    ADD CONSTRAINT ck_proposal_budget_positive
        CHECK (budget IS NULL OR budget > 0);

COMMENT ON COLUMN proposal.budget IS
    'Потолок бюджета разовой работы; NULL — работы без денег (BR-BUDGET-2, BR-BUDGET-11)';

-- Месячный денежный бюджет постоянной работы (BR-BUDGET-13). Отдельная
-- колонка, а не переиспользование budget: у разовой работы это потолок на всю
-- задачу, у постоянной — сумма на каждый календарный месяц. Одно поле на два
-- смысла заставило бы читателя угадывать, что именно он видит.
ALTER TABLE proposal
    ADD COLUMN monthly_budget bigint;

ALTER TABLE proposal
    ADD CONSTRAINT ck_proposal_monthly_budget_positive
        CHECK (monthly_budget IS NULL OR monthly_budget > 0);

COMMENT ON COLUMN proposal.monthly_budget IS
    'Денежный бюджет постоянной работы на календарный месяц; NULL — денег нет (BR-BUDGET-13, BR-BUDGET-14)';

-- Согласованность вида работы и стоимости. Одно правило на все поля:
--   * разовая — потолок может быть, месячного бюджета, ставки, обязанностей и
--     срока нет;
--   * постоянная — ставка и обязанности обязательны, потолка нет, месячный
--     бюджет может быть.
-- Иначе в базе появилось бы состояние «постоянная работа с потолком» или
-- «постоянная работа без ставки, но с деньгами», которое не умеет показать ни
-- один экран (BR-WORK-1, BR-BUDGET-11).
ALTER TABLE proposal
    ADD CONSTRAINT ck_proposal_work
        CHECK ((kind = 'ONE_OFF'
                AND monthly_budget IS NULL
                AND rate IS NULL
                AND duties IS NULL
                AND term_end IS NULL)
            OR (kind = 'STANDING'
                AND budget IS NULL
                AND rate IS NOT NULL
                AND rate > 0
                AND duties IS NOT NULL
                AND length(btrim(duties)) > 0
                AND (monthly_budget IS NULL OR monthly_budget > 0)));

------------------------------------------------------------------
-- 2. Цена кандидата: пусто, ноль или своя цена
------------------------------------------------------------------

-- Разрешаем ноль, но по-прежнему запрещаем отрицательную цену: «бесплатно» —
-- это 0, а не долг сообществу. Верхнюю границу схема не знает: потолок живёт
-- у предложения, и сравнивает с ним домен (BR-BUDGET-8, BR-BUDGET-12).
ALTER TABLE candidate
    DROP CONSTRAINT ck_candidate_price;

ALTER TABLE candidate
    ADD CONSTRAINT ck_candidate_price CHECK (price IS NULL OR price >= 0);

COMMENT ON COLUMN candidate.price IS
    'Цена кандидата: NULL — согласен с потолком, 0 — бесплатно, > 0 — своя цена (BR-BUDGET-8, BR-BUDGET-12)';

ALTER TABLE candidacy
    DROP CONSTRAINT ck_candidacy_price;

ALTER TABLE candidacy
    ADD CONSTRAINT ck_candidacy_price CHECK (price IS NULL OR price >= 0);

COMMENT ON COLUMN candidacy.price IS
    'Цена кандидата: NULL — согласен с потолком, 0 — бесплатно, > 0 — своя цена (BR-BUDGET-8, BR-BUDGET-12)';
