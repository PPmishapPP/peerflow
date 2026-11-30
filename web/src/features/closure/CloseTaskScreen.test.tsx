import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeClosure } from '../../test/fakes';
import { CloseTaskScreen } from './CloseTaskScreen';

/**
 * Закрытие задачи (`BR-LIFE-8`, `BR-LIFE-9`, `BR-VOTE-5`, `BR-REP-1`):
 * запуск доступен только лидеру, голос меняет счётчики, переход
 * легитимности в репутацию показывает сервер.
 */
describe('закрытие задачи', () => {
  it('лидер видит кнопку запуска, остальные — пояснение', async () => {
    const { unmount } = renderScreen(<CloseTaskScreen />, {
      route: '/proposals/p1/closure',
      path: '/proposals/:proposalId/closure',
      profile: { ...leaderProfile },
      api: { closure: vi.fn().mockResolvedValue(makeClosure({ leaderId: 'u1' })) },
    });

    expect(await screen.findByRole('button', { name: 'Запустить закрытие' })).toBeInTheDocument();
    unmount();

    renderScreen(<CloseTaskScreen />, {
      route: '/proposals/p1/closure',
      path: '/proposals/:proposalId/closure',
      profile: { ...otherMemberProfile },
      api: { closure: vi.fn().mockResolvedValue(makeClosure({ leaderId: 'u2' })) },
    });

    expect(await screen.findByText(/запуск закрытия доступен только лидеру/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Запустить закрытие' })).not.toBeInTheDocument();
  });

  it('запуск отправляет запрос и показывает открытое голосование', async () => {
    const openClosure = vi.fn().mockResolvedValue(
      makeClosure({
        open: true,
        deadline: '2026-11-10T10:00:00Z',
        votesFor: 0,
        votesAgainst: 0,
        leaderId: 'u1',
      }),
    );
    renderScreen(<CloseTaskScreen />, {
      route: '/proposals/p1/closure',
      path: '/proposals/:proposalId/closure',
      profile: { ...leaderProfile },
      api: {
        closure: vi
          .fn()
          .mockResolvedValueOnce(makeClosure({ leaderId: 'u1' }))
          .mockResolvedValue(
            makeClosure({ open: true, deadline: '2026-11-10T10:00:00Z', leaderId: 'u1' }),
          ),
        openClosure,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Запустить закрытие' }));

    await waitFor(() => expect(openClosure).toHaveBeenCalledWith('p1'));
    expect(await screen.findByRole('button', { name: 'Выполнено' })).toBeInTheDocument();
  });

  it('голос «не выполнено» уходит и меняет счётчики по ответу сервера', async () => {
    const voteClosure = vi.fn().mockResolvedValue(
      makeClosure({
        open: true,
        votesFor: 1,
        votesAgainst: 2,
        leaderId: 'u1',
        myVote: { completed: false, castAt: '2026-11-05T10:00:00Z' },
      }),
    );
    renderScreen(<CloseTaskScreen />, {
      route: '/proposals/p1/closure',
      path: '/proposals/:proposalId/closure',
      profile: { ...leaderProfile },
      api: {
        closure: vi
          .fn()
          .mockResolvedValueOnce(makeClosure({ open: true, votesFor: 1, votesAgainst: 1, leaderId: 'u1' }))
          .mockResolvedValue(
            makeClosure({ open: true, votesFor: 1, votesAgainst: 2, leaderId: 'u1' }),
          ),
        voteClosure,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Не выполнено' }));

    await waitFor(() => expect(voteClosure).toHaveBeenCalledWith('p1', false));
    expect(await screen.findByText(/выполнено 1 · не выполнено 2/)).toBeInTheDocument();
  });

  it('закрытая задача показывает переход легитимности в репутацию', async () => {
    renderScreen(<CloseTaskScreen />, {
      route: '/proposals/p1/closure',
      path: '/proposals/:proposalId/closure',
      profile: { ...leaderProfile },
      api: {
        closure: vi.fn().mockResolvedValue(
          makeClosure({
            stage: 'CLOSED',
            open: false,
            status: 'Задача закрыта',
            reputationAwarded: 7,
            leaderId: 'u2',
          }),
        ),
      },
    });

    expect(await screen.findByText(/получил репутацию: 7/)).toBeInTheDocument();
    expect(screen.getByText('Задача закрыта')).toBeInTheDocument();
  });
});

const leaderProfile = {
  id: 'u1',
  login: 'anna',
  displayName: 'Анна',
  about: null,
  avatarPath: null,
  member: true,
  communityId: 'c1',
} as const;

const otherMemberProfile = { ...leaderProfile, id: 'u5', login: 'vera', displayName: 'Вера' };
