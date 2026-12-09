package ru.peerflow.proposal.web.dto;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import ru.peerflow.proposal.domain.WorkKind;

/**
 * Новое предложение ({@code BR-LIFE-1}, {@code BR-WORK-1}, {@code BR-WORK-2}).
 *
 * <p>Вид работы выбирает автор. У разовой работы потолок бюджета необязателен:
 * без него работа просто бесплатна ({@code BR-BUDGET-2}, {@code BR-LIFE-1}). У
 * постоянной работы обязательны ставка в сутки и обязанности, а потолок не
 * требуется вовсе ({@code BR-BUDGET-11}); денежный бюджет на месяц она MAY
 * иметь ({@code BR-BUDGET-13}). Поэтому {@code budget}, {@code monthlyBudget} и
 * {@code rate} оба nullable: «не указано» — не молчаливый ноль, и какое из
 * полей обязательно, решает вид работы.
 *
 * <p>Проверки размера и положительности живут здесь, а согласованность
 * вида и стоимости — в {@link ru.peerflow.proposal.domain.WorkTerms}: одна и та
 * же связка уже записана в схеме ({@code ck_proposal_work}), и дублировать её
 * двумя разными формулировками в DTO и домене значило бы дать им разойтись.
 *
 * @param kind          вид работы; {@code null} — разовая (прежнее поведение)
 * @param title         тема
 * @param description   описание: что и зачем делаем
 * @param budget        потолок бюджета в рублях — только у разовой работы;
 *                      {@code null} — работы без денег
 * @param monthlyBudget денежный бюджет на месяц — только у постоянной работы;
 *                      {@code null} — денег нет
 * @param rate          ставка признания в сутки — только у постоянной работы
 * @param duties        обязанности — только у постоянной работы
 * @param termEnd       срок постоянной работы; {@code null} — бессрочная
 * @param polls         совещательные опросы описания ({@code BR-POLL-2});
 *                      {@code null} или пусто — опросов нет
 */
public record CreateProposalRequest(

        WorkKind kind,

        @NotBlank(message = "тема обязательна")
        @Size(max = 200, message = "тема не длиннее 200 символов")
        String title,

        @NotBlank(message = "описание обязательно")
        @Size(max = 40000, message = "описание не длиннее 40000 символов")
        String description,

        @Positive(message = "бюджет должен быть больше нуля")
        Long budget,

        @Positive(message = "месячный бюджет должен быть больше нуля")
        Long monthlyBudget,

        @Positive(message = "ставка должна быть больше нуля")
        Long rate,

        @Size(max = 10000, message = "обязанности не длиннее 10000 символов")
        String duties,

        Instant termEnd,

        java.util.List<@jakarta.validation.Valid CreatePollRequest> polls
) {

    /**
     * Разовая работа с потолком — прежний вход ({@code BR-BUDGET-2}).
     *
     * <p>Короткая запись для самого частого случая: вид работы не указан, значит
     * разовая. Отдельный конструктор, а не значение по умолчанию в JSON: у
     * постоянной работы обязательны ставка и обязанности, и молчаливое
     * «разовая» скрывало бы пропущенный вид там, где он важен.
     *
     * @param title       тема
     * @param description описание
     * @param budget      потолок бюджета в рублях; {@code null} — без денег
     */
    public CreateProposalRequest(String title, String description, Long budget) {
        this(WorkKind.ONE_OFF, title, description, budget, null, null, null, null, null);
    }

    /**
     * Постоянная работа ({@code BR-WORK-1}, {@code BR-WORK-2}).
     *
     * @param title       тема
     * @param description описание
     * @param rate        ставка признания в сутки
     * @param duties      обязанности
     * @param termEnd     срок; {@code null} — бессрочная
     */
    public CreateProposalRequest(String title, String description, Long rate,
                                 String duties, Instant termEnd) {
        this(WorkKind.STANDING, title, description, null, null, rate, duties, termEnd, null);
    }

    /**
     * Постоянная работа с денежным бюджетом на месяц ({@code BR-BUDGET-13}).
     *
     * @param title         тема
     * @param description   описание
     * @param monthlyBudget денежный бюджет на месяц
     * @param rate          ставка признания в сутки
     * @param duties        обязанности
     * @param termEnd       срок; {@code null} — бессрочная
     */
    public CreateProposalRequest(String title, String description, Long monthlyBudget,
                                 Long rate, String duties, Instant termEnd) {
        this(WorkKind.STANDING, title, description, null, monthlyBudget, rate, duties,
                termEnd, null);
    }
}
