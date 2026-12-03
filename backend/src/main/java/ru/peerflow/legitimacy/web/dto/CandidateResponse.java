package ru.peerflow.legitimacy.web.dto;

import java.util.UUID;

/**
 * Кандидат глазами клиента ({@code BR-LEADER-1}–{@code BR-LEADER-4}).
 *
 * <p>Показатели приходят посчитанными: порядок кандидатов и тай-брейкеры —
 * правило сообщества, и клиент не должен воспроизводить его сам
 * ({@code BR-LEADER-4}).
 *
 * @param memberId    аккаунт кандидата
 * @param displayName имя для человека
 * @param hasAvatar   есть ли у кандидата фото ({@code BR-WEB-12})
 * @param support     сколько легитимности передано ему сейчас
 * @param price       за сколько он выполнит задачу ({@code BR-BUDGET-8},
 *                    {@code BR-BUDGET-9}); пусто — согласен с потолком,
 *                    {@code 0} — бесплатно; {@code null} у постоянной работы
 *                    ({@code BR-BUDGET-11}, {@code BR-BUDGET-12})
 * @param me          кандидат ли это текущий пользователь
 */
public record CandidateResponse(
        UUID memberId,
        String displayName,
        boolean hasAvatar,
        long support,
        Long price,
        boolean me
) {
}
