package ru.peerflow.recognition.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Предмет признания: конкретная работа, за которую говорят спасибо
 * ({@code BR-RECOG-3}).
 *
 * <p>Задача или подзадача, а не «человек вообще»: жест привязан к работе,
 * потому что провенанс отвечает «за что», а не только «кому»
 * ({@code BR-RECOG-4}). Один и тот же человек может получить признание
 * несколько раз за разные работы и даже несколько раз за одну.
 *
 * @param kind вид работы
 * @param id   идентификатор задачи или подзадачи
 */
public record RecognitionSubject(RecognitionSubjectKind kind, UUID id) {

    /**
     * Создаёт предмет признания.
     *
     * @param kind вид работы
     * @param id   идентификатор работы
     * @throws IllegalArgumentException если вид или идентификатор не заданы
     */
    public RecognitionSubject {
        Objects.requireNonNull(kind, "вид работы обязателен");
        Objects.requireNonNull(id, "работа обязательна");
    }
}
