import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeLegitimacyBoard, makeProposal, makeStandingTask, makeTask } from '../../test/fakes';
import { LegitimacySection } from './LegitimacySection';

/**
 * Легитимность (`BR-LEGIT-2`, `BR-LEGIT-5`, `BR-LEADER-3`, `BR-LEADER-10`):
 * шкала рисуется по присланным числам, передача доверия меняет состояние по
 * ответу сервера, цена кандидата не уходит без числа. Порога удержания больше
 * нет — мандат кончается обгоном или нулевой поддержкой.
 */
describe('легитимность', () => {
  const proposal = makeProposal({ id: 'p1', budget: 10_000 });
  const task = makeTask({ id: 't1', ceiling: 10_000 });

  it('показывает шкалу поддержки числами сервера', async () => {
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            proposalId: 'p1',
            taskId: 't1',
            leader: {
              memberId: 'u2',
              displayName: 'Борис',
              hasAvatar: false,
              support: 4,
              initialSupport: 6,
              taskBudget: 9_000,
              startedAt: '2026-11-01T10:00:00Z',
              active: true,
              endReason: null,
            },
          }),
        ),
      },
    });

    expect(await screen.findByLabelText('Поддержка лидера 4 из 6')).toBeInTheDocument();
    // Порога удержания нет: подпись говорит про обгон, а не про «не меньше N».
    expect(screen.getByText(/обошёл более поддержанный кандидат/)).toBeInTheDocument();
    expect(screen.queryByText(/не меньше 5/)).not.toBeInTheDocument();
  });

  it('лидера нет — задача ждёт кандидата и остаётся в работе', async () => {
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1', leader: null }),
        ),
      },
    });

    expect(await screen.findByText(/Лидер ещё не выбран/)).toBeInTheDocument();
    expect(screen.getByText(/остаётся в работе/)).toBeInTheDocument();
  });

  it('в доске кандидатов нет репутации — только поддержка (BR-REP-3)', async () => {
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            proposalId: 'p1',
            taskId: 't1',
            candidates: [
              {
                memberId: 'u2',
                displayName: 'Борис',
                hasAvatar: false,
                support: 3,
                price: 8_000,
                me: false,
              },
            ],
          }),
        ),
      },
    });

    expect(await screen.findByText('поддержка 3')).toBeInTheDocument();
    // Показанного рядом с поддержкой числа репутации нет: иначе «показано —
    // значит участвует» вернуло бы двусмысленность, из-за которой требование
    // и переписывалось.
    expect(screen.queryByText(/репутация/)).not.toBeInTheDocument();
  });

  it('пустая цена и ноль подписаны по-разному (BR-BUDGET-9, BR-BUDGET-12)', async () => {
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            proposalId: 'p1',
            taskId: 't1',
            candidates: [
              {
                memberId: 'u2',
                displayName: 'Борис',
                hasAvatar: false,
                support: 3,
                price: null,
                me: false,
              },
              {
                memberId: 'u3',
                displayName: 'Вера',
                hasAvatar: false,
                support: 2,
                price: 0,
                me: false,
              },
            ],
          }),
        ),
      },
    });

    expect(await screen.findByText('цена не названа')).toBeInTheDocument();
    expect(screen.getByText('бесплатно')).toBeInTheDocument();
  });

  it('на предложении доверие передаётся по предложению', async () => {
    const delegate = vi.fn().mockResolvedValue(
      makeLegitimacyBoard({
        myDelegation: 'u2',
        candidates: [
          {
            memberId: 'u2',
            displayName: 'Борис',
            hasAvatar: false,
            support: 3,
            price: 8_000,
            me: false,
          },
        ],
      }),
    );
    renderScreen(<LegitimacySection subject={{ kind: 'proposal', proposal }} />, {
      api: {
        legitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            candidates: [
              {
                memberId: 'u2',
                displayName: 'Борис',
                hasAvatar: false,
                support: 2,
                price: 8_000,
                me: false,
              },
            ],
          }),
        ),
        delegate,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Передать доверие' }));

    await waitFor(() => expect(delegate).toHaveBeenCalledWith('p1', 'u2'));
    expect(await screen.findByRole('button', { name: 'Вернуть доверие' })).toBeInTheDocument();
  });

  it('на задаче доверие передаётся по задаче', async () => {
    const delegateToTask = vi.fn().mockResolvedValue(
      makeLegitimacyBoard({
        proposalId: 'p1',
        taskId: 't1',
        myDelegation: 'u2',
        candidates: [
          {
            memberId: 'u2',
            displayName: 'Борис',
            hasAvatar: false,
            support: 3,
            price: 8_000,
            me: false,
          },
        ],
      }),
    );
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            proposalId: 'p1',
            taskId: 't1',
            candidates: [
              {
                memberId: 'u2',
                displayName: 'Борис',
                hasAvatar: false,
                support: 2,
                price: 8_000,
                me: false,
              },
            ],
          }),
        ),
        delegateToTask,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Передать доверие' }));

    await waitFor(() => expect(delegateToTask).toHaveBeenCalledWith('t1', 'u2'));
  });

  it('возврат доверия доступен только тому, кто его передал', async () => {
    const revokeTaskLegitimacy = vi.fn().mockResolvedValue(
      makeLegitimacyBoard({
        proposalId: 'p1',
        taskId: 't1',
        candidates: [
          {
            memberId: 'u2',
            displayName: 'Борис',
            hasAvatar: false,
            support: 2,
            price: 8_000,
            me: false,
          },
        ],
      }),
    );
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            proposalId: 'p1',
            taskId: 't1',
            myDelegation: 'u2',
            candidates: [
              {
                memberId: 'u2',
                displayName: 'Борис',
                hasAvatar: false,
                support: 2,
                price: 8_000,
                me: false,
              },
            ],
          }),
        ),
        revokeTaskLegitimacy,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Вернуть доверие' }));

    await waitFor(() => expect(revokeTaskLegitimacy).toHaveBeenCalledWith('t1'));
    expect(await screen.findByRole('button', { name: 'Передать доверие' })).toBeEnabled();
  });

  /**
   * `BR-BUDGET-12`: пустая цена — «согласен с потолком», ноль — «бесплатно».
   * Оба состояния допустимы и различимы, поэтому пустая форма уходит как
   * `null`, а не отбрасывается и не превращается в ноль.
   */
  it('выдвижение без цены — согласен с потолком', async () => {
    const nominateForTask = vi
      .fn()
      .mockResolvedValue(makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1' }));
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1' }),
        ),
        nominateForTask,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Выдвинуться' }));

    await waitFor(() => expect(nominateForTask).toHaveBeenCalledWith('t1', null));
  });

  it('выдвижение с ценой ноль уходит как ноль, а не как пусто (BR-BUDGET-12)', async () => {
    const nominateForTask = vi
      .fn()
      .mockResolvedValue(makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1' }));
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1' }),
        ),
        nominateForTask,
      },
    });

    await userEvent.type(await screen.findByLabelText(/Выдвинуться с ценой/), '0');
    await userEvent.click(screen.getByRole('button', { name: 'Выдвинуться' }));

    await waitFor(() => expect(nominateForTask).toHaveBeenCalledWith('t1', 0));
  });

  it('цена уходит на сервер вместе с задачей', async () => {
    const nominateForTask = vi
      .fn()
      .mockResolvedValue(makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1' }));
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1' }),
        ),
        nominateForTask,
      },
    });

    await userEvent.type(await screen.findByLabelText(/Выдвинуться с ценой/), '7000');
    await userEvent.click(screen.getByRole('button', { name: 'Выдвинуться' }));

    await waitFor(() => expect(nominateForTask).toHaveBeenCalledWith('t1', 7000));
  });

  it('своему кандидату кнопки передачи доверия нет (BR-LEGIT-5)', async () => {
    renderScreen(<LegitimacySection subject={{ kind: 'task', task }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            proposalId: 'p1',
            taskId: 't1',
            candidates: [
              {
                memberId: 'u1',
                displayName: 'Анна',
                hasAvatar: false,
                support: 2,
                price: 8_000,
                me: true,
              },
            ],
          }),
        ),
      },
    });

    expect(await screen.findByText('поддержка 2')).toBeInTheDocument();
    // Себе доверие передать нельзя — это состояние, а не действие: кнопки нет
    // вовсе, а не «недоступна» (`BR-LEGIT-5`).
    expect(screen.queryByRole('button', { name: 'Передать доверие' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Вернуть доверие' })).not.toBeInTheDocument();
    expect(screen.getByText('ваша поддержка у вас')).toBeInTheDocument();
  });

  it('постоянная работа выдвигается без цены (BR-LEADER-1, BR-BUDGET-11)', async () => {
    const nominateForTask = vi
      .fn()
      .mockResolvedValue(makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1' }));
    const standingTask = makeStandingTask({ id: 't1', leaderId: null, leaderName: null });

    renderScreen(<LegitimacySection subject={{ kind: 'task', task: standingTask }} />, {
      api: {
        taskLegitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1', leader: null }),
        ),
        nominateForTask,
      },
    });

    // Поля цены у постоянной работы нет: стоимость — ставка в сутки.
    expect(await screen.findByRole('button', { name: 'Выдвинуться' })).toBeInTheDocument();
    expect(screen.queryByLabelText(/Выдвинуться с ценой/)).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Выдвинуться' }));

    await waitFor(() => expect(nominateForTask).toHaveBeenCalledWith('t1', null));
  });

  it('закрытая задача не показывает выдвижение и доверие (BR-TASK-5)', async () => {
    const taskLegitimacy = vi.fn();
    renderScreen(
      <LegitimacySection
        subject={{ kind: 'task', task: makeTask({ id: 't1', stage: 'CLOSED' }) }}
      />,
      { api: { taskLegitimacy } },
    );

    await waitFor(() => expect(taskLegitimacy).not.toHaveBeenCalled());
    expect(screen.queryByRole('heading', { name: 'Легитимность' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Выдвинуться' })).not.toBeInTheDocument();
  });

  it('решённое предложение тоже не показывает блок (BR-LIFE-2)', async () => {
    const legitimacy = vi.fn();
    renderScreen(
      <LegitimacySection
        subject={{
          kind: 'proposal',
          proposal: makeProposal({ id: 'p1', stage: 'ACCEPTED' }),
        }}
      />,
      { api: { legitimacy } },
    );

    await waitFor(() => expect(legitimacy).not.toHaveBeenCalled());
    expect(screen.queryByRole('heading', { name: 'Легитимность' })).not.toBeInTheDocument();
  });
});
