package ru.peerflow.proposal.service;

import java.util.UUID;

/**
 * Изображение или опрос описания не найдены ({@code BR-PRIV-1},
 * {@code BR-FORMAT-3}).
 *
 * <p>Отсутствие и чужая картинка дают один ответ осознанно: иначе перебором
 * можно было бы узнать, какие файлы загружены в чужом сообществе.
 */
public class ProposalFormatNotFoundException extends RuntimeException {

    public ProposalFormatNotFoundException(UUID id) {
        super("оформление описания не найдено: " + id);
    }

    /**
     * Опрос, на который ссылается адрес, не найден.
     *
     * @param pollKey ключ опроса
     */
    public ProposalFormatNotFoundException(String pollKey) {
        super("опрос описания не найден: " + pollKey);
    }
}
