import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { SessionProvider, useSession } from './SessionProvider';
import { createMemoryTokenStore } from '../api/tokenStore';
import { createMemoryRealtime, testProfile } from '../../test/fakes';
import { ApiError, NetworkError } from '../api/client';
import type { Api } from '../api/api';

/**
 * Сессия (`BR-WEB-4`): перезагрузка страницы с токеном, выход и истёкший
 * токен. Все три случая идут через один провайдер — экраны своего поведения
 * здесь не добавляют.
 */
function Probe() {
  const { state, signOut, signedIn, endedReason } = useSession();
  return (
    <div>
      <span data-testid="status">{state.status}</span>
      <span data-testid="reason">{endedReason ?? ''}</span>
      <button type="button" onClick={() => void signedIn('new-token')}>
        войти
      </button>
      <button type="button" onClick={signOut}>
        выйти
      </button>
    </div>
  );
}

function renderSession({
  token = 'token',
  api = {},
}: {
  token?: string | null;
  api?: Partial<Api>;
} = {}) {
  const tokenStore = createMemoryTokenStore(token);
  const realtime = createMemoryRealtime();
  const fullApi = { me: vi.fn().mockResolvedValue(testProfile), ...api } as unknown as Api;
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

  render(
    <QueryClientProvider client={queryClient}>
      <SessionProvider tokenStore={tokenStore} apiOverride={fullApi} realtime={realtime}>
        <Probe />
      </SessionProvider>
    </QueryClientProvider>,
  );

  return { tokenStore, realtime, api: fullApi, queryClient };
}

describe('сессия', () => {
  it('с токеном после перезагрузки читает профиль', async () => {
    const { api } = renderSession();

    await waitFor(() => expect(screen.getByTestId('status')).toHaveTextContent('authenticated'));
    expect(api.me).toHaveBeenCalledOnce();
  });

  it('без токена сразу аноним, запроса профиля нет', async () => {
    const { api } = renderSession({ token: null });

    expect(screen.getByTestId('status')).toHaveTextContent('anonymous');
    expect(api.me).not.toHaveBeenCalled();
  });

  it('выход чистит токен и останавливает живые обновления', async () => {
    const { tokenStore, realtime } = renderSession();
    const stop = vi.spyOn(realtime, 'stop');
    await waitFor(() => expect(screen.getByTestId('status')).toHaveTextContent('authenticated'));

    await userEvent.click(screen.getByRole('button', { name: 'выйти' }));

    expect(tokenStore.read()).toBeNull();
    expect(screen.getByTestId('status')).toHaveTextContent('anonymous');
    expect(stop).toHaveBeenCalled();
  });

  it('выход не оставляет данных прошлого человека в кэше', async () => {
    // Иначе следующий вошедший на секунду увидел бы чужой список, пока не
    // придёт свой ответ.
    const { queryClient } = renderSession();
    await waitFor(() => expect(screen.getByTestId('status')).toHaveTextContent('authenticated'));
    queryClient.setQueryData(['proposals'], [{ id: 'чужое' }]);

    await userEvent.click(screen.getByRole('button', { name: 'выйти' }));

    expect(queryClient.getQueryData(['proposals'])).toBeUndefined();
  });

  it('истёкший токен (профиль не читается) уводит в аноним', async () => {
    const { tokenStore } = renderSession({
      api: { me: vi.fn().mockRejectedValue(new ApiError(401, 'Требуется вход')) },
    });

    await waitFor(() => expect(screen.getByTestId('status')).toHaveTextContent('anonymous'));
    expect(tokenStore.read()).toBeNull();
  });

  it('истёкший токен объясняет, почему человек оказался на входе', async () => {
    renderSession({
      api: { me: vi.fn().mockRejectedValue(new ApiError(401, 'Требуется вход')) },
    });

    await waitFor(() =>
      expect(screen.getByTestId('reason')).toHaveTextContent('Сессия истекла'),
    );
  });

  it('выход по кнопке ничего не объясняет — человек ушёл сам', async () => {
    renderSession();
    await waitFor(() => expect(screen.getByTestId('status')).toHaveTextContent('authenticated'));

    await userEvent.click(screen.getByRole('button', { name: 'выйти' }));

    expect(screen.getByTestId('reason')).toHaveTextContent('');
  });

  it('обрыв связи и истечение сессии не смешиваются в одно объяснение', async () => {
    renderSession({ api: { me: vi.fn().mockRejectedValue(new NetworkError()) } });

    await waitFor(() => expect(screen.getByTestId('status')).toHaveTextContent('anonymous'));
    expect(screen.getByTestId('reason')).toHaveTextContent('нет связи с сервером');
    expect(screen.getByTestId('reason')).not.toHaveTextContent('Сессия истекла');
  });

  it('вход записывает токен и перечитывает профиль', async () => {
    const { tokenStore, api } = renderSession({ token: null });

    await userEvent.click(screen.getByRole('button', { name: 'войти' }));

    await waitFor(() => expect(screen.getByTestId('status')).toHaveTextContent('authenticated'));
    expect(tokenStore.read()).toBe('new-token');
    expect(api.me).toHaveBeenCalledOnce();
  });
});
