package ru.peerflow.recognition.service;

/**
 * У дающего не хватает признания на жест ({@code BR-RECOG-3}).
 *
 * <p>Это не ошибка ввода: число в порядке, но запас уже другой — его мог
 * потратить этот же человек в другой вкладке. Поэтому {@code 409}, а не
 * {@code 400}, и отдельный тип: клиент показывает причину рядом с формой, а не
 * «некорректные данные».
 */
public class InsufficientRecognitionException extends RuntimeException {

    /**
     * Создаёт исключение о нехватке признания.
     *
     * @param balance сколько осталось
     * @param points  сколько просили передать
     */
    public InsufficientRecognitionException(long balance, long points) {
        super("не хватает признания: остаток " + balance + ", нужно " + points);
    }
}
