package ru.peerflow.task.domain;

/**
 * Сводка голосов «выполнено / не выполнено» ({@code BR-VOTE-5},
 * {@code BR-OVER-9}).
 *
 * <p>Отдельный тип, а не пара чисел: по нему считается итог закрытия, и
 * «выполнено» с «не выполнено» не должны собираться вручную в двух местах.
 * Смысл полей тот же, что у {@link ru.peerflow.proposal.domain.DecisionTally}:
 * для арифметики важно только соотношение «за» и «против».
 *
 * @param completed сколько голосов «выполнено»
 * @param notCompleted сколько голосов «не выполнено»
 */
public record ClosureTally(long completed, long notCompleted) {

    /**
     * Всего подано голосов.
     *
     * @return сумма голосов «выполнено» и «не выполнено»
     */
    public long total() {
        return completed + notCompleted;
    }
}
