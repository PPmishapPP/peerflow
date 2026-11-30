-- V16__reports.sql
--
-- Отчёт — отдельная запись лидера, комментарии к нему и метки
-- (BR-LIFE-7, BR-REPORT-1, BR-REPORT-2, BR-DISC-8, BR-REL-1, BR-REL-4).
--
-- Что меняется. Раньше отчётом считалось «что угодно под задачей»: текст был
-- обычным сообщением дискуссии, а файл — строкой attachment. Текст отчёта
-- смешивался с обсуждением предложения, и сообщество не могло отличить
-- исполнителя от комментатора (BR-LIFE-7). Теперь отчёт — самостоятельная
-- сущность под задачей: у него свой автор, своё время и свои комментарии.
--
-- Почему комментарии не переиспользуют message. Message значит «аргумент в
-- обсуждении предложения»: под ним работают метки значимости, ответы любой
-- глубины и живая лента. У комментария к отчёту другие правила — ответ даёт
-- только лидер и ровно одним уровнем (BR-DISC-8), порядок задаётся метками, а
-- не общей шкалой. Общая таблица потребовала бы ветки «если это отчёт» внутри
-- правил дискуссии.
--
-- Почему метки отчёта — отдельные таблицы. BR-REL-1 разрешает метку отчёту,
-- но BR-REL-4 запрещает ей влиять на порядок. Общая таблица с метками
-- потребовала бы исключения внутри правила значимости: «этот вид не
-- сортировать». Отдельная таблица делает исключение ненужным.
CREATE TABLE report (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id    uuid        NOT NULL,
    author_id  uuid        NOT NULL,
    body       text        NOT NULL DEFAULT '',
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_report_task
        FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE,
    CONSTRAINT fk_report_author
        FOREIGN KEY (author_id) REFERENCES app_user (id)
);

COMMENT ON TABLE report IS
    'Отчёт лидера под задачей: текст, файлы или и то и другое (BR-LIFE-7)';

-- BR-REPORT-1: порядок отчётов фиксирован — по дате создания, и метки его не
-- меняют. Индекс ведёт именно от этого порядка, чтобы правило не зависело от
-- того, что вернёт планировщик.
CREATE INDEX idx_report_task_created_at
    ON report (task_id, created_at ASC, id ASC);

CREATE TABLE report_comment (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    report_id  uuid        NOT NULL,
    author_id  uuid        NOT NULL,
    parent_id  uuid,
    body       text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_report_comment_report
        FOREIGN KEY (report_id) REFERENCES report (id) ON DELETE CASCADE,
    CONSTRAINT fk_report_comment_author
        FOREIGN KEY (author_id) REFERENCES app_user (id),
    CONSTRAINT fk_report_comment_parent
        FOREIGN KEY (parent_id) REFERENCES report_comment (id) ON DELETE CASCADE,

    -- BR-REPORT-2: комментарий — непустой текст.
    CONSTRAINT ck_report_comment_body_not_blank CHECK (btrim(body) <> '')
);

COMMENT ON TABLE report_comment IS
    'Комментарий под отчётом; parent_id — ответ лидера, ровно один уровень (BR-DISC-8)';

CREATE INDEX idx_report_comment_report_created_at
    ON report_comment (report_id, created_at ASC, id ASC);
CREATE INDEX idx_report_comment_parent_id
    ON report_comment (parent_id);

CREATE TABLE report_reaction (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    report_id  uuid        NOT NULL,
    member_id  uuid        NOT NULL,
    kind       varchar(8)  NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_report_reaction_report
        FOREIGN KEY (report_id) REFERENCES report (id) ON DELETE CASCADE,
    CONSTRAINT fk_report_reaction_member
        FOREIGN KEY (member_id) REFERENCES app_user (id),

    -- BR-REL-1: одна метка на человека; повторная меняет вид, а не добавляет
    -- вторую строку.
    CONSTRAINT uk_report_reaction_report_member UNIQUE (report_id, member_id),
    CONSTRAINT ck_report_reaction_kind CHECK (kind IN ('UP', 'DOWN'))
);

COMMENT ON TABLE report_reaction IS
    'Метка «по делу» на отчёте: счётчик мнений, порядок не меняет (BR-REL-4)';

CREATE INDEX idx_report_reaction_report_id ON report_reaction (report_id);

CREATE TABLE report_comment_reaction (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    comment_id uuid        NOT NULL,
    member_id  uuid        NOT NULL,
    kind       varchar(8)  NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_report_comment_reaction_comment
        FOREIGN KEY (comment_id) REFERENCES report_comment (id) ON DELETE CASCADE,
    CONSTRAINT fk_report_comment_reaction_member
        FOREIGN KEY (member_id) REFERENCES app_user (id),

    CONSTRAINT uk_report_comment_reaction_comment_member
        UNIQUE (comment_id, member_id),
    CONSTRAINT ck_report_comment_reaction_kind CHECK (kind IN ('UP', 'DOWN'))
);

COMMENT ON TABLE report_comment_reaction IS
    'Метка «по делу» на комментарии к отчёту (BR-REL-1, BR-REL-3)';

CREATE INDEX idx_report_comment_reaction_comment_id
    ON report_comment_reaction (comment_id);

-- Файл теперь принадлежит отчёту, а не задаче (BR-LIFE-7): файл без отчёта —
-- это файл «непонятно к чему», и текст отчёта не мог бы его описать.
ALTER TABLE attachment
    ADD COLUMN report_id uuid;

-- Перенос данных: на каждый существующий файл создаём отчёт, автором которого
-- становится тот, кто файл приложил.
--
-- Текст отчёта не восстанавливается осознанно: сейчас он лежит в message и
-- остаётся там как сообщение обсуждения предложения. Вывести отчёт из
-- сообщения значило бы приписать лидеру слова, которых он в отчёте не писал.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM attachment
        LEFT JOIN task ON task.proposal_id = attachment.proposal_id
        WHERE task.id IS NULL
    ) THEN
        -- Отчёт без задачи невозможен (BR-TASK-1, BR-LIFE-7). Если такие
        -- строки найдутся, переносить их некуда: лучше остановиться и
        -- разобраться, чем молча потерять файл.
        RAISE EXCEPTION
            'вложение без задачи: сначала должен быть перенос proposal → task';
    END IF;
END $$;

-- Служебная колонка нужна только на время переноса: пара «файл → отчёт»
-- должна быть однозначной, а совпадение автора и времени у двух файлов в
-- одну секунду — вполне возможная ситуация. После переноса колонка удаляется.
ALTER TABLE report
    ADD COLUMN legacy_attachment_id uuid;

INSERT INTO report (task_id, author_id, body, created_at, legacy_attachment_id)
SELECT task.id, attachment.author_id, '', attachment.created_at, attachment.id
FROM attachment
JOIN task ON task.proposal_id = attachment.proposal_id;

UPDATE attachment
SET report_id = report.id
FROM report
WHERE report.legacy_attachment_id = attachment.id;

ALTER TABLE report
    DROP COLUMN legacy_attachment_id;

ALTER TABLE attachment
    ALTER COLUMN report_id SET NOT NULL,
    ADD CONSTRAINT fk_attachment_report
        FOREIGN KEY (report_id) REFERENCES report (id) ON DELETE CASCADE;

ALTER TABLE attachment
    DROP CONSTRAINT fk_attachment_proposal,
    DROP COLUMN proposal_id;

DROP INDEX IF EXISTS idx_attachment_proposal_created_at;

-- Файлы отчёта читаются вместе с отчётом и упорядочены по дате.
CREATE INDEX idx_attachment_report_created_at
    ON attachment (report_id, created_at);
