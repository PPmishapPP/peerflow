package ru.peerflow.standing.web.dto;

/**
 * Голос по претензии к постоянной работе ({@code BR-VOTE-17}).
 *
 * <p>Вопрос один и бинарный: прекратить работу или продолжать её. Отдельного
 * варианта «воздержаться» нет — не голосовать и есть воздержание, и при
 * равенстве голосов претензия считается недоказанной.
 *
 * @param terminate {@code true} — «прекратить», {@code false} — «продолжать»
 */
public record ComplaintVoteRequest(boolean terminate) {
}
