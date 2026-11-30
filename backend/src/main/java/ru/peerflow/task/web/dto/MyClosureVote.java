package ru.peerflow.task.web.dto;

import java.time.Instant;

/**
 * Голос текущего пользователя «выполнено / не выполнено» — чтобы экран показал,
 * что он уже выбрал ({@code BR-VOTE-13}).
 *
 * @param completed {@code true} — «выполнено»
 * @param changedAt когда голос подан или последний раз изменён
 */
public record MyClosureVote(boolean completed, Instant changedAt) {
}
