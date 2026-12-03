package ru.peerflow.proposal.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Вид работы и её стоимость в момент внесения предложения
 * ({@code BR-WORK-1}, {@code BR-WORK-2}, {@code BR-BUDGET-2},
 * {@code BR-BUDGET-11}, {@code BR-BUDGET-13}).
 *
 * <p>Зачем отдельный тип: вид работы определяет, какие поля обязательны и какие
 * должны отсутствовать. Разбросай эти проверки по {@link Proposal} и
 * {@code CreateProposalRequest} — и появилось бы состояние «постоянная работа с
 * потолком», которое ни один экран не умеет показать. Здесь правило одно:
 * разовая работа знает потолок и не знает ставки, постоянная — ставку,
 * обязанности и, если автор захотел, месячный бюджет, но не потолок. Та же
 * связка записана в схеме как {@code ck_proposal_work}.
 *
 * <p>Почему не {@code Optional} и не «ноль вместо пустого»: у разовой работы
 * ставки нет, а не «ставка ноль». Пустое значение — отдельное состояние, и оно
 * должно быть невыразимо через ноль ({@code BR-BUDGET-12}).
 *
 * @param kind          вид работы
 * @param budget        потолок бюджета в рублях — только у разовой работы;
 *                      {@code null} — работы без денег
 * @param monthlyBudget денежный бюджет на месяц — только у постоянной работы;
 *                      {@code null} — денег нет
 * @param rate          ставка признания в сутки — только у постоянной работы
 * @param duties        обязанности — только у постоянной работы
 * @param termEnd       срок постоянной работы; {@code null} — бессрочная
 */
public record WorkTerms(WorkKind kind, Long budget, Long monthlyBudget, Long rate,
                        String duties, Instant termEnd) {

    public WorkTerms {
        Objects.requireNonNull(kind, "вид работы обязателен");
        requireOptionalPositive(budget, "потолок бюджета должен быть больше нуля");
        requireOptionalPositive(monthlyBudget, "месячный бюджет должен быть больше нуля");
        requireOptionalPositive(rate, "ставка признания должна быть больше нуля");
        switch (kind) {
            case ONE_OFF -> {
                if (monthlyBudget != null) {
                    throw new IllegalArgumentException(
                            "у разовой работы не бывает месячного бюджета");
                }
                if (rate != null) {
                    throw new IllegalArgumentException(
                            "у разовой работы не бывает ставки в сутки");
                }
                if (duties != null) {
                    throw new IllegalArgumentException(
                            "у разовой работы не бывает обязанностей: описание отвечает «что делаем»");
                }
                if (termEnd != null) {
                    throw new IllegalArgumentException(
                            "у разовой работы не бывает срока: её закрывает сообщество");
                }
            }
            case STANDING -> {
                if (budget != null) {
                    throw new IllegalArgumentException(
                            "у постоянной работы нет потолка бюджета: есть ставка в сутки и месячный бюджет");
                }
                if (rate == null) {
                    throw new IllegalArgumentException(
                            "постоянная работа без ставки внести нельзя: ставка больше нуля");
                }
                if (duties == null || duties.isBlank()) {
                    throw new IllegalArgumentException(
                            "постоянная работа без обязанностей внести нельзя");
                }
            }
        }
    }

    /**
     * Вид работы и её стоимость для внесения предложения ({@code BR-WORK-1}).
     *
     * <p>Обязательность полей зависит от вида: у постоянной работы нужна ставка,
     * у разовой потолок необязателен. Пустая строка обязанностей — то же, что их
     * отсутствие: поле формы, которое не заполнили, не должно создавать
     * «постоянную работу без обязанностей».
     *
     * @param kind          вид работы; {@code null} — разовая (прежнее поведение)
     * @param budget        потолок бюджета в рублях
     * @param monthlyBudget денежный бюджет на месяц — только у постоянной работы
     * @param rate          ставка признания в сутки
     * @param duties        обязанности
     * @param termEnd       срок; {@code null} — бессрочная
     * @return условия работы
     * @throws IllegalArgumentException если обязательное поле не указано
     */
    public static WorkTerms of(WorkKind kind, Long budget, Long monthlyBudget, Long rate,
                               String duties, Instant termEnd) {
        WorkKind actual = kind == null ? WorkKind.ONE_OFF : kind;
        String normalizedDuties =
                duties == null || duties.isBlank() ? null : duties.trim();
        if (actual == WorkKind.STANDING) {
            if (rate == null) {
                throw new IllegalArgumentException(
                        "постоянная работа без ставки внести нельзя: ставка больше нуля");
            }
            return new WorkTerms(actual, null, monthlyBudget, rate, normalizedDuties, termEnd);
        }
        return new WorkTerms(actual, budget, null, null, normalizedDuties, termEnd);
    }

    /**
     * Разовая работа ({@code BR-BUDGET-2}).
     *
     * @param budget потолок бюджета в рублях; {@code null} — работа без денег;
     *               иначе больше нуля
     * @return условия разовой работы
     */
    public static WorkTerms oneOff(Long budget) {
        return new WorkTerms(WorkKind.ONE_OFF, budget, null, null, null, null);
    }

    /**
     * Постоянная работа ({@code BR-WORK-1}, {@code BR-WORK-2}).
     *
     * @param rate    ставка признания в сутки; больше нуля
     * @param duties  обязанности; непустые
     * @param termEnd срок; {@code null} — бессрочная
     * @return условия постоянной работы без денежного бюджета
     */
    public static WorkTerms standing(long rate, String duties, Instant termEnd) {
        return new WorkTerms(WorkKind.STANDING, null, null, rate, duties, termEnd);
    }

    /**
     * Постоянная работа с денежным бюджетом на месяц ({@code BR-BUDGET-13}).
     *
     * @param rate          ставка признания в сутки; больше нуля
     * @param monthlyBudget денежный бюджет на месяц; больше нуля
     * @param duties        обязанности; непустые
     * @param termEnd       срок; {@code null} — бессрочная
     * @return условия постоянной работы с деньгами
     */
    public static WorkTerms standing(long rate, long monthlyBudget, String duties,
                                     Instant termEnd) {
        return new WorkTerms(WorkKind.STANDING, null, monthlyBudget, rate, duties, termEnd);
    }

    /**
     * Ноль — это отсутствие суммы, а не сумма. Пустое значение и ноль в деньгах
     * означали бы одно и то же, и клиент снова показал бы «0 ₽» там, где денег
     * нет ({@code BR-BUDGET-12}).
     */
    private static void requireOptionalPositive(Long amount, String field) {
        if (amount != null && amount <= 0) {
            throw new IllegalArgumentException(field + " должен быть больше нуля");
        }
    }
}
