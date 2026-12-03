package ru.peerflow.standing.domain;

import java.time.Instant;

import ru.peerflow.proposal.domain.VotingRules;

/**
 * Чем заканчивается голосование по претензии ({@code BR-VOTE-17}).
 *
 * <p>Правила те же, что у решения «делаем / не делаем»: тот же срок, та же
 * досрочка и то же простое большинство. Отличается один пункт, и он важен:
 * при равенстве голосов претензия считается недоказанной, и работа
 * продолжается. Бремя доказательства на жалующемся, а не на держателе
 * ({@code design.md}, решение 4).
 *
 * <p>Почему отдельный тип, а не {@code VotingOutcome}: у того «нет голосов»
 * означает отказ от работы, а здесь — продолжение. Переиспользовать тип без
 * переопределения семантики значило бы оставить в коде правило, которое для
 * этой работы неверно.
 *
 * @param decision что делать с работой
 * @param reason   почему — это видит человек в карточке
 */
public record ComplaintOutcome(Decision decision, String reason) {

    /**
     * Сколько голосов минимум нужно для досрочного закрытия — как у решения о
     * работе ({@code BR-VOTE-11}): один голос не должен решать за всех.
     */
    private static final long MIN_VOTES_FOR_EARLY_CLOSE = 2;

    /** Решение по претензии. */
    public enum Decision {

        /** Голосование продолжается. */
        KEEP_OPEN,

        /** Претензия доказана: работа прекращается. */
        TERMINATE,

        /** Претензия не доказана: работа продолжается, оплата возобновляется. */
        CONTINUE
    }

    /**
     * Голосование закрыто и решение принято.
     *
     * @return {@code true}, если вопрос закрыт
     */
    public boolean isFinal() {
        return decision != Decision.KEEP_OPEN;
    }

    /**
     * Претензия доказана.
     *
     * @return {@code true}, если работу прекращают
     */
    public boolean terminates() {
        return decision == Decision.TERMINATE;
    }

    /**
     * Пора ли закрывать голосование по претензии и с каким итогом.
     *
     * @param terminateVotes сколько голосов «прекратить»
     * @param continueVotes  сколько голосов «продолжать»
     * @param rules          срок и пороги — те же, что у решения о работе
     * @param members        сколько действующих членов в сообществе
     * @param openedAt       когда претензия открыта
     * @param now            текущий момент
     * @return что делать с работой
     */
    public static ComplaintOutcome evaluate(long terminateVotes, long continueVotes,
                                            VotingRules rules, long members,
                                            Instant openedAt, Instant now) {
        long total = terminateVotes + continueVotes;
        boolean expired = !now.isBefore(rules.deadlineFor(openedAt));

        if (expired) {
            if (total == 0) {
                // BR-VOTE-17: без голосов претензия не доказана — работа
                // продолжается. Это инверсия BR-VOTE-12, и она осознанна.
                return new ComplaintOutcome(Decision.CONTINUE,
                        "за время разбора не подано ни одного голоса");
            }
            // Строгое большинство: при равенстве продолжает работать.
            if (terminateVotes > continueVotes) {
                return new ComplaintOutcome(Decision.TERMINATE,
                        "большинство проголосовавших — за прекращение");
            }
            return new ComplaintOutcome(Decision.CONTINUE,
                    "большинства за прекращение нет");
        }

        long needed = rules.requiredParticipants(members);
        if (total < Math.max(needed, MIN_VOTES_FOR_EARLY_CLOSE)) {
            return new ComplaintOutcome(Decision.KEEP_OPEN,
                    "ждём голоса сообщества");
        }
        if (hasOverwhelmingLead(terminateVotes, continueVotes,
                rules.earlyCloseLead())) {
            return new ComplaintOutcome(Decision.TERMINATE,
                    "сообщество активно голосует за прекращение");
        }
        if (hasOverwhelmingLead(continueVotes, terminateVotes,
                rules.earlyCloseLead())) {
            return new ComplaintOutcome(Decision.CONTINUE,
                    "сообщество активно голосует за продолжение");
        }
        return new ComplaintOutcome(Decision.KEEP_OPEN,
                "перевес пока не решающий, ждём окончания срока");
    }

    private static boolean hasOverwhelmingLead(long leading, long other, int lead) {
        return leading > 0 && leading >= other * lead;
    }
}
