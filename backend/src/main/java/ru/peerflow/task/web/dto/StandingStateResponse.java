package ru.peerflow.task.web.dto;

import java.time.Instant;

/**
 * Стоимость, подписки и подтверждение постоянной работы ({@code BR-WORK-2} –
 * {@code BR-WORK-6}, {@code BR-BUDGET-13}).
 *
 * <p>Отдельным блоком, а не полями вперемешку с разовой работой: у разовой
 * задачи этих значений нет вовсе, и плоский набор nullable-полей заставлял бы
 * клиент собирать правило «какие из них имеют смысл» самому
 * ({@code BR-WEB-5}). Отсутствие блока значит «работа разовая».
 *
 * <p>Почему здесь же претензия, а не отдельный запрос. Всё это — состояние
 * одной карточки в один момент времени: подписки, подтверждение и разбор
 * претензии читаются вместе, и второй запрос показал бы человеку две разные
 * картины одной работы.
 *
 * <p>Деньги постоянной работы ({@code monthlyBudget}, {@code monthRemaining}) —
 * отдельные поля, а не переиспользование {@code rate}: ставка — поток признания
 * по {@code BR-WORK-4}, деньги — месячный бюджет по {@code BR-BUDGET-13}, и
 * складывать их значило бы смешать два контура ({@code BR-BUDGET-11}).
 *
 * @param rate              ставка признания в сутки ({@code BR-WORK-2})
 * @param termEnd           срок; {@code null} — работа бессрочная
 *                          ({@code BR-WORK-1})
 * @param subscribers       сколько членов подписано ({@code BR-WORK-3})
 * @param covered           сколько ставки покрыто подписками за период
 * @param shortfall         недобор: ставка минус покрытое ({@code BR-WORK-4})
 * @param myShare           своя доля в сутки, если человек подписан; иначе
 *                          {@code null}
 * @param subscribed        подписан ли текущий человек ({@code BR-WORK-3})
 * @param canSubscribe      может ли текущий человек подписаться: работа идёт,
 *                          он не держатель и ещё не подписан
 * @param holder            является ли текущий человек действующим держателем
 * @param periodStart       начало текущих суток — период, который подтверждают
 * @param periodConfirmedAt когда держатель подтвердил текущий период;
 *                          {@code null} — ещё не подтверждал ({@code BR-WORK-5})
 * @param canConfirm        может ли текущий человек подтвердить период: он
 *                          держатель, работа идёт и период ещё не подтверждён
 * @param complaintOpen     открыт ли разбор претензии ({@code BR-WORK-6})
 * @param complaintStatus   чем сейчас кончается разбор — словами для человека
 * @param complaintDeadline когда голосование по претензии закроется само
 *                          ({@code BR-VOTE-17})
 * @param myComplaintVote   голос текущего человека по претензии: {@code true}
 *                          «прекратить», {@code false} «продолжать»,
 *                          {@code null} — не голосовал
 * @param canComplain       может ли текущий человек подать претензию: работа
 *                          идёт и открытой претензии нет
 * @param monthlyBudget     денежный бюджет работы на календарный месяц;
 *                          {@code null} — денег нет ({@code BR-BUDGET-13})
 * @param monthRemaining    остаток текущего месяца; {@code null}, если бюджета
 *                          нет ({@code BR-BUDGET-14})
 */
public record StandingStateResponse(
        long rate,
        Instant termEnd,
        long subscribers,
        long covered,
        long shortfall,
        Long myShare,
        boolean subscribed,
        boolean canSubscribe,
        boolean holder,
        Instant periodStart,
        Instant periodConfirmedAt,
        boolean canConfirm,
        boolean complaintOpen,
        String complaintStatus,
        Instant complaintDeadline,
        Boolean myComplaintVote,
        boolean canComplain,
        Long monthlyBudget,
        Long monthRemaining
) {
}
