-- V20__report_owner.sql
--
-- Отчёт получает второго владельца: задачу или подзадачу (BR-SUB-4).
--
-- Почему не отдельная таблица subtask_report: пришлось бы дублировать
-- report_comment, report_reaction, report_comment_reaction, attachment и весь
-- ReportService — пять таблиц и сервис ради одной ссылки. Правила отчёта
-- (текст или файл, порядок по created_at, метки как счётчик) идентичны,
-- различается только владелец.
--
-- CHECK «ровно один владелец» не даёт завести отчёт без владельца и отчёт с
-- двумя владельцами сразу. Старые отчёты остаются валидными: у них task_id уже
-- заполнен, subtask_id пуст.
ALTER TABLE report
    ALTER COLUMN task_id DROP NOT NULL;

ALTER TABLE report
    ADD COLUMN subtask_id uuid;

ALTER TABLE report
    ADD CONSTRAINT fk_report_subtask
        FOREIGN KEY (subtask_id) REFERENCES subtask (id) ON DELETE CASCADE;

ALTER TABLE report
    ADD CONSTRAINT ck_report_owner
        CHECK ((task_id IS NULL) <> (subtask_id IS NULL));

COMMENT ON COLUMN report.subtask_id IS
    'Владелец отчёта, если это подзадача; ровно один из task_id/subtask_id (BR-SUB-4)';

-- BR-SUB-4: роль автора фиксируется в момент публикации. Иначе после смены
-- лидера старый отчёт лидера показывался бы отчётом исполнителя, хотя его так
-- никто не писал. У отчётов под задачей роль всегда LEADER.
ALTER TABLE report
    ADD COLUMN author_role varchar(16) NOT NULL DEFAULT 'LEADER';

ALTER TABLE report
    ADD CONSTRAINT ck_report_author_role
        CHECK (author_role IN ('LEADER', 'EXECUTOR'));

COMMENT ON COLUMN report.author_role IS
    'Кем был автор отчёта в момент публикации: лидером задачи или исполнителем подзадачи (BR-SUB-4)';

-- BR-REPORT-1: порядок отчётов подзадачи тот же — по дате создания.
CREATE INDEX idx_report_subtask_created_at
    ON report (subtask_id, created_at ASC, id ASC);
