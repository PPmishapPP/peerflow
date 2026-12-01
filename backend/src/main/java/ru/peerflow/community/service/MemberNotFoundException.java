package ru.peerflow.community.service;

import java.util.UUID;

/**
 * Профиль запрошен у аккаунта, которого нет среди действующих членов своего
 * сообщества ({@code BR-PRIV-1}, {@code BR-JOIN-8}).
 *
 * <p>Отдельно от {@link MembershipRequiredException}: та отвечает на вопрос «кто
 * спрашивает» и даёт {@code 403}, а здесь проблема в том, кого назвали. Чужой
 * аккаунт, удалённый и несуществующий неразличимы осознанно: иначе по коду
 * ответа можно было бы выяснить, кто ещё есть в системе.
 */
public class MemberNotFoundException extends RuntimeException {

    /**
     * Создаёт исключение для аккаунта, которого нет в составе сообщества.
     *
     * @param id идентификатор, по которому искали
     */
    public MemberNotFoundException(UUID id) {
        super("член сообщества не найден: " + id);
    }
}
