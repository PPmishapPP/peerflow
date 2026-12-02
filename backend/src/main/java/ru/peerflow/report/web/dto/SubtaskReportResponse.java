package ru.peerflow.report.web.dto;

import java.util.List;
import java.util.UUID;

/**
 * Отчёты подзадачи глазами клиента ({@code BR-SUB-4}).
 *
 * <p>Бюджета, трат и остатка здесь нет: у подзадачи их не бывает
 * ({@code BR-SUB-6}). Если человеку нужен бюджет, он открывает задачу —
 * карточка подзадачи ведёт туда же.
 *
 * <p>Порядок отчётов — по дате создания, как и у задачи
 * ({@code BR-REPORT-1}); клиент его не пересортировывает.
 *
 * @param subtaskId подзадача
 * @param taskId    корневая задача — чтобы клиент мог перейти к бюджету и
 *                  закрытию
 * @param reports   отчёты в порядке создания
 * @param canReport может ли текущий человек публиковать отчёт: исполнитель
 *                  подзадачи или действующий лидер задачи
 * @param frozen    заморожена ли ветка: задача закрыта, отчёты и комментарии
 *                  только читаются ({@code BR-SUB-9})
 */
public record SubtaskReportResponse(
        UUID subtaskId,
        UUID taskId,
        List<ReportEntry> reports,
        boolean canReport,
        boolean frozen
) {
}
