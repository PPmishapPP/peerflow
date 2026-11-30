import { NavLink } from 'react-router-dom';
import { plural } from '../shared/format';

/**
 * Навигация по разделам (`BR-WEB-2`).
 *
 * <p>Одни и те же пункты показаны и в нижней панели на телефоне, и в боковой
 * колонке на ПК — раскладка меняется, набор действий нет. Текущий раздел
 * помечается `aria-current`, поэтому он виден и с клавиатуры, и диктору.
 * Число на отметке дублируется словами: одна цифра без подписи диктору
 * ничего не говорит.
 */

export interface NavItem {
  to: string;
  label: string;
  icon: string;
  end?: boolean;
  badge?: number;
}

export function Navigation({ items, className }: { items: NavItem[]; className: string }) {
  return (
    <nav className={className} aria-label="Разделы сообщества">
      {items.map((item) => (
        <NavLink
          key={`${item.to}-${item.label}`}
          to={item.to}
          end={item.end}
          className="nav-item"
        >
          <span className="nav-icon" aria-hidden="true">
            {item.icon}
          </span>
          <span>{item.label}</span>
          {item.badge != null && item.badge > 0 && (
            <span className="nav-badge" aria-label={`${item.badge} ${plural(item.badge, 'заявка ждёт', 'заявки ждут', 'заявок ждут')} решения`}>
              {item.badge}
            </span>
          )}
        </NavLink>
      ))}
    </nav>
  );
}
