import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeList, makeProposal, makeTask } from '../../test/fakes';
import { ProposalListScreen } from './ProposalListScreen';

/**
 * Список двумя разделами (`BR-RANK-4`–`BR-RANK-6`, `BR-WEB-8`, `BR-WEB-5`):
 * состав и порядок приходят с сервера, у каждого раздела своя сортировка, и
 * выбор одного не сбрасывает другой.
 */
describe('список сообщества', () => {
  it('показывает задачи и предложения двумя разделами в присланном порядке', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue(
          makeList({
            tasks: [
              makeTask({ id: 't1', title: 'Задача первая' }),
              makeTask({ id: 't2', title: 'Задача вторая' }),
            ],
            proposals: [
              makeProposal({ id: 'd2', title: 'Второе по списку' }),
              makeProposal({ id: 'd1', title: 'Первое по списку' }),
            ],
          }),
        ),
      },
    });

    expect(await screen.findByRole('heading', { name: /Задачи/ })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /Предложения/ })).toBeInTheDocument();

    const titles = screen
      .getAllByRole('link')
      .map((link) => link.textContent ?? '');
    expect(titles.findIndex((text) => text.includes('Задача первая'))).toBeLessThan(
      titles.findIndex((text) => text.includes('Задача вторая')),
    );
    // Порядок тот же, что прислал сервер: «Второе» раньше «Первого».
    expect(titles.findIndex((text) => text.includes('Второе по списку'))).toBeLessThan(
      titles.findIndex((text) => text.includes('Первое по списку')),
    );
  });

  it('у каждого раздела своя сортировка, и выбор одного не сбрасывает другой', async () => {
    const proposals = vi.fn().mockResolvedValue(makeList());
    renderScreen(<ProposalListScreen />, { api: { proposals } });

    // Разделы пересобираются при смене запроса, поэтому ссылку на них берём
    // заново после каждого ответа сервера.
    const section = (name: RegExp) =>
      screen.getByRole('heading', { name }).closest('section')!;

    await screen.findByRole('heading', { name: /Задачи/ });

    await userEvent.click(within(section(/Предложения/)).getByRole('button', { name: 'По бюджету' }));
    await waitFor(() => expect(proposals).toHaveBeenLastCalledWith('budget', 'price'));

    await userEvent.click(within(section(/Задачи/)).getByRole('button', { name: 'Новые' }));
    await waitFor(() => expect(proposals).toHaveBeenLastCalledWith('budget', 'new'));

    // Сортировка предложений осталась «по бюджету», хотя задачи уже «новые».
    expect(
      within(section(/Предложения/)).getByRole('button', { name: 'По бюджету' }),
    ).toHaveAttribute('aria-pressed', 'true');
  });

  it('в разделе задач нет меток и значимости предложения', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue(
          makeList({
            tasks: [makeTask({ id: 't1', title: 'Работа' })],
            proposals: [makeProposal({ id: 'p1', title: 'Идея', up: 7, down: 2 })],
          }),
        ),
      },
    });

    const taskSection = (await screen.findByRole('heading', { name: /Задачи/ })).closest(
      'section',
    )!;
    expect(within(taskSection).queryByRole('button', { name: /По делу/ })).not.toBeInTheDocument();
    // Метки предложения живут только в своём разделе.
    expect(await screen.findByRole('button', { name: 'По делу: 7' })).toBeInTheDocument();
  });

  it('задача без лидера подписана, а не выглядит ошибкой', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi
          .fn()
          .mockResolvedValue(
            makeList({ tasks: [makeTask({ taskBudget: null, leaderName: null, leaderId: null })] }),
          ),
      },
    });

    expect(await screen.findByText('лидера нет')).toBeInTheDocument();
    expect(screen.getByText(/ждёт поддержанного кандидата/)).toBeInTheDocument();
  });

  it('ставит заголовок «Ждёт оценки» перед неоценённым блоком предложений', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue(
          makeList({
            proposals: [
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
        proposals: vi
          .fn()
          .mockResolvedValue(
            makeList({ proposals: [makeProposal({ id: 'mine', title: 'Моё', canMark: false })] }),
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

    expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось загрузить список');
  });
});
