package ru.peerflow.discussion.web.dto;

import java.util.List;

/**
 * Ветка обсуждения целиком ({@code BR-DISC-1}–{@code BR-DISC-7}).
 *
 * <p>Скрытых сообщений в ветке не бывает: метка «вниз» опускает аргумент в
 * порядке, но никогда не прячет его ({@code BR-REL-1}). Поэтому ответ — просто
 * упорядоченное дерево без счётчика «сколько скрыто», который был нужен, пока
 * существовало скрытие.
 *
 * @param messages корневые сообщения с ответами, в порядке, заданном сервером
 */
public record ThreadResponse(
        List<MessageResponse> messages
) {
}
