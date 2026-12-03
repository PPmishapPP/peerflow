package ru.peerflow.shared.storage;

/**
 * Не удалось записать вложение на диск сервера.
 *
 * <p>Отдельный тип нужен, чтобы не путать сбой хранилища с любым другим
 * {@code IOException}. Раньше совет по {@code IOException} ловил заодно и
 * разрыв соединения у SSE-подписчика: Tomcat сообщает о нём через
 * {@code AsyncRequestNotUsableException}, а тот — наследник {@code IOException}.
 * Из-за этого штатное отключение клиента превращалось в {@code 500}
 * «Не удалось сохранить файл» и шум в логе.
 *
 * <p>Исключение непроверяемое: вызывающий код не может осмысленно
 * восстановиться после отказа диска — это наша проблема, клиенту остаётся
 * ответ {@code 500}.
 */
public class StorageFailureException extends RuntimeException {

    public StorageFailureException(String message, Throwable cause) {
        super(message, cause);
    }
}
