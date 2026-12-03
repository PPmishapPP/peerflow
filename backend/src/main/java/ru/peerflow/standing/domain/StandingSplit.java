package ru.peerflow.standing.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Деление ставки между подписчиками за период ({@code BR-WORK-3},
 * {@code BR-WORK-4}).
 *
 * <p>Правило одно: ставка делится на равные доли с точностью до единицы
 * признания, а сумма долей за период равна ставке. Остаток от деления
 * распределяется по кругу — по одной единице первым подписчикам в устойчивом
 * порядке. Так при ставке 100 и 12 подписчиках восемь платят 8, четверо — 9, и
 * ни у кого нет повода считать, что его обделили дважды: порядок задан
 * подпиской, а не случаем.
 *
 * <p>Почему не «каждый платит поровну с округлением вниз»: сумма тогда была бы
 * меньше ставки, и разница превращалась бы в недобор, который никто не в силах
 * объяснить. Скрытый недобор хуже неравных долей: он выглядит как ошибка.
 *
 * <p>Почему не общий котёл: он требует, чтобы кто-то распоряжался расходом от
 * имени всех, то есть новой власти, которую никто не выбирал
 * ({@code design.md}, решение 2).
 *
 * @param rate   ставка работы в сутки
 * @param shares доли подписчиков; пусто — подписчиков нет
 */
public record StandingSplit(long rate, List<StandingShare> shares) {

    public StandingSplit {
        Objects.requireNonNull(shares, "доли обязательны");
        if (rate < 0) {
            throw new IllegalArgumentException("ставка не может быть отрицательной");
        }
        Set<UUID> seen = new HashSet<>();
        for (StandingShare share : shares) {
            if (!seen.add(share.memberId())) {
                throw new IllegalArgumentException(
                        "подписчик не может платить две доли за один период");
            }
        }
        shares = List.copyOf(shares);
    }

    /**
     * Делит ставку между подписчиками ({@code BR-WORK-3}).
     *
     * <p>Порядок подписчиков задаёт, кому достанутся доли на единицу больше.
     * Он должен быть устойчивым — иначе одна и та же работа платила бы разным
     * людям больше от запроса к запросу.
     *
     * @param rate        ставка в сутки; больше нуля
     * @param subscribers подписчики в устойчивом порядке
     * @return доли; сумма равна ставке
     * @throws IllegalArgumentException если ставка не положительна или есть повторы
     */
    public static StandingSplit of(long rate, List<UUID> subscribers) {
        Objects.requireNonNull(subscribers, "подписчики обязательны");
        if (rate <= 0) {
            throw new IllegalArgumentException("ставка должна быть больше нуля");
        }
        if (subscribers.isEmpty()) {
            // BR-WORK-4: подписчиков нет — держатель получает ноль, и недобор
            // равен всей ставке. Молча делить не на что.
            return new StandingSplit(rate, List.of());
        }
        Set<UUID> unique = new HashSet<>(subscribers);
        if (unique.size() != subscribers.size()) {
            throw new IllegalArgumentException("подписчик указан дважды");
        }

        int count = subscribers.size();
        long base = rate / count;
        long remainder = rate % count;

        List<StandingShare> shares = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            // Остаток раздаётся по кругу: первые remainder человек платят на
            // единицу больше. Сумма долей при этом ровно равна ставке.
            long planned = index < remainder ? base + 1 : base;
            shares.add(new StandingShare(subscribers.get(index), planned, planned));
        }
        return new StandingSplit(rate, shares);
    }

    /**
     * Сколько ставки покрыто подписками.
     *
     * @return сумма оплаченных долей
     */
    public long covered() {
        return shares.stream().mapToLong(StandingShare::paid).sum();
    }

    /**
     * Сколько ставки не покрыто ({@code BR-WORK-4}).
     *
     * <p>Недобор — единственное, что сервер обязан показать: иначе человек
     * видит «работа стоит 100», а держатель получает меньше, и объяснения нет.
     *
     * @return ставка минус покрытое; без подписчиков равен ставке
     */
    public long shortfall() {
        return rate - covered();
    }

    /**
     * Сколько не хватает отдельному подписчику до его доли.
     *
     * @param memberId подписчик
     * @return недобор этого человека; {@code 0}, если его нет среди подписчиков
     */
    public long shortfallOf(UUID memberId) {
        return shares.stream()
                .filter(share -> Objects.equals(share.memberId(), memberId))
                .mapToLong(StandingShare::shortfall)
                .sum();
    }

    /**
     * Доля отдельного подписчика.
     *
     * @param memberId подписчик
     * @return доля или {@code null}, если человек не подписан
     */
    public StandingShare shareOf(UUID memberId) {
        return shares.stream()
                .filter(share -> Objects.equals(share.memberId(), memberId))
                .findFirst()
                .orElse(null);
    }
}
