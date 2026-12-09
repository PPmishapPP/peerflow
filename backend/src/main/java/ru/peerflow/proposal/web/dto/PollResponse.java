package ru.peerflow.proposal.web.dto;

import java.util.List;
import java.util.UUID;

/**
 * Опрос в описании глазами читателя ({@code BR-POLL-4}, {@code BR-POLL-5}).
 *
 * <p>Считает сервер: число ответов по вариантам и свой выбор. Клиент не выводит
 * их из общего числа — правило «сколько человек выбрали» живёт в домене
 * ({@code BR-WEB-5}).
 *
 * <p>Здесь нет ни сроков, ни признака «победил»: опрос — мнение, и слова
 * «выиграл» в ответе нет ({@code design.md}, Risks: «Мало ответов читается как
 * решение»).
 *
 * @param key          ключ из якоря {@code [[poll:<key>]]}
 * @param question     вопрос
 * @param options      варианты по порядку
 * @param answers      сколько человек всего ответили
 * @param myOptionId   выбор текущего человека; {@code null} — не отвечал
 * @param canAnswer    можно ли ответить: обсуждение открыто ({@code BR-POLL-5})
 */
public record PollResponse(
        String key,
        String question,
        List<Option> options,
        long answers,
        UUID myOptionId,
        boolean canAnswer
) {

    /**
     * Вариант ответа с числом выбравших.
     *
     * @param id    вариант
     * @param label текст варианта
     * @param votes сколько человек его выбрали
     */
    public record Option(UUID id, String label, long votes) {
    }
}
