-- V25__proposal_format.sql
--
-- Оформление описания предложения: изображения и совещательные опросы
-- (BR-FORMAT-1, BR-FORMAT-3, BR-POLL-1, BR-POLL-2, BR-POLL-3).
--
-- Соглашения из V1__baseline.sql: PK = uuid DEFAULT gen_random_uuid(),
-- время = timestamptz в UTC, удаление — пометкой статуса, а не DELETE.
--
-- Почему опросы и картинки — отдельные таблицы, а не разметка внутри text:
-- описание остаётся текстом (BR-FORMAT-1), а якорь [[poll:...]] или
-- [[image:...]] ссылается на запись, которую сервер проверил. Если бы картинка
-- или опрос лежали только в тексте, их нельзя было бы ни посчитать, ни
-- ограничить по правам доступа.
--
-- Главное про шкалы: ни одна из этих таблиц не участвует в решении
-- «делаем / не делаем». Здесь нет ни срока, ни стадии, ни влияния на
-- предложение — только строки мнений и файлы (BR-POLL-1, BR-VOTE-6, BR-RANK-6).

-- Изображения описания. proposal_id пуст, пока файл загружен, но предложение
-- ещё не внесено: автор сначала загружает картинку, получает её id и вставляет
-- якорь в текст (design.md, решение 3). При внесении записи привязываются к
-- предложению, и с этого момента они живут и умирают вместе с ним.
CREATE TABLE proposal_image (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    proposal_id  uuid,
    uploaded_by  uuid         NOT NULL,
    path         varchar(255) NOT NULL,
    content_type varchar(128) NOT NULL,
    size_bytes   bigint       NOT NULL,
    created_at   timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_proposal_image_proposal
        FOREIGN KEY (proposal_id) REFERENCES proposal (id) ON DELETE CASCADE,
    CONSTRAINT fk_proposal_image_uploader
        FOREIGN KEY (uploaded_by) REFERENCES app_user (id),

    -- Файл не бывает нулевого размера: пустой запрос отсекается ещё в сервисе,
    -- но схема тоже не должна принимать «ничего».
    CONSTRAINT ck_proposal_image_size_positive CHECK (size_bytes > 0),
    CONSTRAINT ck_proposal_image_content_type_not_blank CHECK (btrim(content_type) <> '')
);

-- Все картинки предложения читаются одним запросом при показе карточки.
CREATE INDEX idx_proposal_image_proposal_id ON proposal_image (proposal_id);

COMMENT ON TABLE proposal_image IS
    'Изображение описания предложения (BR-FORMAT-3); proposal_id пуст до внесения предложения';

-- Опрос внутри описания (BR-POLL-2). poll_key — стабильный ключ из якоря
-- [[poll:<key>]], поэтому он уникален в пределах предложения: два разных
-- опроса с одним ключом сделали бы якорь неоднозначным.
CREATE TABLE proposal_poll (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    proposal_id uuid         NOT NULL,
    poll_key    varchar(64)  NOT NULL,
    question    varchar(300) NOT NULL,
    created_at  timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_proposal_poll_proposal
        FOREIGN KEY (proposal_id) REFERENCES proposal (id) ON DELETE CASCADE,

    CONSTRAINT uk_proposal_poll_key UNIQUE (proposal_id, poll_key),

    CONSTRAINT ck_proposal_poll_question_not_blank CHECK (btrim(question) <> '')
);

COMMENT ON TABLE proposal_poll IS
    'Совещательный опрос внутри описания: мнение, а не голос (BR-POLL-1)';

-- Варианты ответа. sort_order задаёт порядок показа и входит в ключ
-- уникальности: два варианта на одном месте сделали бы порядок неоднозначным.
-- Имя колонки не position: в PostgreSQL это служебное слово, и колонка без
-- кавычек не создалась бы.
CREATE TABLE proposal_poll_option (
    id         uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    poll_id    uuid        NOT NULL,
    label      varchar(200) NOT NULL,
    sort_order integer     NOT NULL,

    CONSTRAINT fk_poll_option_poll
        FOREIGN KEY (poll_id) REFERENCES proposal_poll (id) ON DELETE CASCADE,

    CONSTRAINT uk_poll_option_sort_order UNIQUE (poll_id, sort_order),
    CONSTRAINT ck_poll_option_sort_order_non_negative CHECK (sort_order >= 0),
    CONSTRAINT ck_poll_option_label_not_blank CHECK (btrim(label) <> ''),

    -- Составной ключ нужен ключу голоса ниже: он гарантирует, что выбранный
    -- вариант принадлежит тому же опросу, а не соседнему.
    CONSTRAINT uk_poll_option_id_poll UNIQUE (id, poll_id)
);

COMMENT ON TABLE proposal_poll_option IS
    'Вариант ответа в опросе предложения (BR-POLL-2)';

-- Ответ на опрос. Правило «один человек — один ответ» держит пара
-- UNIQUE (poll_id, member_id): смена выбора — UPDATE этой строки, а не вторая
-- строка (BR-POLL-3). Быстрые повторные нажатия на клиенте не создадут двух
-- ответов.
--
-- Почему суррогатный id, а не составной первичный ключ: у всех сущностей
-- проекта ключ — uuid (см. BaseEntity), и Hibernate отображает такую строку
-- без отдельного класса ключа. Правило от этого не меняется — его держит
-- UNIQUE, а не форма первичного ключа.
--
-- Составной внешний ключ (option_id, poll_id) — правило «вариант принадлежит
-- этому опросу» на уровне схемы. Ссылка только на option_id позволила бы
-- записать голос по опросу A за вариант опроса B.
CREATE TABLE proposal_poll_vote (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    poll_id    uuid        NOT NULL,
    member_id  uuid        NOT NULL,
    option_id  uuid        NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT uk_poll_vote_poll_member UNIQUE (poll_id, member_id),

    CONSTRAINT fk_poll_vote_poll
        FOREIGN KEY (poll_id) REFERENCES proposal_poll (id) ON DELETE CASCADE,
    CONSTRAINT fk_poll_vote_member
        FOREIGN KEY (member_id) REFERENCES app_user (id),
    CONSTRAINT fk_poll_vote_option
        FOREIGN KEY (option_id, poll_id)
        REFERENCES proposal_poll_option (id, poll_id) ON DELETE CASCADE
);

COMMENT ON TABLE proposal_poll_vote IS
    'Ответ члена на совещательный опрос: один выбор на человека (BR-POLL-3)';

-- Подсчёт итогов опроса при показе описания.
CREATE INDEX idx_proposal_poll_vote_option_id ON proposal_poll_vote (option_id);
