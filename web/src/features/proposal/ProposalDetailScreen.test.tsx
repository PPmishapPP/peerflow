import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeLegitimacyBoard, makeProposal, makeThread } from '../../test/fakes';
import { ProposalDetailScreen } from './ProposalDetailScreen';

/**
 * Карточка предложения (`BR-VOTE-4`, `BR-VOTE-13`, `BR-REL-1`, `BR-LIFE-2`,
 * `BR-TASK-2`): голос и метка меняются по ответу сервера, а после решения
 * предложение открывается только для чтения и ведёт в задачу.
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

    expect(
      await screen.findByRole('heading', { name: 'Аренда помещения для лекции' }),
    ).toBeInTheDocument();
    expect(screen.getByText(/делаем 2 · не делаем 1/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Делаем' })).toBeInTheDocument();
  });

  it('голос меняется по ответу сервера', async () => {
    const voteProposal = vi.fn().mockResolvedValue(
      makeProposal({
        id: 'p1',
        votesFor: 3,
        myVote: { inFavor: true, castAt: '2026-11-01T10:00:00Z' },
      }),
    );
    renderDetail({}, { voteProposal });

    await userEvent.click(await screen.findByRole('button', { name: 'Делаем' }));

    await waitFor(() => expect(voteProposal).toHaveBeenCalledWith('p1', true));
    expect(await screen.findByText(/делаем 3/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Делаем' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('смена метки «по делу» приходит с сервера', async () => {
    const markProposal = vi.fn().mockResolvedValue(makeProposal({ id: 'p1', up: 4, myMark: 'UP' }));
    renderDetail({}, { markProposal });

    await userEvent.click(await screen.findByRole('button', { name: 'По делу: 3' }));

    await waitFor(() => expect(markProposal).toHaveBeenCalledWith('p1', 'UP'));
    expect(await screen.findByRole('button', { name: 'По делу: 4' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
  });

  it('принятое предложение только читается и ведёт в задачу', async () => {
    renderDetail({ stage: 'ACCEPTED', votingClosed: true, votingStatus: 'Делаем', taskId: 't1' });

    expect(await screen.findByText('Делаем')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Не делаем' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Перейти к задаче' })).toHaveAttribute(
      'href',
      '/tasks/t1',
    );
    expect(screen.getByText(/Работа ведётся в задаче/)).toBeInTheDocument();
  });

  it('у решённого предложения нет бейджа «Ждёт оценки» (BR-RANK-6)', async () => {
    // `waitingForReview` — признак очереди значимости, а решённое предложение
    // из неё вышло: оценивать его больше незачем.
    renderDetail({
      stage: 'ACCEPTED',
      votingClosed: true,
      votingStatus: 'Делаем',
      waitingForReview: true,
    });

    expect(await screen.findByText('Делаем')).toBeInTheDocument();
    expect(screen.queryByText('Ждёт оценки')).not.toBeInTheDocument();
  });

  it('у постоянной работы вместо потолка — ставка (BR-WORK-2)', async () => {
    renderDetail({ kind: 'STANDING', budget: null, rate: 100, stage: 'ACCEPTED', votingClosed: true });

    expect(await screen.findByText('100 ₽ в сутки')).toBeInTheDocument();
    expect(screen.queryByText(/потолок/)).not.toBeInTheDocument();
  });

  it('у постоянной работы виден месячный бюджет (BR-BUDGET-13)', async () => {
    renderDetail({
      kind: 'STANDING',
      budget: null,
      monthlyBudget: 50_000,
      rate: 100,
      stage: 'ACCEPTED',
      votingClosed: true,
    });

    expect(await screen.findByText(/50\s000.*в месяц/)).toBeInTheDocument();
  });

  it('предложение без денег не показывает «0 ₽ потолок» (BR-BUDGET-12)', async () => {
    renderDetail({ budget: null });

    expect(
      await screen.findByRole('heading', { name: 'Аренда помещения для лекции' }),
    ).toBeInTheDocument();
    expect(screen.queryByText(/потолок/)).not.toBeInTheDocument();
    expect(screen.queryByText(/0\s₽/)).not.toBeInTheDocument();
  });

  it('отклонённое предложение читается, но задачи не предлагает', async () => {
    renderDetail({ stage: 'REJECTED', votingClosed: true, votingStatus: 'Решение: не делаем' });

    expect(await screen.findByText('Решение: не делаем')).toBeInTheDocument();
    expect(screen.getByText('Отклонено')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Перейти к задаче' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Делаем' })).not.toBeInTheDocument();
  });

  it('на обсуждении легитимность и голосование доступны', async () => {
    renderDetail({ stage: 'DISCUSSION' });

    expect(await screen.findByRole('heading', { name: 'Легитимность' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Делаем' })).toBeEnabled();
  });

  it('после решения обсуждение закрыто, но читается', async () => {
    renderDetail(
      { stage: 'ACCEPTED', votingClosed: true },
      {
        thread: vi.fn().mockResolvedValue(
          makeThread([
            {
              id: 'm1',
              authorId: 'u2',
              authorName: 'Борис',
              authorHasAvatar: false,
              body: 'Зал уже искали',
              createdAt: '2026-11-01T10:00:00Z',
              up: 1,
              down: 0,
              relevance: 1,
              waitingForReview: false,
              myMark: null,
              canMark: false,
              depth: 1,
              canReply: false,
              replies: [],
            },
          ]),
        ),
      },
    );

    expect(await screen.findByText('Зал уже искали')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Написать' })).not.toBeInTheDocument();
    expect(screen.getByText(/обсуждение открыто только для чтения/)).toBeInTheDocument();
  });
});
