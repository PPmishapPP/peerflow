package ru.peerflow.discussion.web.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import ru.peerflow.relevance.domain.RelevanceMark;

/**
 * Сообщение дискуссии в том виде, в каком его видит клиент
 * ({@code BR-DISC-1}–{@code BR-DISC-3}, {@code BR-REL-2}).
 *
 * <p>Почему ответы вложены, а не приходят плоским списком с {@code parentId}:
 * порядок и вложенность внутри ветки — правило сообщества
 * ({@code BR-DISC-6}), и клиент не должен восстанавливать дерево сам. Иначе
 * правило ранжирования пришлось бы повторять на каждой платформе.
 *
 * <p>Счётчики меток и значимость считает сервер: «вверх поднимает, вниз
 * опускает» — одна формула на всех ({@code BR-REL-2}).
 *
 * @param id              идентификатор сообщения
 * @param authorId        автор
 * @param authorName      имя автора
 * @param authorHasAvatar есть ли у автора фото ({@code BR-WEB-12})
 * @param body            текст аргумента
 * @param createdAt       когда написано
 * @param up              сколько меток «вверх»
 * @param down            сколько меток «вниз»
 * @param relevance       значимость: «вверх» минус «вниз» ({@code BR-REL-2})
 * @param waitingForReview ждёт ли оценки: меток нет и окно не истекло
 *                        ({@code BR-REL-3}); клиент рисует по нему заголовок
 *                        блока, порядок уже задан сервером
 * @param myMark          метка текущего пользователя; {@code null} — не оценивал
 * @param canMark         может ли текущий пользователь поставить метку: своё
 *                        сообщение оценивать нельзя ({@code BR-REL-1})
 * @param depth           уровень в ветке: 1 — комментарий, 2 — ответ, 3 — ответ
 *                        на ответ ({@code BR-DISC-9})
 * @param canReply        может ли текущий пользователь ответить по
 *                        {@code BR-DISC-9}: третий уровень пишет только автор
 *                        корня
 * @param replies         ответы в ветке, в порядке, заданном сервером
 */
public record MessageResponse(
        UUID id,
        UUID authorId,
        String authorName,
        boolean authorHasAvatar,
        String body,
        Instant createdAt,
        long up,
        long down,
        long relevance,
        boolean waitingForReview,
        RelevanceMark myMark,
        boolean canMark,
        int depth,
        boolean canReply,
        List<MessageResponse> replies
) {
}
