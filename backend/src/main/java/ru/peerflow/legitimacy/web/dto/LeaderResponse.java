package ru.peerflow.legitimacy.web.dto;

import java.time.Instant;
import java.util.UUID;

import ru.peerflow.legitimacy.domain.MandateEndReason;

/**
 * Лидер задачи и состояние его мандата ({@code BR-LEGIT-4},
 * {@code BR-LEADER-6}, {@code BR-LEADER-10}).
 *
 * <p>Порога удержания больше нет: мандат кончается, когда поддержка падает до
 * нуля ({@code BR-LEADER-10}), а не когда она опускается ниже доли от исходной.
 * Поэтому {@code initialSupport} остаётся только как история выборов — по нему
 * клиент показывает, с чего лидер начинал.
 *
 * @param memberId       аккаунт лидера
 * @param displayName    имя для человека
 * @param hasAvatar      есть ли у лидера фото ({@code BR-WEB-12})
 * @param support        сколько легитимности у него сейчас
 * @param initialSupport сколько было при выборах
 * @param taskBudget     бюджет, за который он работает ({@code BR-BUDGET-7});
 *                       {@code null}, если мандат уже не действует или у
 *                       задачи нет бюджета ({@code BR-LEADER-12})
 * @param startedAt      когда мандат выдан
 * @param active         действует ли мандат
 * @param endReason      почему завершён; {@code null} — действует
 */
public record LeaderResponse(
        UUID memberId,
        String displayName,
        boolean hasAvatar,
        long support,
        long initialSupport,
        Long taskBudget,
        Instant startedAt,
        boolean active,
        MandateEndReason endReason
) {
}
