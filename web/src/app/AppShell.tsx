import { useQuery } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { useSession } from '../shared/session/SessionProvider';
import { Avatar, Button } from '../shared/ui/components';
import { useAvatarUrl } from '../shared/ui/useAvatarUrl';
import { Navigation } from './Navigation';
import type { NavItem } from './Navigation';

/**
 * Оболочка приложения: шапка, навигация и место под экран (`BR-WEB-2`).
 *
 * <p>Счётчик заявок живёт в оболочке, а не в экране: он нужен отметке в двух
 * вариантах навигации и не должен зависеть от того, открыт ли список заявок.
 */
export function AppShell({ children }: { children: ReactNode }) {
  const { state, api, signOut } = useSession();
  const location = useLocation();

  const profile = state.status === 'authenticated' ? state.profile : null;
  const isMember = profile?.member === true;

  const pending = useQuery({
    queryKey: ['join-requests', 'pending'],
    queryFn: () => api.pendingJoinRequests(),
    enabled: isMember,
    staleTime: 30_000,
  });

  // Фото в шапке — то же, что в профиле: без файла остаются инициалы (`BR-WEB-12`).
  const avatarSrc = useAvatarUrl(profile?.id, profile?.hasAvatar ?? false, profile?.avatarPath);

  if (!profile) {
    return null;
  }

  const items: NavItem[] = [
    // «Задачи» первыми: раздел отвечает на «что в работе» (`BR-RANK-5`).
    { to: '/tasks', label: 'Задачи', icon: '≡' },
    { to: '/proposals', label: 'Предложения', icon: '✎' },
    ...(isMember
      ? [{ to: '/join-requests', label: 'Заявки', icon: '＋', badge: pending.data?.length }]
      : [{ to: '/join', label: 'Вступление', icon: '＋' }]),
    // BR-WEB-13: четвёртый пункт наравне с прочими; в нижней панели и в
    // боковой колонке показывается один и тот же набор.
    { to: '/members', label: 'Члены', icon: '☺' },
    { to: '/profile', label: 'Профиль', icon: '◎' },
  ];

  return (
    <div className="app-shell">
      <header className="app-header">
        <Link to="/tasks" className="app-brand">
          PeerFlow
        </Link>
        {location.pathname !== '/tasks' && (
          <span className="muted small" aria-hidden="true">
            сообщество
          </span>
        )}
        <div className="app-header-actions">
          <Link to="/profile" className="row small" aria-label="Открыть профиль">
            <Avatar name={profile.displayName} src={avatarSrc} size="sm" />
            <span className="visually-hidden">{profile.displayName}</span>
          </Link>
          <Button variant="ghost" small onClick={signOut}>
            Выйти
          </Button>
        </div>
      </header>
      <div className="app-body">
        <Navigation items={items} className="app-sidebar" />
        <main className="app-main" id="main">
          {children}
        </main>
      </div>
      <Navigation items={items} className="app-bottom-nav" />
    </div>
  );
}
