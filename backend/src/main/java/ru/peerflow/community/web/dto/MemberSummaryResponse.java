package ru.peerflow.community.web.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Строка списка членов: краткая карточка человека ({@code BR-JOIN-8},
 * {@code BR-JOIN-9}).
 *
 * <p>Краткая карточка намеренно не повторяет профиль: здесь только то, по чему
 * человек узнаётся в списке, — фото, имя, описание и репутация. Голоса и
 * передачи доверия живут в профиле ({@code BR-JOIN-9}): переход из списка
 * должен давать то, чего в строке нет.
 *
 * <p>Значения считает сервер ({@code BR-WEB-5}): репутация приходит суммой
 * журнала, дата вступления — сохранённым моментом. Клиент их только
 * упорядочивает, если человек выбрал порядок ({@code BR-WEB-14}).
 *
 * @param id          аккаунт — он же адрес профиля
 * @param displayName имя, которым человека называют
 * @param about       рассказ о себе; может быть {@code null}
 * @param avatarPath  путь фото внутри хранилища; по нему видна замена кадра
 * @param hasAvatar   есть ли фото ({@code BR-WEB-12}); решает сервер
 * @param joinedAt    когда человек вступил в сообщество; не {@code null}
 * @param reputation  накопленная репутация ({@code BR-REP-2})
 */
public record MemberSummaryResponse(
        UUID id,
        String displayName,
        String about,
        String avatarPath,
        boolean hasAvatar,
        Instant joinedAt,
        long reputation
) {
}
