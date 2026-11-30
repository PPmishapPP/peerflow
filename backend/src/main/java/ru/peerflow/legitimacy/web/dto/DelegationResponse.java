package ru.peerflow.legitimacy.web.dto;

import java.util.UUID;

/**
 * Кому человек передал легитимность по одной задаче или предложению
 * ({@code BR-LEGIT-2}, {@code BR-LEGIT-3}, {@code BR-LEGIT-5}).
 *
 * <p>Одна строка — одна задача или одно предложение, а не одна передача: в
 * профиле важно видеть и те, где доверие осталось у себя. Иначе «ничего не
 * передано» выглядело бы как «задач нет».
 *
 * <p>Ровно одно из полей {@code taskId} / {@code proposalId} заполнено: работа
 * в профиле — это задача, обсуждение — предложение. Отдельные поля, а не общий
 * {@code subjectId}: клиенту нужно знать, куда вести человека по ссылке.
 *
 * @param taskId        задача; {@code null} — строка про предложение
 * @param proposalId    предложение; {@code null} — строка про задачу
 * @param title         название для человека
 * @param recipientId   кому передана легитимность; {@code null} — доверие у
 *                      себя ({@code BR-LEGIT-5})
 * @param recipientName имя получателя; {@code null}, если не передана
 */
public record DelegationResponse(
        UUID taskId,
        UUID proposalId,
        String title,
        UUID recipientId,
        String recipientName
) {
}
