-- V14__relevance_marks.sql
--
-- Метка «по делу» для сообщений и предложений (BR-REL-1, BR-REL-2).
--
-- Что меняется. Раньше у реакции на сообщение было три вида: PLUS
-- («согласен и по делу»), MINUS («по делу, но не согласен») и SPAM («не по
-- делу»). Согласие с аргументом смешивалось с оценкой его полезности, и
-- человек, не согласный с доводом, топил полезный аргумент.
--
-- Теперь шкала одна и она про пользу: UP — «стоит прочитать первым»,
-- DOWN — «не по делу». Согласие или несогласие выражается ответом, а не
-- меткой. Скрытие метками отменено: DOWN опускает, но не прячет.
--
-- Почему метки сообщений удаляются, а не переносятся. MINUS означал «по делу,
-- но не согласен», а DOWN — «не по делу». Прямое отображение MINUS в DOWN
-- перевернуло бы смысл: спорный, но полезный аргумент стал бы мусором.
-- Обратное отображение MINUS в UP тоже было бы догадкой. Пользователей у
-- системы нет, поэтому честнее начать шкалу заново, чем записать в данные
-- утверждение, которого никто не делал.

DELETE FROM message_reaction;

ALTER TABLE message_reaction
    DROP CONSTRAINT ck_message_reaction_kind;

ALTER TABLE message_reaction
    ADD CONSTRAINT ck_message_reaction_kind
        CHECK (kind IN ('UP', 'DOWN'));

COMMENT ON TABLE message_reaction IS
    'Метка «по делу» на сообщении: UP — стоит прочитать первым, DOWN — не по делу (BR-REL-1)';

-- Метки предложений (BR-REL-1, BR-RANK-6).
--
-- Отдельная таблица, а не полиморфная reaction(target_type, target_id):
-- внешний ключ на два разных агрегата невозможен, и целостность держалась бы
-- только в коде. Здесь оба ключа настоящие — на proposal и на app_user.
--
-- Уникальность «предложение + человек» держит правило «одна метка на
-- человека» на уровне БД, а не только в домене: быстрые повторные нажатия
-- на клиенте не создадут дублей и не раздуют значимость.
CREATE TABLE proposal_reaction (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    proposal_id uuid        NOT NULL,
    member_id   uuid        NOT NULL,
    kind        varchar(8)  NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_proposal_reaction_proposal
        FOREIGN KEY (proposal_id) REFERENCES proposal (id) ON DELETE CASCADE,
    CONSTRAINT fk_proposal_reaction_member
        FOREIGN KEY (member_id) REFERENCES app_user (id),

    CONSTRAINT uk_proposal_reaction_proposal_member
        UNIQUE (proposal_id, member_id),

    CONSTRAINT ck_proposal_reaction_kind
        CHECK (kind IN ('UP', 'DOWN'))
);

COMMENT ON TABLE proposal_reaction IS
    'Метка «по делу» на предложении: одна на человека (BR-REL-1)';

-- Подсчёт меток по предложению при сборке списка и карточки (BR-REL-2).
CREATE INDEX idx_proposal_reaction_proposal_id
    ON proposal_reaction (proposal_id);
