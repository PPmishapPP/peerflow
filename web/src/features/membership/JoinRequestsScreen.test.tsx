import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeJoinRequest } from '../../test/fakes';
import { ApiError } from '../../shared/api/client';
import { JoinRequestsScreen } from './JoinRequestsScreen';

/**
 * Очередь заявок (`BR-JOIN-5`, `BR-WEB-3`): прогресс берётся из ответа
 * сервера, повторный голос с экрана недоступен.
 */
describe('очередь заявок', () => {
  it('показывает прогресс до порога числами сервера', async () => {
    renderScreen(<JoinRequestsScreen />, {
      api: {
        pendingJoinRequests: vi
          .fn()
          .mockResolvedValue([makeJoinRequest({ accepts: 3, required: 5, votes: 4 })]),
      },
    });

    expect(await screen.findByText(/За приём: 3 из 5 нужных голосов/)).toBeInTheDocument();
    expect(screen.getByText(/всего голосов 4/)).toBeInTheDocument();
  });

  it('уже проголосовавшему показывает отметку вместо кнопок', async () => {
    renderScreen(<JoinRequestsScreen />, {
      api: {
        pendingJoinRequests: vi.fn().mockResolvedValue([makeJoinRequest({ votedByMe: true })]),
      },
    });

    expect(await screen.findByText('Вы уже голосовали')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Принять' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Отклонить' })).not.toBeInTheDocument();
  });

  it('голос «принять» уходит на сервер и обновляет очередь', async () => {
    const voteJoinRequest = vi.fn().mockResolvedValue(makeJoinRequest({ votedByMe: true }));
    renderScreen(<JoinRequestsScreen />, {
      api: {
        pendingJoinRequests: vi
          .fn()
          .mockResolvedValueOnce([makeJoinRequest()])
          .mockResolvedValue([makeJoinRequest({ votedByMe: true })]),
        voteJoinRequest,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Принять' }));

    await waitFor(() => expect(voteJoinRequest).toHaveBeenCalledWith('j1', true));
    expect(await screen.findByText('Вы уже голосовали')).toBeInTheDocument();
  });

  it('отказ сервера на голос виден текстом', async () => {
    renderScreen(<JoinRequestsScreen />, {
      api: {
        pendingJoinRequests: vi.fn().mockResolvedValue([makeJoinRequest()]),
        voteJoinRequest: vi.fn().mockRejectedValue(new ApiError(409, 'Вы уже голосовали')),
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Отклонить' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Вы уже голосовали');
  });

  it('пустая очередь подписана, а не выглядит ошибкой', async () => {
    renderScreen(<JoinRequestsScreen />, {
      api: { pendingJoinRequests: vi.fn().mockResolvedValue([]) },
    });

    expect(await screen.findByText(/очередь пуста/)).toBeInTheDocument();
  });

  it('фото заявителя показывается до приёма (BR-WEB-12)', async () => {
    const joinRequestAvatar = vi
      .fn()
      .mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const { container } = renderScreen(<JoinRequestsScreen />, {
      api: {
        pendingJoinRequests: vi
          .fn()
          .mockResolvedValue([makeJoinRequest({ hasAvatar: true, applicantName: 'Гость' })]),
        joinRequestAvatar,
      },
    });

    await waitFor(() => expect(joinRequestAvatar).toHaveBeenCalledWith('j1'));
    const image = await waitFor(() => {
      const found = container.querySelector('img.avatar-image');
      expect(found).not.toBeNull();
      return found as HTMLImageElement;
    });
    // Фото заявки — свой адрес: профиля у заявителя ещё нет.
    expect(image.src).toContain('blob:');
  });
});
