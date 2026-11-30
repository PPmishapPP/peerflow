package ru.peerflow.reputation.service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.community.domain.User;
import ru.peerflow.reputation.domain.ReputationEntry;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.task.domain.Task;

/**
 * Чтение репутации для витрины и тай-брейкера ({@code BR-REP-2},
 * {@code BR-REP-4}, {@code BR-OVER-8}).
 *
 * <p>Начисление живёт в закрытии задачи, а здесь — только чтение: репутация
 * обязана быть доступна раньше, чем появится первое закрытие
 * ({@code BR-REP-4} — второй тай-брейкер при выборе лидера).
 *
 * <p>Набор сумм читается одним запросом: кандидатов у задачи может быть
 * несколько, и отдельный запрос на каждого — это N+1 на самом видном месте.
 */
@Service
public class ReputationService {

    private final ReputationEntryRepository repository;

    public ReputationService(ReputationEntryRepository repository) {
        this.repository = repository;
    }

    /**
     * Репутация одного человека.
     *
     * @param memberId аккаунт
     * @return очки; {@code 0}, если начислений не было
     */
    @Transactional(readOnly = true)
    public long reputationOf(UUID memberId) {
        Objects.requireNonNull(memberId, "аккаунт обязателен");
        return repository.sumForMember(memberId);
    }

    /**
     * Репутация набора людей — одним запросом ({@code BR-REP-4}).
     *
     * @param memberIds аккаунты
     * @return суммы по аккаунтам; отсутствующие считаются нулём
     */
    @Transactional(readOnly = true)
    public Map<UUID, Long> reputationOf(List<UUID> memberIds) {
        if (memberIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> sums = new HashMap<>();
        for (Object[] row : repository.sumForMembers(memberIds)) {
            sums.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return sums;
    }

    /**
     * Начисляет лидеру репутацию за закрытую задачу ({@code BR-REP-1}).
     *
     * <p>Легитимность превращается в репутацию в момент закрытия: доверие,
     * которое сообщество оказало исполнителю, становится достижением. Поэтому
     * начисление делает закрытие, а не сам лидер, и сумма — это ровно то, что
     * у него осталось.
     *
     * <p>Повторное начисление за ту же задачу невозможно: уникальный индекс
     * {@code uk_reputation_ledger_task} в базе. Проверка в коде здесь не нужна —
     * гонка двух одновременных закрытий обошла бы её, а индекс нет.
     *
     * <p>Обойдённый лидер репутацию не получает ({@code BR-LEADER-11}): при
     * обгоне мандат завершается, и действующий лидер на момент закрытия — уже
     * другой человек. Здесь это не проверяется: сюда передают того, кто
     * действует сейчас.
     *
     * @param task   задача
     * @param leader кому начисляют
     * @param points сколько очков осталось легитимности; должно быть больше нуля
     * @param now    момент начисления
     * @return запись журнала
     */
    @Transactional
    public ReputationEntry awardForClosedTask(Task task, User leader,
                                              long points, Instant now) {
        return repository.save(
                ReputationEntry.forClosedTask(leader, task, points, now));
    }

    /**
     * Сколько репутации начислено за задачу ({@code BR-REP-1}).
     *
     * @param task задача
     * @return очки; {@code 0}, если задача ещё не закрыта
     */
    @Transactional(readOnly = true)
    public long awardedFor(Task task) {
        return repository.sumForTask(task);
    }
}
