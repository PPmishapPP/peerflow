package ru.peerflow.legitimacy.web.dto;

import java.util.UUID;

/**
 * Кому человек передал легитимность по одной задаче или предложению, и что с
 * этим предметом происходит сейчас ({@code BR-LEGIT-2}, {@code BR-LEGIT-5},
 * {@code BR-LEGIT-7}).
 *
 * <p>Одна строка — одна задача или одно предложение, а не одна передача: в
 * профиле важно видеть и те, где доверие осталось у себя. Иначе «ничего не
 * передано» выглядело бы как «задач нет».
 *
 * <p>Ровно одно из полей {@code taskId} / {@code proposalId} заполнено: работа
 * в профиле — это задача, обсуждение — предложение. Отдельные поля, а не общий
 * {@code subjectId}: клиенту нужно знать, куда вести человека по ссылке.
 *
 * <p>Стадия приходит подписью, а не перечислением. Стадий две и они из разных
 * доменов: у задачи — {@link ru.peerflow.task.domain.TaskStage}, у предложения —
 * {@link ru.peerflow.proposal.domain.ProposalStage}. Общий тип ради одного
 * бейджа в профиле заставил бы клиент сводить два перечисления к одной подписи,
 * то есть выводить статус самому — этого не разрешает {@code BR-WEB-5}.
 * Подпись берётся из {@code label()} той стадии, которая относится к предмету
 * строки.
 *
 * @param taskId        задача; {@code null} — строка про предложение
 * @param proposalId    предложение; {@code null} — строка про задачу
 * @param title         название для человека
 * @param recipientId   кому передана легитимность; {@code null} — доверие у
 *                      себя ({@code BR-LEGIT-5})
 * @param recipientName имя получателя; {@code null}, если не передана
 * @param recipientHasAvatar есть ли у получателя фото ({@code BR-WEB-12});
 *                      {@code false}, если доверие не передано
 * @param stage         подпись текущей стадии задачи или предложения
 *                      ({@code BR-LEGIT-7}); клиент показывает её как есть
 * @param closureOpen   идёт ли по задаче голосование «выполнено / не
 *                      выполнено» ({@code BR-LIFE-8}); для предложения и
 *                      закрытой задачи — {@code false}
 */
public record DelegationResponse(
        UUID taskId,
        UUID proposalId,
        String title,
        UUID recipientId,
        String recipientName,
        boolean recipientHasAvatar,
        String stage,
        boolean closureOpen
) {
}
