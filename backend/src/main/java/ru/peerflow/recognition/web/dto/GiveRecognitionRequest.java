package ru.peerflow.recognition.web.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import ru.peerflow.recognition.domain.RecognitionSubjectKind;

/**
 * Просьба передать признание ({@code BR-RECOG-3}).
 *
 * <p>Получателя сервер выводит сам: им становится исполнитель работы — явно
 * назначенный у подзадачи ({@code BR-SUB-2}) или лидер задачи, действующий либо
 * последний ({@code BR-SUB-3}, {@code design.md}, решение 4). Присланный
 * клиентом получатель дал бы вторую форму правды о том, кто сделал работу, и
 * позволил бы признать не того, кто её выполнял.
 *
 * <p>Число единиц положительное; хватает ли запаса — проверяет сервер, а не
 * клиент: остаток считается на момент действия, и клиентское число может
 * устареть.
 *
 * @param subjectKind вид работы: задача или подзадача
 * @param subjectId   идентификатор работы
 * @param points      сколько единиц передают; больше нуля
 */
public record GiveRecognitionRequest(
        @NotNull(message = "вид работы обязателен")
        RecognitionSubjectKind subjectKind,

        @NotNull(message = "работа обязательна")
        UUID subjectId,

        @Positive(message = "признание передаётся только положительное")
        long points
) {
}
