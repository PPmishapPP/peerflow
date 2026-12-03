package ru.peerflow.legitimacy.domain;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Выбор лидера по задаче ({@code BR-LEGIT-4}, {@code BR-LEADER-3},
 * {@code BR-LEADER-4}).
 *
 * <p>Порядок сравнения — правило сообщества, поэтому оно живёт здесь одним
 * компаратором, а не в SQL и не в сервисе:
 * <ol>
 *   <li>больше легитимности — выше ({@code BR-LEADER-3});</li>
 *   <li>при равенстве — случайный, но устойчивый ключ ({@code BR-LEADER-4}).</li>
 * </ol>
 *
 * <p>Случайность вписана в тот же ряд: ключ — детерминированная функция пары
 * «предмет + человек», а не вызов генератора. Поэтому результат непредсказуем
 * для участников, но одинаков при каждом перечитывании: иначе лидер менялся бы
 * от простого обновления экрана.
 *
 * <p>Репутация и дата вступления тай-брейкерами больше не являются: выслуга и
 * накопления — не заслуга при выборе ({@code BR-REP-3}).
 */
public final class LeaderElection {

    private LeaderElection() {
    }

    /**
     * Кандидат с его показателями на момент выборов.
     *
     * @param subjectId   предложение или задача — соль случайного ключа
     * @param candidateId аккаунт
     * @param displayName имя для человека
     * @param support     сколько легитимности передано
     */
    public record CandidateScore(
            UUID subjectId,
            UUID candidateId,
            String displayName,
            long support
    ) {
        public CandidateScore {
            Objects.requireNonNull(subjectId, "предмет обязателен");
            Objects.requireNonNull(candidateId, "кандидат обязателен");
        }
    }

    /**
     * Сравнение кандидатов по правилам сообщества
     * ({@code BR-LEADER-3}, {@code BR-LEADER-4}).
     *
     * <p>Каждый слой записан отдельно и явно «по убыванию»: вложенный
     * {@code reversed()} над цепочкой легко прочитать наоборот и молча
     * перевернуть тай-брейкеры.
     */
    private static final Comparator<CandidateScore> BY_MANDATE = Comparator
            .comparingLong(CandidateScore::support).reversed()
            .thenComparing(LeaderElection::randomKey);

    /**
     * Устойчивый случайный ключ пары «предмет + человек»
     * ({@code BR-LEADER-4}).
     *
     * <p>Имя UUID считается из тех же двух значений, поэтому повторный вызов
     * даёт то же самое. Соль — идентификатор предмета: один и тот же человек в
     * разных задачах получает разные ключи, и «везучий» кандидат не выигрывает
     * везде.
     *
     * @param score кандидат с показателями
     * @return ключ, по которому равенство поддержки решается случайно
     */
    private static UUID randomKey(CandidateScore score) {
        String seed = score.subjectId() + "|" + score.candidateId();
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Упорядочивает кандидатов от сильнейшего к слабейшему.
     *
     * @param scores кандидаты с показателями
     * @return список в порядке убывания силы
     */
    public static List<CandidateScore> rank(List<CandidateScore> scores) {
        List<CandidateScore> ordered = new ArrayList<>(scores);
        ordered.sort(BY_MANDATE);
        return List.copyOf(ordered);
    }

    /**
     * Выбирает лидера ({@code BR-LEGIT-4}, {@code BR-LEADER-3}).
     *
     * <p>Если никто не собрал ни одной единицы доверия, лидера нет: назначать
     * «кандидата по алфавиту» значило бы выдать мандат без поддержки
     * сообщества.
     *
     * @param scores кандидаты с показателями
     * @return победитель или пусто, если поддержки нет ни у кого
     */
    public static Optional<CandidateScore> elect(List<CandidateScore> scores) {
        return rank(scores).stream()
                .filter(score -> score.support() > 0)
                .findFirst();
    }

    /**
     * Ищет кандидата, обогнавшего действующего лидера ({@code BR-LEADER-9}).
     *
     * <p>Обгон — строгое неравенство: при равной поддержке лидер не меняется
     * ({@code BR-LEADER-9}). Иначе два равных кандидата «перекидывали» бы
     * мандат друг другу от каждого обновления экрана, и правило «лидер —
     * наибольшая поддержка» превратилось бы в «лидер — первый по ключу».
     *
     * <p>Победитель выбирается тем же компаратором, что и на выборах: при
     * обгоне сравнивать надо не только с лидером, но и между обогнавшими.
     *
     * @param scores        кандидаты с показателями
     * @param leaderId      действующий лидер
     * @param leaderSupport сколько поддержки у действующего лидера сейчас
     * @return обогнавший кандидат; пусто, если обгона нет
     */
    public static Optional<CandidateScore> overtaker(List<CandidateScore> scores,
                                                     UUID leaderId,
                                                     long leaderSupport) {
        return rank(scores).stream()
                .filter(score -> !Objects.equals(score.candidateId(), leaderId))
                .filter(score -> score.support() > leaderSupport)
                .findFirst();
    }
}
