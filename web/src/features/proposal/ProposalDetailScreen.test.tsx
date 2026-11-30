import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeLegitimacyBoard, makeProposal, makeThread } from '../../test/fakes';
import { ProposalDetailScreen } from './ProposalDetailScreen';

/**
 * Карточка предложения (`BR-VOTE-4`, `BR-VOTE-13`, `BR-REL-1`): голос и
 * метка меняются по ответу сервера, а не по локальному счётчику.
 */
function renderDetail(overrides: Parameters<typeof makeProposal>[0] = {}, api = {}) {
  return renderScreen(<ProposalDetailScreen />, {
    route: '/proposals/p1',
    path: '/proposals/:proposalId',
    api: {
      proposal: vi.fn().mockResolvedValue(makeProposal({ id: 'p1', ...overrides })),
      thread: vi.fn().mockResolvedValue(makeThread()),
      legitimacy: vi.fn().mockResolvedValue(makeLegitimacyBoard()),
      ...api,
    },
  });
}

describe('карточка предложения', () => {
  it('показывает голос и итог числами сервера', async () => {
    renderDetail({ votesFor: 2, votesAgainst: 1 });

    expect(await screen.findByRole('heading', { name: 'Аренда помещения для лекции' })).toBeInTheDocument();
    expect(screen.getByText(/делаем 2 · не делаем 1/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Делаем' })).toBeInTheDocument();
  });

  it('голос меняется по ответу сервера', async () => {
    const voteProposal = vi
      .fn()
      .mockResolvedValue(makeProposal({ id: 'p1', votesFor: 3, myVote: { inFavor: true, castAt: '2026-11-01T10:00:00Z' } }));
    renderDetail({}, { voteProposal });

    await userEvent.click(await screen.findByRole('button', { name: 'Делаем' }));

    await waitFor(() => expect(voteProposal).toHaveBeenCalledWith('p1', true));
    expect(await screen.findByText(/делаем 3/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Делаем' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('смена метки «по делу» приходит с сервера', async () => {
    const markProposal = vi
      .fn()
      .mockResolvedValue(makeProposal({ id: 'p1', up: 4, myMark: 'UP' }));
    renderDetail({}, { markProposal });

    await userEvent.click(await screen.findByRole('button', { name: 'По делу: 3' }));

    await waitFor(() => expect(markProposal).toHaveBeenCalledWith('p1', 'UP'));
    expect(await screen.findByRole('button', { name: 'По делу: 4' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
  });

  it('закрытое голосование показывает итог вместо кнопок', async () => {
    renderDetail({ stage: 'IN_WORK', votingClosed: true, votingStatus: 'Делаем' });

    expect(await screen.findByText('Делаем')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Не делаем' })).not.toBeInTheDocument();
  });

  it('у задачи в работе есть вход в отчёт и закрытие', async () => {
    renderDetail({ stage: 'IN_WORK' });

    expect(await screen.findByRole('link', { name: 'Отчёт лидера' })).toHaveAttribute(
      'href',
      '/proposals/p1/report',
    );
    expect(screen.getByRole('link', { name: 'Закрытие задачи' })).toHaveAttribute(
      'href',
      '/proposals/p1/closure',
    );
  });
});
