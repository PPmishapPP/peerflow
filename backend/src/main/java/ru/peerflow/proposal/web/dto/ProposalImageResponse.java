package ru.peerflow.proposal.web.dto;

import java.util.UUID;

/**
 * Изображение описания глазами читателя ({@code BR-FORMAT-3}).
 *
 * <p>{@code url} — адрес, по которому клиент скачает файл с токеном. Прямо в
 * {@code <img src>} он не годится: браузер не приложит заголовок
 * {@code Authorization}, и сервер ответит {@code 401} ({@code BR-PRIV-1},
 * {@code design.md}, решение 7). Поэтому клиент качает файл и подставляет
 * временную ссылку, а поле нужно, чтобы знать, что качать.
 *
 * @param id          идентификатор изображения — по нему текст ссылается якорем
 * @param url         адрес файла закрытого токеном
 * @param contentType тип содержимого
 */
public record ProposalImageResponse(
        UUID id,
        String url,
        String contentType
) {
}
