package ru.peerflow.proposal.domain;

/**
 * Стадия предложения ({@code BR-LIFE-1}–{@code BR-LIFE-4}, {@code BR-LIFE-2}).
 *
 * <p>Предложение отвечает только на вопрос «делаем ли»: {@link #DISCUSSION} →
 * {@link #ACCEPTED} или {@link #REJECTED}. Работа по принятому предложению
 * живёт в задаче ({@code BR-TASK-1}), поэтому «в работе» и «закрыто» здесь
 * больше не бывает: это стадии {@link ru.peerflow.task.domain.TaskStage}.
 *
 * <p>Отдельный {@link #REJECTED} нужен, чтобы «не делаем» было видно в
 * истории, а не выглядело как «предложение забыли».
 */
public enum ProposalStage {

    /** Идёт обсуждение и голосование «делаем / не делаем» ({@code BR-LIFE-2}). */
    DISCUSSION("На обсуждении"),

    /** Сообщество решило «делаем»; работа идёт по задаче ({@code BR-LIFE-4}). */
    ACCEPTED("Принято"),

    /** Сообщество решило «не делаем» ({@code BR-LIFE-4}). */
    REJECTED("Не делаем");

    private final String label;

    ProposalStage(String label) {
        this.label = label;
    }

    /**
     * Название стадии для человека — как в бизнес-описании.
     *
     * @return подпись стадии
     */
    public String label() {
        return label;
    }
}
