import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeList, makeProposal } from '../../test/fakes';
import { ProposalListScreen } from './ProposalListScreen';

/**
 * Список предложений (`BR-RANK-4`–`BR-RANK-6`, `BR-WEB-5`): секции и порядок
 * берутся из ответа сервера, переключатель меняет только запрос.
 */
describe('список предложений', () => {
  it('показывает две секции в присланном порядке, не пересортируя сама', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue(
          makeList({
            inWork: [makeProposal({ id: 'w1', title: 'Задача в работе', stage: 'IN_WORK' })],
            discussing: [
              makeProposal({ id: 'd2', title: 'Второе по списку', createdAt: '2026-11-02T10:00:00Z' }),
              makeProposal({ id: 'd1', title: 'Первое по списку', createdAt: '2026-11-01T10:00:00Z' }),
            ],
          }),
        ),
      },
    });

    expect(await screen.findByRole('heading', { name: /В работе/ })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /На обсуждении/ })).toBeInTheDocument();

    const titles = screen
      .getAllByRole('link')
      .map((link) => link.textContent ?? '')
      .filter((text) => text.includes('по списку'));
    // Порядок тот же, что прислал сервер: «Второе» раньше «Первого».
    expect(titles[0]).toContain('Второе по списку');
    expect(titles[1]).toContain('Первое по списку');
  });

  it('переключатель сортировки запрашивает сервер с новым параметром', async () => {
    const proposals = vi.fn().mockResolvedValue(makeList());
    renderScreen(<ProposalListScreen />, { api: { proposals } });

    await screen.findByRole('heading', { name: /На обсуждении/ });
    await userEvent.click(screen.getByRole('button', { name: 'По бюджету' }));

    await waitFor(() => expect(proposals).toHaveBeenCalledWith('budget'));
  });

  it('ставит заголовок «Ждёт оценки» перед неоценённым блоком', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue(
          makeList({
            discussing: [
              makeProposal({ id: 'new1', title: 'Неоценённое', waitingForReview: true }),
              makeProposal({ id: 'old1', title: 'Оценённое', waitingForReview: false }),
            ],
          }),
        ),
      },
    });

    expect(await screen.findByText('Ждёт оценки')).toBeInTheDocument();
    expect(screen.getAllByText('Ждёт оценки')).toHaveLength(1);
  });

  it('своё предложение помечено, метки недоступны', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue(
          makeList({
            discussing: [makeProposal({ id: 'mine', title: 'Моё', canMark: false })],
          }),
        ),
      },
    });

    const up = await screen.findByRole('button', { name: 'По делу: 3' });
    expect(up).toBeDisabled();
  });

  it('ошибка загрузки не оставляет пустой экран', async () => {
    renderScreen(<ProposalListScreen />, {
      api: { proposals: vi.fn().mockRejectedValue(new Error('сеть')) },
    });

    expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось загрузить предложения');
  });
});
