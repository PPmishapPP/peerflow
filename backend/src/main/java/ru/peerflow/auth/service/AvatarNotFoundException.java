package ru.peerflow.auth.service;

import java.util.UUID;

/**
 * Фото профиля не найдено или недоступно запрашивающему.
 *
 * <p>Отсутствие снимка и запрет на просмотр снимка чужого сообщества дают
 * одинаковый ответ ({@code BR-PRIV-1}). Разные коды позволили бы перебором
 * выяснить, у кого есть фотография и в каком сообществе он состоит.
 */
public class AvatarNotFoundException extends RuntimeException {

    public AvatarNotFoundException(UUID userId) {
        super("фото профиля не найдено");
    }
}
