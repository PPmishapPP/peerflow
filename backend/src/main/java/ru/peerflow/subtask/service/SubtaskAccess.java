package ru.peerflow.subtask.service;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import ru.peerflow.community.domain.User;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.service.NotLeaderException;
import ru.peerflow.subtask.domain.Subtask;
import ru.peerflow.task.domain.Task;

/**
 * Кто ведёт подзадачу ({@code BR-SUB-2}, {@code BR-SUB-3}, {@code BR-SUB-4},
 * {@code BR-SUB-5}).
 *
 * <p>Право писать отчёт, отвечать в комментариях, заявлять готовность и
 * подтверждать закрытие спрашивает не «лидер ли это», а «ведущий ли это».
 * Ведущий — исполнитель подзадачи <em>или</em> действующий лидер задачи
 * ({@code design.md}, решение 3). Один класс на это правило нужен потому, что
 * иначе «можно отчёт» и «можно ответ на комментарий» разъехались бы между
 * {@link ru.peerflow.report.service.ReportService} и
 * {@link ru.peerflow.report.domain.ReportComment}.
 *
 * <p>«Ведущий» — вычисляемое понятие, а не колонка: явный исполнитель
 * разошёлся бы с мандатом при смене лидера, а пустой исполнитель вообще
 * означает «следует за мандатом» ({@code BR-SUB-3}).
 */
@Service
@RequiredArgsConstructor
public class SubtaskAccess {

    private final LeaderMandateRepository mandateRepository;

    /**
     * Действующий лидер задачи.
     *
     * @param task задача
     * @return мандат, если задача кому-то поручена
     */
    public Optional<LeaderMandate> leaderOf(Task task) {
        return mandateRepository.findActive(task);
    }

    /**
     * Кто исполняет подзадачу прямо сейчас.
     *
     * <p>Пустой {@code executor_id} значит «тот, кто ведёт задачу»
     * ({@code BR-SUB-3}), поэтому ответ зависит от мандата, а не только от
     * строки подзадачи.
     *
     * @param subtask подзадача
     * @param leader  действующий мандат задачи; {@code null} — лидера нет
     * @return исполнитель; пусто — нет ни назначенного, ни лидера
     */
    public Optional<User> currentExecutor(Subtask subtask, LeaderMandate leader) {
        return subtask.executor().or(() ->
                Optional.ofNullable(leader).map(LeaderMandate::getLeader));
    }

    /**
     * Является ли человек исполнителем подзадачи.
     *
     * @param subtask подзадача
     * @param member  человек
     * @param leader  действующий мандат задачи; {@code null} — лидера нет
     * @return {@code true}, если он назначен явно или ведёт задачу без назначения
     */
    public boolean isExecutor(Subtask subtask, User member, LeaderMandate leader) {
        return currentExecutor(subtask, leader)
                .map(executor -> Objects.equals(executor.getId(), member.getId()))
                .orElse(false);
    }

    /**
     * Является ли человек действующим лидером задачи.
     *
     * @param member человек
     * @param leader действующий мандат задачи; {@code null} — лидера нет
     * @return {@code true}, если мандат его
     */
    public boolean isTaskLeader(User member, LeaderMandate leader) {
        return leader != null
                && Objects.equals(leader.getLeader().getId(), member.getId());
    }

    /**
     * Является ли человек ведущим подзадачи — исполнителем или лидером задачи.
     *
     * @param subtask подзадача
     * @param member  человек
     * @param leader  действующий мандат задачи; {@code null} — лидера нет
     * @return {@code true}, если он вправе отчитываться и отвечать
     */
    public boolean isLead(Subtask subtask, User member, LeaderMandate leader) {
        return isExecutor(subtask, member, leader) || isTaskLeader(member, leader);
    }

    /**
     * Проверяет, что человек ведёт подзадачу.
     *
     * @param subtask подзадача
     * @param member  человек
     * @param leader  действующий мандат задачи; {@code null} — лидера нет
     * @throws NotLeaderException если он ни исполнитель, ни лидер задачи
     */
    public void requireLead(Subtask subtask, User member, LeaderMandate leader) {
        if (!isLead(subtask, member, leader)) {
            throw new NotLeaderException(subtask.getTask().getId());
        }
    }

    /**
     * Проверяет, что человек — действующий лидер задачи.
     *
     * @param task   задача
     * @param member человек
     * @throws NotLeaderException если мандата у него нет
     */
    public void requireTaskLeader(Task task, User member) {
        LeaderMandate leader = leaderOf(task).orElse(null);
        if (!isTaskLeader(member, leader)) {
            throw new NotLeaderException(task.getId());
        }
    }

    /**
     * Является ли человек исполнителем — без заранее прочитанного мандата.
     *
     * <p>Нужно экрану подзадачи и списку: там мандат на задачу уже прочитан,
     * и переиспользовать его дешевле, чем спрашивать снова.
     *
     * @param subtask подзадача
     * @param member  человек
     * @return {@code true}, если он исполняет подзадачу
     */
    public boolean isExecutor(Subtask subtask, User member) {
        return isExecutor(subtask, member, leaderOf(subtask.getTask()).orElse(null));
    }

    /**
     * Является ли человек ведущим подзадачи — без заранее прочитанного мандата.
     *
     * @param subtask подзадача
     * @param member  человек
     * @return {@code true}, если он вправе отчитываться и отвечать
     */
    public boolean isLead(Subtask subtask, User member) {
        return isLead(subtask, member, leaderOf(subtask.getTask()).orElse(null));
    }

    /**
     * Проверяет, что действие делает исполнитель подзадачи.
     *
     * @param subtask подзадача
     * @param member  человек
     * @param leader  действующий мандат задачи; {@code null} — лидера нет
     * @throws NotLeaderException если он не исполнитель
     */
    public void requireExecutor(Subtask subtask, User member, LeaderMandate leader) {
        if (!isExecutor(subtask, member, leader)) {
            throw new NotLeaderException(subtask.getTask().getId());
        }
    }

    /**
     * Идентификатор исполнителя для ответа клиенту.
     *
     * @param subtask подзадача
     * @param leader  действующий мандат задачи; {@code null} — лидера нет
     * @return исполнитель; {@code null}, если некому исполнять
     */
    public UUID executorId(Subtask subtask, LeaderMandate leader) {
        return currentExecutor(subtask, leader).map(User::getId).orElse(null);
    }
}
