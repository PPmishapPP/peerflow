package ru.peerflow.report.web.mapper;

import java.util.UUID;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import ru.peerflow.report.domain.Attachment;
import ru.peerflow.report.domain.BudgetExpense;
import ru.peerflow.report.web.dto.AttachmentResponse;
import ru.peerflow.report.web.dto.BudgetExpenseResponse;
import ru.peerflow.shared.mapper.BaseMapperConfig;

/**
 * Плоские ответы отчётов: трата бюджета и вложение ({@code BR-BUDGET-4},
 * {@code BR-LIFE-7}).
 *
 * <p>Здесь только перенос полей. Ответы, где значение зависит от того, кто
 * смотрит ({@code canMark}, {@code myMark}, остаток бюджета), собираются в
 * {@link ru.peerflow.report.service.ReportService} вручную: за каждым таким
 * полем стоит правило, и оно должно быть видно в коде, а не в маппинге.
 */
@Mapper(config = BaseMapperConfig.class)
public interface ReportMapper {

    /** Префикс адреса скачивания вложения — контракт API, не правило домена. */
    String ATTACHMENT_URL_PREFIX = "/api/attachments/";

    /**
     * Вложение в том виде, в каком его видит клиент.
     *
     * <p>Путь на диске наружу не отдаётся: клиенту нужен адрес скачивания,
     * а не устройство хранилища сервера.
     *
     * @param attachment вложение
     * @return ответ для клиента
     */
    @Mapping(target = "authorId", source = "author.id")
    @Mapping(target = "authorName", source = "author.displayName")
    @Mapping(target = "url", expression = "java(downloadUrl(attachment.getId()))")
    AttachmentResponse toResponse(Attachment attachment);

    /**
     * Трата бюджета в том виде, в каком её видит клиент.
     *
     * @param expense запись журнала трат
     * @return ответ для клиента
     */
    @Mapping(target = "memberId", source = "member.id")
    @Mapping(target = "memberName", source = "member.displayName")
    @Mapping(target = "memberHasAvatar", expression = "java(expense.getMember().hasAvatar())")
    BudgetExpenseResponse toResponse(BudgetExpense expense);

    /**
     * Адрес скачивания вложения.
     *
     * @param attachmentId идентификатор вложения
     * @return путь внутри API
     */
    default String downloadUrl(UUID attachmentId) {
        return ATTACHMENT_URL_PREFIX + attachmentId;
    }
}
