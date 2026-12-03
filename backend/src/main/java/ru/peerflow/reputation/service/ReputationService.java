package ru.peerflow.reputation.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.community.domain.User;
import ru.peerflow.recognition.domain.RecognitionSubject;
import ru.peerflow.recognition.domain.RecognitionSubjectKind;
import ru.peerflow.recognition.web.dto.RecognitionSubjectResponse;
import ru.peerflow.recognition.web.dto.ReputationEntryResponse;
import ru.peerflow.reputation.domain.ReputationEntry;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.subtask.repo.SubtaskRepository;
import ru.peerflow.task.repo.TaskRepository;

/**
 * Чтение репутации для витрины ({@code BR-REP-1}, {@code BR-REP-2},
 * {@code BR-RECOG-4}).
 *
 * <p>Начисление живёт в признании
 * ({@link ru.peerflow.recognition.service.RecognitionService}), а здесь —
 * только чтение: сумма как сводка и записи как происхождение. Сумма и записи
 * считаются из одного журнала, поэтому разойтись не могут.
 *
 * <p>Набор сумм читается одним запросом: кандидатов у задачи может быть
 * несколько, и отдельный запрос на каждого — это N+1 на самом видном месте.
 */
@Service
@RequiredArgsConstructor
public class ReputationService {

    private final ReputationEntryRepository repository;
    private final TaskRepository taskRepository;
    private final SubtaskRepository subtaskRepository;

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
     * Репутация набора людей — одним запросом.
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
     * Записи репутации человека — сначала свежие ({@code BR-REP-2},
     * {@code BR-RECOG-4}).
     *
     * <p>Работа в записи названа заголовком: витрина показывает «за что
     * признали» так, чтобы по строке можно было перейти к работе. Заголовки
     * читаются по два запроса на весь список, а не по строке: записей у
     * активного члена может быть много.
     *
     * @param memberId аккаунт
     * @return записи с дающим, работой и основанием
     */
    @Transactional(readOnly = true)
    public List<ReputationEntryResponse> entriesOf(UUID memberId) {
        Objects.requireNonNull(memberId, "аккаунт обязателен");
        List<ReputationEntry> entries = repository.findAllForMember(memberId);
        if (entries.isEmpty()) {
            return List.of();
        }

        Titles titles = new Titles(entries);
        List<ReputationEntryResponse> responses = new ArrayList<>(entries.size());
        for (ReputationEntry entry : entries) {
            responses.add(response(entry, titles));
        }
        return responses;
    }

    private ReputationEntryResponse response(ReputationEntry entry, Titles titles) {
        User from = entry.getGift() == null ? null : entry.getGift().getFrom();
        RecognitionSubject subject = entry.subject();
        return new ReputationEntryResponse(
                entry.getId(),
                from == null ? null : from.getId(),
                from == null ? null : from.getDisplayName(),
                from != null && from.hasAvatar(),
                subject == null ? null : titles.describe(subject),
                entry.getPoints(),
                // BR-REP-1: основание — слово сервера, клиент его не выводит.
                entry.getReason() == ReputationEntry.Reason.RECOGNITION
                        ? "признание"
                        : "закрытие задачи",
                entry.getCreatedAt());
    }

    /**
     * Заголовки работ для записей одного человека.
     *
     * <p>Читаются один раз на вид и только для тех видов, что встретились: если
     * записей про подзадачи нет, запрос к подзадачам не выполняется.
     */
    private final class Titles {

        private final Map<UUID, String> taskTitles = new HashMap<>();
        private final Map<UUID, SubtaskTitle> subtaskTitles = new HashMap<>();

        private Titles(List<ReputationEntry> entries) {
            Set<UUID> tasks = new LinkedHashSet<>();
            Set<UUID> subtasks = new LinkedHashSet<>();
            for (ReputationEntry entry : entries) {
                RecognitionSubject subject = entry.subject();
                if (subject == null) {
                    continue;
                }
                switch (subject.kind()) {
                    case TASK -> tasks.add(subject.id());
                    case SUBTASK -> subtasks.add(subject.id());
                }
            }
            if (!tasks.isEmpty()) {
                for (Object[] row : taskRepository.titlesOf(tasks)) {
                    taskTitles.put((UUID) row[0], (String) row[1]);
                }
            }
            if (!subtasks.isEmpty()) {
                for (Object[] row : subtaskRepository.titlesOf(subtasks)) {
                    subtaskTitles.put((UUID) row[0],
                            new SubtaskTitle((String) row[1], (UUID) row[2]));
                }
            }
        }

        private RecognitionSubjectResponse describe(RecognitionSubject subject) {
            if (subject.kind() == RecognitionSubjectKind.SUBTASK) {
                SubtaskTitle found = subtaskTitles.get(subject.id());
                // Работа не удаляется (BR-SUB-10), поэтому подписи «недоступна»
                // в норме не бывает; она остаётся страховкой от битой ссылки.
                return new RecognitionSubjectResponse(
                        RecognitionSubjectKind.SUBTASK,
                        subject.id(),
                        found == null ? "работа недоступна" : found.title(),
                        found == null ? null : found.taskId());
            }
            Optional<String> title = Optional.ofNullable(taskTitles.get(subject.id()));
            return new RecognitionSubjectResponse(
                    RecognitionSubjectKind.TASK,
                    subject.id(),
                    title.orElse("работа недоступна"),
                    null);
        }
    }

    /** Заголовок подзадачи и задача, в которой она живёт. */
    private record SubtaskTitle(String title, UUID taskId) {
    }
}
