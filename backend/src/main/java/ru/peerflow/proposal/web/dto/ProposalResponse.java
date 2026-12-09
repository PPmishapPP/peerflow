package ru.peerflow.proposal.web.dto;

import java.time.Instant;
import java.util.UUID;

import ru.peerflow.proposal.domain.ProposalStage;
import ru.peerflow.proposal.domain.WorkKind;
import ru.peerflow.relevance.domain.RelevanceMark;

/**
 * Предложение в том виде, в каком его видит клиент ({@code BR-RANK-4},
 * {@code BR-RANK-6}, {@code BR-VOTE-4}).
 *
 * <p>Почему отдаём посчитанные значения, а не сырые данные:
 * <ul>
 *   <li>{@code relevance}, {@code up}, {@code down} — метки «по делу» и их
 *       перевес ({@code BR-REL-2}); если бы клиент считал их сам, правило
 *       разъехалось бы между платформами;</li>
 *   <li>{@code waitingForReview} — признак блока «Ждёт оценки»; порядок уже
 *       задан сервером, клиенту остаётся нарисовать заголовок
 *       ({@code BR-REL-3});</li>
 *   <li>{@code votingDeadline} и {@code votingClosed} — срок голосования
 *       ({@code BR-VOTE-9}); клиенту нужен дедлайн, чтобы показать таймер, а
 *       не выдумывать его из даты внесения;</li>
 *   <li>{@code myVote} и {@code myMark} — выбор человека, чтобы кнопки были в
 *       правильном состоянии.</li>
 * </ul>
 *
 * <p>Бюджета задачи здесь нет: цена лидера принадлежит задаче
 * ({@code BR-TASK-1}), и то, что задача уже создана, видно по {@code taskId}.
 * Держать цену ещё и у предложения значило бы иметь два источника правды о
 * бюджете работы ({@code BR-BUDGET-3}).
 *
 * @param id             идентификатор
 * @param title          тема
 * @param description    описание
 * @param authorId       автор
 * @param authorName     имя автора
 * @param authorHasAvatar есть ли у автора фото ({@code BR-WEB-12})
 * @param budget         потолок бюджета разовой работы; {@code null} — работы
 *                       без денег ({@code BR-BUDGET-2}, {@code BR-BUDGET-11})
 * @param monthlyBudget  денежный бюджет постоянной работы на месяц;
 *                       {@code null} — денег нет ({@code BR-BUDGET-13})
 * @param kind           вид работы: разовая или постоянная ({@code BR-WORK-1})
 * @param rate           ставка признания в сутки ({@code BR-WORK-2});
 *                       {@code null} у разовой работы
 * @param duties         обязанности постоянной работы ({@code BR-WORK-1});
 *                       {@code null} у разовой
 * @param termEnd        срок постоянной работы ({@code BR-WORK-7});
 *                       {@code null} — бессрочная или разовая
 * @param stage          стадия предложения
 * @param votesFor       сколько голосов «делаем»
 * @param votesAgainst   сколько голосов «не делаем»
 * @param participants   число уникальных участников — справка, не метрика
 *                       порядка ({@code BR-RANK-6})
 * @param up             сколько меток «вверх»
 * @param down           сколько меток «вниз»
 * @param relevance      значимость: «вверх» минус «вниз» ({@code BR-REL-2})
 * @param waitingForReview ждёт ли оценки: меток нет и окно не истекло
 * @param myMark         метка текущего пользователя; {@code null} — не оценивал
 * @param canMark        может ли текущий пользователь поставить метку: своё
 *                       предложение оценивать нельзя ({@code BR-REL-1})
 * @param createdAt      когда внесено
 * @param decidedAt      когда принято решение; {@code null}, пока идёт обсуждение
 * @param votingDeadline когда голосование закроется по сроку ({@code BR-VOTE-9})
 * @param votingClosed   закрыто ли голосование на момент ответа
 * @param votingStatus   почему голосование закрыто или что ждём — текст для человека
 * @param taskId         задача, созданная решением «делаем» ({@code BR-TASK-1});
 *                       {@code null}, пока решения нет
 * @param myVote         голос текущего пользователя; {@code null} — не голосовал
 * @param images         изображения описания ({@code BR-FORMAT-3}); в строке
 *                       списка пусто — карточка списка описание не показывает
 * @param polls          совещательные опросы описания ({@code BR-POLL-4});
 *                       в строке списка пусто по той же причине
 */
public record ProposalResponse(
        UUID id,
        String title,
        String description,
        UUID authorId,
        String authorName,
        boolean authorHasAvatar,
        Long budget,
        Long monthlyBudget,
        WorkKind kind,
        Long rate,
        String duties,
        Instant termEnd,
        ProposalStage stage,
        long votesFor,
        long votesAgainst,
        long participants,
        long up,
        long down,
        long relevance,
        boolean waitingForReview,
        RelevanceMark myMark,
        boolean canMark,
        Instant createdAt,
        Instant decidedAt,
        Instant votingDeadline,
        boolean votingClosed,
        String votingStatus,
        UUID taskId,
        MyVote myVote,
        java.util.List<ProposalImageResponse> images,
        java.util.List<PollResponse> polls
) {

    /**
     * Предложение без данных оформления описания — для строки списка.
     *
     * <p>Список не рисует описание, поэтому изображения и опросы ему не нужны:
     * тянуть их на каждую строку значило бы тот самый N+1, от которого ушли в
     * запросе предложений.
     */
    public ProposalResponse(UUID id, String title, String description, UUID authorId,
                            String authorName, boolean authorHasAvatar, Long budget,
                            Long monthlyBudget, WorkKind kind, Long rate, String duties,
                            Instant termEnd, ProposalStage stage, long votesFor,
                            long votesAgainst, long participants, long up, long down,
                            long relevance, boolean waitingForReview, RelevanceMark myMark,
                            boolean canMark, Instant createdAt, Instant decidedAt,
                            Instant votingDeadline, boolean votingClosed, String votingStatus,
                            UUID taskId, MyVote myVote) {
        this(id, title, description, authorId, authorName, authorHasAvatar, budget,
                monthlyBudget, kind, rate, duties, termEnd, stage, votesFor, votesAgainst,
                participants, up, down, relevance, waitingForReview, myMark, canMark,
                createdAt, decidedAt, votingDeadline, votingClosed, votingStatus, taskId,
                myVote, java.util.List.of(), java.util.List.of());
    }
}
