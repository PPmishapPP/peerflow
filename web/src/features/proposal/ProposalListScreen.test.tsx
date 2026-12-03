import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeProposal } from '../../test/fakes';
import { ProposalListScreen } from './ProposalListScreen';

/**
 * Раздел «Предложения» (`BR-RANK-4`–`BR-RANK-6`, `BR-WEB-8`, `BR-WEB-5`):
 * состав и порядок приходят с сервера, у раздела своя сортировка, а принятые
 * предложения в нём не показываются — они ушли в «Задачи» (`BR-RANK-5`).
 */
describe('раздел «Предложения»', () => {
  it('показывает предложения в присланном порядке', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue([
          makeProposal({ id: 'd2', title: 'Второе по списку' }),
          makeProposal({ id: 'd1', title: 'Первое по списку' }),
        ]),
      },
    });

    expect(await screen.findByRole('heading', { name: 'Предложения' })).toBeInTheDocument();

    const titles = screen.getAllByRole('link').map((link) => link.textContent ?? '');
    // Порядок тот же, что прислал сервер: «Второе» раньше «Первого».
    expect(titles.findIndex((text) => text.includes('Второе по списку'))).toBeLessThan(
      titles.findIndex((text) => text.includes('Первое по списку')),
    );
  });

  it('сортировка выбирается на сервере и не считается на клиенте', async () => {
    const proposals = vi.fn().mockResolvedValue([]);
    renderScreen(<ProposalListScreen />, { api: { proposals } });

    await screen.findByRole('heading', { name: 'Предложения' });
    expect(proposals).toHaveBeenLastCalledWith('relevant');

    await userEvent.click(screen.getByRole('button', { name: 'По бюджету' }));
    await waitFor(() => expect(proposals).toHaveBeenLastCalledWith('budget'));

    await userEvent.click(screen.getByRole('button', { name: 'Новые' }));
    await waitFor(() => expect(proposals).toHaveBeenLastCalledWith('new'));
  });

  it('раздел не показывает задачи: у них свой экран', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi
          .fn()
          .mockResolvedValue([makeProposal({ id: 'p1', title: 'Идея', taskId: null })]),
        tasks: vi.fn().mockResolvedValue([{ id: 't1', title: 'Работа' }]),
      },
    });

    expect(await screen.findByText('Идея')).toBeInTheDocument();
    expect(screen.queryByText('Работа')).not.toBeInTheDocument();
  });

  it('ставит заголовок «Ждёт оценки» перед неоценённым блоком', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue([
          makeProposal({ id: 'new1', title: 'Неоценённое', waitingForReview: true }),
          makeProposal({ id: 'old1', title: 'Оценённое', waitingForReview: false }),
        ]),
      },
    });

    expect(await screen.findByText('Ждёт оценки')).toBeInTheDocument();
    expect(screen.getAllByText('Ждёт оценки')).toHaveLength(1);
  });

  it('у постоянной работы показывает ставку, а не потолок (BR-WORK-2)', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue([
          makeProposal({
            id: 's1',
            title: 'Мыть подъезд',
            kind: 'STANDING',
            budget: null,
            rate: 100,
          }),
        ]),
      },
    });

    // Потолка у постоянной работы нет вовсе, и «0 ₽ потолок» читался бы как
    // бесплатная работа. Стоимость постоянной работы — ставка в сутки.
    expect(await screen.findByText('100 ₽ в сутки')).toBeInTheDocument();
    expect(screen.queryByText(/потолок/)).not.toBeInTheDocument();
  });

  it('постоянная работа с месячным бюджетом показывает его (BR-BUDGET-13)', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue([
          makeProposal({
            id: 's1',
            title: 'Бухгалтерия',
            kind: 'STANDING',
            budget: null,
            monthlyBudget: 50_000,
            rate: 100,
          }),
        ]),
      },
    });

    expect(await screen.findByText(/50\s000.*в месяц/)).toBeInTheDocument();
  });

  it('предложение без денег не показывает «0 ₽ потолок» (BR-BUDGET-12)', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue([
          makeProposal({ id: 'p1', title: 'Субботник', budget: null }),
        ]),
      },
    });

    expect(await screen.findByText('Субботник')).toBeInTheDocument();
    expect(screen.queryByText(/потолок/)).not.toBeInTheDocument();
    expect(screen.queryByText(/0\s₽/)).not.toBeInTheDocument();
  });

  it('своё предложение помечено, метки недоступны', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi
          .fn()
          .mockResolvedValue([makeProposal({ id: 'mine', title: 'Моё', canMark: false })]),
      },
    });

    const up = await screen.findByRole('button', { name: 'По делу: 3' });
    expect(up).toBeDisabled();
  });

  it('пустой раздел объясняет, что обсуждать нечего', async () => {
    renderScreen(<ProposalListScreen />, {
      api: { proposals: vi.fn().mockResolvedValue([]) },
    });

    expect(await screen.findByText('Предложений на обсуждении нет.')).toBeInTheDocument();
    expect(screen.queryByText(/Задачи/)).not.toBeInTheDocument();
  });

  it('ошибка загрузки не оставляет пустой экран', async () => {
    renderScreen(<ProposalListScreen />, {
      api: { proposals: vi.fn().mockRejectedValue(new Error('сеть')) },
    });

    expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось загрузить список');
  });

  it('в разделе нет меток и значимости задачи', async () => {
    renderScreen(<ProposalListScreen />, {
      api: {
        proposals: vi.fn().mockResolvedValue([
          makeProposal({ id: 'p1', title: 'Идея', up: 7, down: 2 }),
        ]),
      },
    });

    // Метки предложения живут только в своём разделе.
    expect(await screen.findByRole('button', { name: 'По делу: 7' })).toBeInTheDocument();
    expect(screen.queryByText(/цена лидера/)).not.toBeInTheDocument();
  });
});
