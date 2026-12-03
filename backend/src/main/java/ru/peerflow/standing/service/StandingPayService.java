package ru.peerflow.standing.service;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.community.domain.User;
import ru.peerflow.config.PeerflowThresholds;
import ru.peerflow.recognition.domain.RecognitionGift;
import ru.peerflow.recognition.domain.RecognitionSubject;
import ru.peerflow.recognition.domain.RecognitionSubjectKind;
import ru.peerflow.recognition.repo.RecognitionGiftRepository;
import ru.peerflow.reputation.domain.ReputationEntry;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.standing.domain.StandingComplaint;
import ru.peerflow.standing.domain.StandingPeriod;
import ru.peerflow.standing.domain.StandingShare;
import ru.peerflow.standing.domain.StandingSplit;
import ru.peerflow.standing.repo.StandingComplaintRepository;
import ru.peerflow.standing.repo.StandingPeriodRepository;
import ru.peerflow.task.domain.Task;

/**
 * Оплата постоянной работы потоком ({@code BR-WORK-4}, {@code BR-WORK-8}).
 *
 * <p>Оплата считается при чтении, как закрытие голосования и мандат: период
 * оплачивается не таймером, а в момент, когда кто-то открыл карточку или
 * список ({@code design.md}, решение 5). Иначе человек, вернувшийся через две
 * недели, увидел бы ноль вместо начисленного.
 *
 * <p>Начисление — не отдельный источник репутации, а перевод признания от
 * каждого подписчика держателю за конкретные сутки. Из него рождается строка
 * репутации по {@code BR-REP-1}, и нового основания роста репутации не
 * появляется.
 *
 * <p>Почему перевод не проверяется на остаток запаса: подписка оплачивается из
 * дневного пополнения ({@code BR-WORK-8}), а остаток — это то, что осталось
 * после неё. Проверять его ещё раз значило бы требовать двойной оплаты
 * ({@code design.md}, решение 5).
 *
 * <p>Ограничение нормой считается по суткам, а не по работе: у члена может быть
 * несколько подписок, и сумма их долей за одни сутки не должна превышать норму.
 * Поэтому перед переводом читается уже уплаченное этим человеком за эти сутки.
 * Найденный излишек — недобор, он показывается, но подписку не снимает
 * ({@code BR-WORK-3}).
 *
 * <p>Идемпотентность держится на схеме: уникальность
 * {@code (subject_id, period_start, from_member_id)} не даёт оплатить одни
 * сутки дважды, даже если два одновременных чтения попытаются это сделать.
 */
@Service
@RequiredArgsConstructor
public class StandingPayService {

    private final StandingPeriodRepository periodRepository;
    private final StandingComplaintRepository complaintRepository;
    private final RecognitionGiftRepository giftRepository;
    private final ReputationEntryRepository reputationRepository;
    private final StandingSubscriptionService subscriptionService;
    private final PeerflowThresholds thresholds;

