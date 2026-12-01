import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeJoinRequest } from '../../test/fakes';
import { JoinScreen } from './JoinScreen';

/**
 * Своя заявка (`BR-JOIN-4`, `BR-WEB-7`): три состояния одного экрана и
 * повторная подача после отказа.
 */
describe('заявка на вступление', () => {
  it('без заявки показывает форму и не отправляет пустое «о себе»', async () => {
    const submitJoinRequest = vi.fn();
    renderScreen(<JoinScreen />, {
      token: null,
      profile: { ...testApplicant },
      api: { myJoinRequest: vi.fn().mockResolvedValue(null), submitJoinRequest },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Подать заявку' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Расскажите о себе');
    expect(submitJoinRequest).not.toHaveBeenCalled();
  });

  it('показывает прогресс ожидающей заявки вместо формы', async () => {
    renderScreen(<JoinScreen />, {
      token: null,
      profile: { ...testApplicant },
      api: {
        myJoinRequest: vi
          .fn()
          .mockResolvedValue(makeJoinRequest({ status: 'PENDING', accepts: 2, required: 4 })),
      },
    });

    expect(await screen.findByText('На рассмотрении')).toBeInTheDocument();
    expect(screen.getByText(/За приём: 2 из 4/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Подать заявку' })).not.toBeInTheDocument();
  });

  it('принятая заявка отличается от ожидающей', async () => {
    renderScreen(<JoinScreen />, {
      token: null,
      profile: { ...testApplicant },
      api: { myJoinRequest: vi.fn().mockResolvedValue(makeJoinRequest({ status: 'ACCEPTED' })) },
    });

    expect(await screen.findByText('Принята')).toBeInTheDocument();
    expect(screen.queryByText('На рассмотрении')).not.toBeInTheDocument();
  });

  it('после отказа форму можно подать заново', async () => {
    const submitJoinRequest = vi.fn().mockResolvedValue(makeJoinRequest());
    renderScreen(<JoinScreen />, {
      token: null,
      profile: { ...testApplicant },
      api: {
        myJoinRequest: vi
          .fn()
          .mockResolvedValueOnce(makeJoinRequest({ status: 'REJECTED', decidedAt: '2026-11-02T10:00:00Z' }))
          .mockResolvedValue(makeJoinRequest({ status: 'PENDING' })),
        submitJoinRequest,
      },
    });

    expect(await screen.findByText(/Предыдущую заявку отклонили/)).toBeInTheDocument();

    await userEvent.type(screen.getByLabelText('О себе'), 'Расскажу заново');
    await userEvent.click(screen.getByRole('button', { name: 'Подать заявку' }));

    expect(submitJoinRequest).toHaveBeenCalledOnce();
    expect(await screen.findByText('На рассмотрении')).toBeInTheDocument();
  });
});

const testApplicant = {
  id: 'u9',
  login: 'guest',
  displayName: 'Гость',
  about: null,
  avatarPath: null,
  hasAvatar: false,
  member: false,
  communityId: 'c1',
} as const;
