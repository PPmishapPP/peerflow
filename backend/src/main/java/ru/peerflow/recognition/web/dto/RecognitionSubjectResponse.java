package ru.peerflow.recognition.web.dto;

import java.util.UUID;

import ru.peerflow.recognition.domain.RecognitionSubjectKind;

/**
 * Работа, за которую передано признание ({@code BR-RECOG-3},
 * {@code BR-RECOG-4}).
 *
 * <p>Заголовок приходит вместе с видом и адресом: витрина показывает «за что
 * признали» так, чтобы по строке можно было перейти к работе. Складывать
 * заголовок на клиенте значило бы заставить его помнить, где искать задачу и
 * где подзадачу.
 *
 * <p>{@code taskId} заполнен у подзадачи и пуст у задачи: адрес подзадачи
 * начинается с задачи ({@code BR-WEB-8}), и без него клиенту пришлось бы
 * разбирать, где искать родителя.
 *
 * @param kind   вид работы
 * @param id     идентификатор работы
 * @param title  заголовок работы; не {@code null}
 * @param taskId задача подзадачи; {@code null}, если работа — сама задача
 */
public record RecognitionSubjectResponse(
        RecognitionSubjectKind kind,
        UUID id,
        String title,
        UUID taskId
) {
}