    /**
     * Начисляет оплату за прошедшие подтверждённые периоды ({@code BR-WORK-4}).
     *
     * <p>Оплачиваются только закончившиеся сутки: текущие ещё идут, и платить
     * за них заранее значило бы платить за работу, которую держатель может не
     * продолжить. Держателя нет — платить некому, и подписки не списываются
     * ({@code BR-WORK-5}).
     *
     * @param task работа
     * @param now  момент чтения
     */
    @Transactional
    public void settle(Task task, Instant now) {
        Objects.requireNonNull(task, "работа обязательна");
        Objects.requireNonNull(now, "момент обязателен");
        if (!task.isStanding()) {
            return;
        }
        Long rate = task.rate();
        if (rate == null || rate <= 0) {
            return;
        }
        List<StandingPeriod> periods = periodRepository.findAllForTask(task);
        if (periods.isEmpty()) {
            return;
        }

        StandingSplit split = subscriptionService.splitOf(task);
        if (split.shares().isEmpty()) {
            // BR-WORK-4: подписчиков нет — платить нечего, недобор равен
            // ставке, и он виден в карточке. Строк в журнале не появляется.
            return;
        }
        Map<UUID, User> subscribers = subscriptionService.subscribersOf(task);
        Set<PaidPeriod> alreadyPaid = paidOf(task);
        List<StandingComplaint> complaints = complaintRepository.findAllForTask(task);
        RecognitionSubject subject =
                new RecognitionSubject(RecognitionSubjectKind.TASK, task.getId());
        long norm = thresholds.recognitionDailyNorm();

        for (StandingPeriod period : periods) {
            if (!period.isOver(now)) {
                continue;
            }
            if (suspended(period, complaints, now)) {
                continue;
            }
            for (StandingShare share : split.shares()) {
                if (alreadyPaid.contains(
                        new PaidPeriod(period.getPeriodStart(), share.memberId()))) {
                    continue;
                }
                User subscriber = subscribers.get(share.memberId());
                if (subscriber == null) {
                    continue;
                }
                // BR-WORK-3: доля ограничена остатком нормы за эти сутки, а не
                // только ставкой. Сумма подписок человека не выше нормы, и
                // лишнее показывается недобором, а не списывается в минус.
                long spentToday = giftRepository.sumPaidByFromAndPeriod(
                        share.memberId(), period.getPeriodStart());
                long paid = share.limitedTo(Math.max(0, norm - spentToday)).paid();
                if (paid <= 0) {
                    continue;
                }
                RecognitionGift gift = giftRepository.save(RecognitionGift.forPeriod(
                        subscriber, period.getHolder(), subject, paid,
                        period.getPeriodStart(), now));
                reputationRepository.save(
                        ReputationEntry.forRecognition(period.getHolder(), gift, now));
                alreadyPaid.add(new PaidPeriod(period.getPeriodStart(), share.memberId()));
            }
        }
    }

    /**
     * Сколько работа выплатила за закончившиеся периоды ({@code BR-WORK-4}).
     *
     * @param task работа
     * @return сумма начисленного
     */
    @Transactional(readOnly = true)
    public long paidTotal(Task task) {
        return giftRepository.findAllForPeriods(task.getId()).stream()
                .mapToLong(RecognitionGift::getPoints)
                .sum();
    }

    /**
     * Недобор работы за период ({@code BR-WORK-4}).
     *
     * <p>Недобор — не «долг держателю», а честная картина: столько ставки не
     * покрыто подписками или не помещается в норму подписчиков. Показывать его
     * обязательно, иначе «работа стоит 100» и фактическая выплата расходятся
     * без объяснения.
     *
     * @param task работа
     * @return недобор за период
     */
    @Transactional(readOnly = true)
    public long shortfallOf(Task task) {
        return subscriptionService.splitOf(task).shortfall();
    }

    /**
     * Какие переводы уже сделаны: пары «сутки + подписчик».
     */
    private Set<PaidPeriod> paidOf(Task task) {
        Set<PaidPeriod> paid = new HashSet<>();
        for (RecognitionGift gift : giftRepository.findAllForPeriods(task.getId())) {
            paid.add(new PaidPeriod(gift.getPeriodStart(), gift.getFrom().getId()));
        }
        return paid;
    }

    /**
     * Приостановлена ли оплата за этот период ({@code BR-WORK-6},
     * {@code BR-VOTE-17}).
     *
     * <p>Открытая претензия приостанавливает оплату до решения. Доказанная
     * (то есть прекратившая работу) не оплачивает приостановленные периоды
     * никогда. Недоказанная — не мешает: периоды оплачиваются после решения
     * ({@code BR-WORK-6}).
     */
    private boolean suspended(StandingPeriod period, List<StandingComplaint> complaints,
                              Instant now) {
        for (StandingComplaint complaint : complaints) {
            Instant windowEnd = complaint.isOpen() ? now : complaint.getResolvedAt();
            boolean freezes = complaint.isOpen() || complaint.isTerminated();
            if (freezes && overlaps(period, complaint.getOpenedAt(), windowEnd)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Пересекаются ли сутки с окном разбора претензии.
     *
     * <p>Полуинтервал: период, начавшийся ровно в момент решения, уже не
     * приостановлен — решение действует вперёд, а не задним числом.
     */
    private boolean overlaps(StandingPeriod period, Instant from, Instant to) {
        if (from == null || to == null) {
            return false;
        }
        return period.getPeriodStart().isBefore(to) && period.getPeriodEnd().isAfter(from);
    }

    /** Сутки и подписчик — ключ идемпотентности перевода. */
    private record PaidPeriod(Instant periodStart, UUID memberId) {
    }
}
