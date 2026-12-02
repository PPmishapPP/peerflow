import { screen, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../test/render';
import { makeTask } from '../test/fakes';
import { Root } from './App';

/**
 * Оболочка (`BR-WEB-2`): раскладка переключается стилями, а набор пунктов —
 * нет. Поэтому проверяется то, что видно в дереве: одни и те же разделы
 * стоят и в нижней панели (телефон), и в боковой колонке (ПК), у каждого есть
 * доступное имя, а текущий помечен `aria-current`.
 */
describe('адаптивная оболочка', () => {
  it('одни и те же пункты есть в обоих вариантах навигации', async () => {
    renderScreen(<Root />, {
      api: {
        tasks: vi.fn().mockResolvedValue([]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
      },
    });

    await screen.findByRole('heading', { name: 'Задачи' });

    const navs = screen.getAllByRole('navigation', { name: 'Разделы сообщества' });
    expect(navs).toHaveLength(2);

    for (const nav of navs) {
      expect(within(nav).getByRole('link', { name: /Задачи/ })).toBeInTheDocument();
      expect(within(nav).getByRole('link', { name: /Предложения/ })).toBeInTheDocument();
      expect(within(nav).getByRole('link', { name: /Заявки/ })).toBeInTheDocument();
      expect(within(nav).getByRole('link', { name: /Члены/ })).toBeInTheDocument();
      expect(within(nav).getByRole('link', { name: /Профиль/ })).toBeInTheDocument();
    }
  });

  it('пункт «Члены» ведёт в раздел состава сообщества (BR-WEB-13)', async () => {
    renderScreen(<Root />, {
      api: {
        tasks: vi.fn().mockResolvedValue([]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
        members: vi.fn().mockResolvedValue([]),
      },
      route: '/members',
    });

    expect(await screen.findByRole('heading', { name: 'Члены' })).toBeInTheDocument();

    const navs = screen.getAllByRole('navigation', { name: 'Разделы сообщества' });
    for (const nav of navs) {
      expect(within(nav).getByRole('link', { name: /Члены/ })).toHaveAttribute(
        'aria-current',
        'page',
      );
    }
  });

  it('текущий раздел помечен `aria-current`', async () => {
    renderScreen(<Root />, {
      api: {
        tasks: vi.fn().mockResolvedValue([makeTask()]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
      },
    });

    await screen.findByRole('heading', { name: 'Задачи' });
    const link = screen.getAllByRole('link', { name: /Задачи/ })[0]!;
    expect(link).toHaveAttribute('aria-current', 'page');
  });

  it('счётчик заявок подписан числом, а не только точкой', async () => {
    renderScreen(<Root />, {
      api: {
        tasks: vi.fn().mockResolvedValue([]),
        pendingJoinRequests: vi.fn().mockResolvedValue([{ id: 'j1' }, { id: 'j2' }]),
      },
    });

    await screen.findByRole('heading', { name: 'Задачи' });
    expect(await screen.findAllByLabelText('2 заявки ждут решения')).toHaveLength(2);
  });

  it('в оболочке есть шапка с выходом на любой странице', async () => {
    renderScreen(<Root />, {
      route: '/profile',
      api: {
        tasks: vi.fn().mockResolvedValue([]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
        myOverview: vi.fn().mockResolvedValue({
          profile: { id: 'u1', login: 'anna', displayName: 'Анна', about: null, avatarPath: null, hasAvatar: false, member: true, communityId: 'c1' },
          reputation: 0,
          delegations: [],
          openVotes: [],
          leaderTasks: [],
          executingSubtasks: [],
        }),
      },
    });

    expect(await screen.findByRole('button', { name: 'Выйти' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'PeerFlow' })).toBeInTheDocument();
  });
});
