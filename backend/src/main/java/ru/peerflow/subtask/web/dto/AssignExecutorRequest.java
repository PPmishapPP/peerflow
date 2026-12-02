package ru.peerflow.subtask.web.dto;

/**
 * Назначение или снятие исполнителя подзадачи ({@code BR-SUB-2}).
 *
 * <p>{@code executorId}, равный {@code null}, снимает назначение: подзадачу
 * снова исполняет действующий лидер задачи ({@code BR-SUB-3}). Пустая строка
 * тоже считается снятием — клиенту не нужно различать «нет поля» и «явно
 * пусто».
 *
 * @param executorId новый исполнитель; {@code null} или пусто — снять
 */
public record AssignExecutorRequest(String executorId) {

    /**
     * Приводит пустое значение к «снять назначение».
     *
     * @return идентификатор исполнителя или {@code null}
     */
    public String normalizedExecutorId() {
        return executorId == null || executorId.isBlank() ? null : executorId.trim();
    }
}
