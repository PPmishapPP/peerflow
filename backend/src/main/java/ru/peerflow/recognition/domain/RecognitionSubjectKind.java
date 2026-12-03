package ru.peerflow.recognition.domain;

/**
 * За какую работу передают признание ({@code BR-RECOG-3}).
 *
 * <p>Предмет жеста — задача или подзадача. Отдельное перечисление, а не
 * строка: значение попадает в схему ({@code recognition_gift.subject_kind}) и
 * в ответ клиенту, и опечатка в нём разошлась бы между базой и кодом.
 */
public enum RecognitionSubjectKind {

    /** Признание за задачу целиком ({@code BR-TASK-1}). */
    TASK,

    /** Признание за подзадачу — работа исполнителя ({@code BR-SUB-3}). */
    SUBTASK
}
