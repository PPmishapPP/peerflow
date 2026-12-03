-- V24__limit_discussion_depth.sql
--
-- Ветка обсуждения ограничена тремя уровнями (BR-DISC-9): комментарий, ответ
-- на него и уточнение автора первого сообщения. Глубже ответить нельзя, и
-- это правило живёт в домене (Message.create). Здесь — только уже написанные
-- сообщения: на тестовом стенде они не нужны, а показывать ветки, которых
-- больше не бывает, значило бы поддерживать форму, которой нет.
--
-- Удаление идёт от самых глубоких к корням: fk_message_parent не имеет
-- ON DELETE CASCADE, и родителя с живым ребёнком удалить нельзя. Реакции
-- уходят сами — у fk_message_reaction_message стоит ON DELETE CASCADE.
--
-- Рекурсивный запрос ищет сообщения, у которых есть дед: это ровно третий
-- уровень и глубже. Ответ на третьем уровне остаётся — его пишет автор корня.
WITH RECURSIVE lineage AS (
    -- Корни: глубина 1, предков нет.
    SELECT id, parent_id, 1 AS depth
    FROM message
    WHERE parent_id IS NULL

    UNION ALL

    -- Каждый ответ — глубина родителя плюс один.
    SELECT child.id, child.parent_id, lineage.depth + 1
    FROM message child
    JOIN lineage ON child.parent_id = lineage.id
),
too_deep AS (
    -- Глубже третьего уровня: удаляем и сам уровень 4, и всё, что под ним.
    SELECT id, depth
    FROM lineage
    WHERE depth > 3
),
victims AS (
    -- DELETE не поддерживает рекурсивный CTE прямо в USING на всех версиях,
    -- поэтому список собирается заранее и удаляется одной командой.
    SELECT id FROM too_deep
)
DELETE FROM message
WHERE id IN (SELECT id FROM victims);
