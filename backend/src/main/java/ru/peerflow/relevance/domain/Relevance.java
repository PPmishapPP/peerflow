package ru.peerflow.relevance.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;

/**
 * Значимость объекта в очереди на внимание ({@code BR-REL-2}, {@code BR-REL-3},
 * {@code BR-OVER-3}).
 *
 * <p>Значимость — не одно число, а пара «ждёт ли оценки» плюс «перевес меток».
 * Свести её к числу нельзя: объект без меток обязан стоять выше любого
 * оценённого, а объект с перевесом {@code +2} и объект с перевесом {@code 0}
 * сравнимы обычным порядком. Поэтому локовка «сверху неоценённое» — часть
 * значения, а не украшение компаратора.
 *
 * <p>Раньше каждый потребитель собирал ключ сортировки сам (у сообщений —
 * «плюсы, затем минусы», у предложений — «участники плюс перевес голосов»), и
 * две шкалы разъехались. Теперь ключ один, и он же используется обоими
 * доменами.
 *
 * <p>Почему «нет оценки» — это ровно ноль меток, а не нулевой перевес:
 * {@code +2/−2} — это оценённый, но спорный объект. Если бы он попадал в блок
 * ожидания, он оказывался бы выше {@code +5}, что противоречит смыслу блока.
 *
 * @param waitingForReview ждёт ли оценки: меток нет и окно ещё не истекло
 * @param score            значимость: метки «вверх» минус метки «вниз»
 * @param createdAt        момент создания — второй ключ порядка
 */
public record Relevance(boolean waitingForReview, long score, Instant createdAt) {

    public Relevance {
        Objects.requireNonNull(createdAt, "момент создания обязателен");
    }

    /**
     * Считает значимость по числу меток и текущему моменту ({@code BR-REL-2},
     * {@code BR-REL-3}).
     *
     * <p>Граница окна — «строго раньше»: объект, которому ровно 5 часов,
     * считается истёкшим. Иначе решение зависело бы от микросекунд между
     * созданием и чтением, и два запроса подряд давали бы разный порядок.
     *
     * @param up        число меток «вверх»
     * @param down      число меток «вниз»
     * @param createdAt момент создания объекта
     * @param now       текущий момент
     * @param window    окно ожидания оценки
     * @return значимость объекта
     * @throws IllegalArgumentException если счётчики отрицательны
     */
    public static Relevance of(long up, long down, Instant createdAt, Instant now,
                               Duration window) {
        Objects.requireNonNull(createdAt, "момент создания обязателен");
        Objects.requireNonNull(now, "текущий момент обязателен");
        Objects.requireNonNull(window, "окно ожидания обязательно");
        if (up < 0 || down < 0) {
            throw new IllegalArgumentException("число меток не может быть отрицательным");
        }
        boolean noMarks = up + down == 0;
        boolean windowStillOpen = now.isBefore(createdAt.plus(window));
        return new Relevance(noMarks && windowStillOpen, up - down, createdAt);
    }

    /**
     * Порядок очереди: сначала ждущие оценки по возрастанию даты, затем
     * оценённые по убыванию значимости, при равенстве — по возрастанию даты.
     *
     * <p>Дата в обоих блоках идёт по возрастанию, и это одно правило, а не
     * два. «Ждёт оценки» — очередь: раньше созданное не должно застревать.
     * У оценённых при равной значимости выше более ранний довод: он уже прошёл
     * проверку временем, а свежий ещё нет.
     */
    public static final Comparator<Relevance> ORDER = (first, second) -> {
        if (first.waitingForReview != second.waitingForReview) {
            return first.waitingForReview ? -1 : 1;
        }
        if (first.waitingForReview) {
            return first.createdAt.compareTo(second.createdAt);
        }
        int byScore = Long.compare(second.score, first.score);
        if (byScore != 0) {
            return byScore;
        }
        return first.createdAt.compareTo(second.createdAt);
    };
}
