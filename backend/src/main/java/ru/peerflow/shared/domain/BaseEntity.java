package ru.peerflow.shared.domain;

import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.MappedSuperclass;

import org.hibernate.proxy.HibernateProxy;

/**
 * Общая часть всех сущностей проекта: идентичность и правила сравнения.
 *
 * <p>Раньше {@code equals}/{@code hashCode} копировались в каждую из 22
 * сущностей — 28 одинаковых строк, которые не несли бизнес-смысла и
 * расходились при правках. Теперь правило живёт в одном месте, а сущности
 * только объявляют, что у них есть идентификатор.
 *
 * <p>Сравнение намеренно <b>не</b> идёт по полям:
 * <ul>
 *   <li>по бизнес-ключу нельзя — он меняется (профиль правят, статус
 *       переходит);</li>
 *   <li>по {@code id} правильно, но {@code id} появляется только после
 *       {@code flush}. Две ещё не сохранённые сущности равны только если это
 *       один и тот же объект в памяти.</li>
 * </ul>
 *
 * <p>{@code HibernateProxy} разворачивается до фактического класса: ленивая
 * ссылка на {@code User} — подкласс, созданный Hibernate, и без этой проверки
 * {@code proxy.equals(entity)} всегда возвращал бы {@code false}. Это же
 * требование делает {@code @MappedSuperclass} безопасным: схема БД не
 * меняется, Hibernate не создаёт для класса таблицу.
 */
@MappedSuperclass
public abstract class BaseEntity {

    /**
     * Идентификатор сущности. Тип у всех сущностей один — {@link UUID},
     * генерируемый приложением ({@code GenerationType.UUID}).
     *
     * @return идентификатор или {@code null}, пока сущность не сохранена
     */
    public abstract UUID getId();

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (other == null) {
            return false;
        }
        if (effectiveClass(this) != effectiveClass(other)) {
            return false;
        }
        return getId() != null && Objects.equals(getId(), ((BaseEntity) other).getId());
    }

    @Override
    public final int hashCode() {
        return effectiveClass(this).hashCode();
    }

    /**
     * Фактический класс сущности: для ленивой ссылки — класс, который она
     * подменяет, иначе — собственный класс объекта.
     */
    private static Class<?> effectiveClass(Object candidate) {
        return candidate instanceof HibernateProxy proxy
                ? proxy.getHibernateLazyInitializer().getPersistentClass()
                : candidate.getClass();
    }
}
