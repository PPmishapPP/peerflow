import { screen, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../test/render';
import { makeList } from '../test/fakes';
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
        proposals: vi.fn().mockResolvedValue(makeList()),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
      },
    });

    await screen.findByRole('heading', { name: /Предложения/ });

    const navs = screen.getAllByRole('navigation', { name: 'Разделы сообщества' });
    expect(navs).toHaveLength(2);

    for (const nav of navs) {
      expect(within(nav).getByRole('link', { name: /Предложения/ })).toBeInTheDocument();
      expect(within(nav).getByRole('link', { name: /Заявки/ })).toBeInTheDocument();
      expect(within(nav).getByRole('link', { name: /Члены/ })).toBeInTheDocument();
      expect(within(nav).getByRole('link', { name: /Профиль/ })).toBeInTheDocument();
    }
  });

  it('пункт «Члены» ведёт в раздел состава сообщества (BR-WEB-13)', async () => {
    renderScreen(<Root />, {
      api: {
        proposals: vi.fn().mockResolvedValue(makeList()),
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
        proposals: vi.fn().mockResolvedValue(makeList()),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
      },
    });

    await screen.findByRole('heading', { name: /Предложения/ });
    const link = screen.getAllByRole('link', { name: /Предложения/ })[0]!;
    expect(link).toHaveAttribute('aria-current', 'page');
  });

  it('счётчик заявок подписан числом, а не только точкой', async () => {
    renderScreen(<Root />, {
      api: {
        proposals: vi.fn().mockResolvedValue(makeList()),
        pendingJoinRequests: vi.fn().mockResolvedValue([{ id: 'j1' }, { id: 'j2' }]),
      },
    });

    await screen.findByRole('heading', { name: /Предложения/ });
    expect(await screen.findAllByLabelText('2 заявки ждут решения')).toHaveLength(2);
  });

  it('в оболочке есть шапка с выходом на любой странице', async () => {
    renderScreen(<Root />, {
      route: '/profile',
      api: {
        proposals: vi.fn().mockResolvedValue(makeList()),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
        myLegitimacy: vi.fn().mockResolvedValue({ reputation: 0, delegations: [] }),
      },
    });

    expect(await screen.findByRole('button', { name: 'Выйти' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'PeerFlow' })).toBeInTheDocument();
  });
});
