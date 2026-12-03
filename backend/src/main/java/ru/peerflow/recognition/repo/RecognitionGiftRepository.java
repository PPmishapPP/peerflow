package ru.peerflow.recognition.repo;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.peerflow.recognition.domain.RecognitionGift;

/**
 * Журнал жестов признания ({@code BR-RECOG-3}, {@code BR-RECOG-4}).
 *
 * <p>Жест читается по получателю: провенанс отвечает «за что мне начислили».
 * По дающему считается потраченное — но не для показа суммы: запас
 * возобновляется по норме, а не по тратам.
 */
public interface RecognitionGiftRepository extends JpaRepository<RecognitionGift, UUID> {

    /**
     * Признания, полученные человеком, — сначала свежие ({@code BR-RECOG-4}).
     *
     * <p>Дающий читается сразу: витрина показывает «кто признал», и ленивая
     * подгрузка на каждую строку дала бы N+1 на самом видном месте профиля.
     *
     * @param memberId получатель
     * @return жесты в обратном порядке времени
     */
    @Query("""
            select gift
            from RecognitionGift gift
            join fetch gift.from
            where gift.to.id = :memberId
            order by gift.createdAt desc, gift.id desc
            """)
    List<RecognitionGift> findAllReceivedBy(UUID memberId);

    /**
     * Переводы по подписке за работу ({@code BR-WORK-4}).
     *
     * <p>Читаются с дающим: идемпотентность оплаты держится на паре
     * «подписчик + сутки», и без дающего проверить её нельзя. Период пустой у
     * разовых жестов, поэтому они сюда не попадают.
     *
     * @param subjectId работа
     * @return переводы с заполненным периодом
     */
    @Query("""
            select gift
            from RecognitionGift gift
            join fetch gift.from
            where gift.subjectId = :subjectId
              and gift.periodStart is not null
            """)
    List<RecognitionGift> findAllForPeriods(UUID subjectId);

    /**
     * Сколько признания человек уже перевёл за конкретные сутки
     * ({@code BR-WORK-3}).
     *
     * <p>Нужно, чтобы сумма подписок одного человека за сутки не превысила
     * норму: у члена может быть несколько подписок, и каждая считается
     * отдельно, а предел у них общий. Считаются все переводы за эти сутки, а не
     * только по одной работе: норма — на человека.
     *
     * @param memberId    подписчик
     * @param periodStart полночь UTC суток
     * @return уже переведённое за эти сутки
     */
    @Query("""
            select coalesce(sum(gift.points), 0)
            from RecognitionGift gift
            where gift.from.id = :memberId
              and gift.periodStart = :periodStart
            """)
    long sumPaidByFromAndPeriod(UUID memberId, java.time.Instant periodStart);
}
