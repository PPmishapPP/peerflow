import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeLegitimacyBoard, makeProposal } from '../../test/fakes';
import { LegitimacySection } from './LegitimacySection';

/**
 * Легитимность задачи (`BR-LEGIT-2`, `BR-LEGIT-5`, `BR-LEADER-3`): шкала
 * рисуется по присланным числам, передача доверия меняет состояние по ответу
 * сервера, цена кандидата не уходит без числа.
 */
describe('легитимность', () => {
  const proposal = makeProposal({ id: 'p1', budget: 10_000 });

  it('показывает шкалу удержания числами сервера', async () => {
    renderScreen(<LegitimacySection proposal={proposal} />, {
      api: {
        legitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            leader: {
              memberId: 'u2',
              displayName: 'Борис',
              support: 4,
              initialSupport: 6,
              requiredSupport: 5,
              taskBudget: 9_000,
              startedAt: '2026-11-01T10:00:00Z',
              active: true,
              endReason: null,
            },
          }),
        ),
      },
    });

    expect(
      await screen.findByLabelText('Поддержка лидера 4 из 6'),
    ).toBeInTheDocument();
    expect(screen.getByText(/для удержания мандата нужно не меньше 5/)).toBeInTheDocument();
  });

  it('передача доверия меняет состояние по ответу сервера', async () => {
    const delegate = vi
      .fn()
      .mockResolvedValue(
        makeLegitimacyBoard({
          myDelegation: 'u2',
          candidates: [
            {
              memberId: 'u2',
              displayName: 'Борис',
              support: 3,
              reputation: 2,
              price: 8_000,
              me: false,
            },
          ],
        }),
      );
    renderScreen(<LegitimacySection proposal={proposal} />, {
      api: {
        legitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            candidates: [
              {
                memberId: 'u2',
                displayName: 'Борис',
                support: 2,
                reputation: 2,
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

  it('возврат доверия доступен только тому, кто его передал', async () => {
    const revokeLegitimacy = vi.fn().mockResolvedValue(
      makeLegitimacyBoard({
        candidates: [
          {
            memberId: 'u2',
            displayName: 'Борис',
            support: 2,
            reputation: 2,
            price: 8_000,
            me: false,
          },
        ],
      }),
    );
    renderScreen(<LegitimacySection proposal={proposal} />, {
      api: {
        legitimacy: vi.fn().mockResolvedValue(
          makeLegitimacyBoard({
            myDelegation: 'u2',
            candidates: [
              {
                memberId: 'u2',
                displayName: 'Борис',
                support: 2,
                reputation: 2,
                price: 8_000,
                me: false,
              },
            ],
          }),
        ),
        revokeLegitimacy,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Вернуть доверие' }));

    await waitFor(() => expect(revokeLegitimacy).toHaveBeenCalledWith('p1'));
    expect(await screen.findByRole('button', { name: 'Передать доверие' })).toBeEnabled();
  });

  it('выдвижение без цены не уходит на сервер', async () => {
    const nominate = vi.fn();
    renderScreen(<LegitimacySection proposal={proposal} />, {
      api: { legitimacy: vi.fn().mockResolvedValue(makeLegitimacyBoard()), nominate },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Выдвинуться' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Назовите цену');
    expect(nominate).not.toHaveBeenCalled();
  });

  it('цена уходит на сервер вместе с задачей', async () => {
    const nominate = vi.fn().mockResolvedValue(makeLegitimacyBoard());
    renderScreen(<LegitimacySection proposal={proposal} />, {
      api: { legitimacy: vi.fn().mockResolvedValue(makeLegitimacyBoard()), nominate },
    });

    await userEvent.type(await screen.findByLabelText(/Выдвинуться с ценой/), '7000');
    await userEvent.click(screen.getByRole('button', { name: 'Выдвинуться' }));

    await waitFor(() => expect(nominate).toHaveBeenCalledWith('p1', 7000));
  });
});
