package ru.peerflow.shared.mapper;

import org.mapstruct.MapperConfig;
import org.mapstruct.ReportingPolicy;

/**
 * Общие настройки всех MapStruct-мапперов проекта.
 *
 * <p>Маппер — это только перенос полей «сущность → плоский ответ». Правила
 * поведения живут в сущностях и сервисах, поэтому маппер не должен содержать
 * ни условий, ни арифметики: если ответ требует вычисления, его собирают
 * вручную в сервисе, и тогда видно, какое правило за ним стоит.
 *
 * <p>{@link ReportingPolicy#ERROR} на незаполненное поле ответа — намеренно
 * строгий: новое поле DTO не сможет молча приехать клиенту как {@code null}.
 * Ошибка сборки требует либо дописать маппинг, либо явно пометить поле
 * {@code @Mapping(target = ..., ignore = true)} — и тогда это осознанное
 * решение, а не забывчивость.
 */
@MapperConfig(
        componentModel = "spring",
        unmappedTargetPolicy = ReportingPolicy.ERROR,
        unmappedSourcePolicy = ReportingPolicy.IGNORE)
public interface BaseMapperConfig {
}
