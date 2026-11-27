package ru.peerflow.discussion.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;

import ru.peerflow.relevance.domain.Relevance;

/**
 * Порядок сообщений в ветке ({@code BR-DISC-6}, {@code BR-DISC-7}).
 *
 * <p>Порядок — правило сообщества, а не оформление экрана, поэтому живёт в
 * домене и применяется одинаково к корням и к ответам любого уровня
 * ({@code BR-DISC-6}). Клиент порядок не пересчитывает.
 *
 * <p>Сама формула порядка здесь не описана: она принадлежит правилу
 * «по делу» ({@link Relevance#ORDER}) и одна для сообщений и предложений.
 * Этот класс только привязывает её к сообщению и добавляет сортировку
 * «Новые», которая о метках не знает вовсе.
 */
public final class MessageOrder {

    /**
     * «По делу»: сообщения, ждущие оценки, идут выше, затем по значимости
     * ({@code BR-REL-3}).
     *
     * @param now    момент чтения ветки
     * @param window окно ожидания оценки
     * @return компаратор сообщений
     */
    public static Comparator<Message> relevant(Instant now, Duration window) {
        return Comparator.comparing(
                message -> message.relevance(now, window),
                Relevance.ORDER);
    }

    /**
     * «Новые»: свежее сверху, чтобы новое не тонуло под старым
     * ({@code BR-DISC-5}).
     */
    public static final Comparator<Message> NEWEST = Comparator
            .comparing(Message::getCreatedAt)
            .reversed();

    private MessageOrder() {
    }
}
