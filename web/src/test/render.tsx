import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import type { ReactNode } from 'react';
import { vi } from 'vitest';
import { SessionProvider } from '../shared/session/SessionProvider';
import { createMemoryTokenStore } from '../shared/api/tokenStore';
import type { Api } from '../shared/api/api';
import type { Profile } from '../shared/api/types';
import { createMemoryRealtime, testProfile } from './fakes';
import type { MemoryRealtime } from './fakes';

/**
 * Сборка экрана для теста: сессия с подставным API, без сети и без SSE.
 *
 * <p>Тот же путь, что и в приложении: экран получает `useSession`, поэтому
 * проверяется не «компонент в вакууме», а поведение с сессией.
 *
 * <p>`path` нужен экранам с параметрами адреса (`/proposals/:proposalId`):
 * без маршрута `useParams` нечего разобрать, и экран открылся бы без задачи.
 */
export function renderScreen(
  ui: ReactNode,
  {
    api = {},
    token = 'token',
    profile = testProfile,
    route = '/',
    path,
  }: {
    api?: Partial<Api>;
    token?: string | null;
    profile?: Profile | null;
    route?: string;
    path?: string;
  } = {},
): {
  tokenStore: ReturnType<typeof createMemoryTokenStore>;
  realtime: MemoryRealtime;
  container: HTMLElement;
  unmount: () => void;
} {
  const tokenStore = createMemoryTokenStore(token);
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  const fullApi = {
    me: vi.fn().mockResolvedValue(profile as Profile),
    ...api,
  } as unknown as Api;
  const realtime = createMemoryRealtime();

  const { unmount, container } = render(
    <QueryClientProvider client={queryClient}>
      <SessionProvider tokenStore={tokenStore} apiOverride={fullApi} realtime={realtime}>
        <MemoryRouter initialEntries={[route]}>
          {path ? (
            <Routes>
              <Route path={path} element={ui} />
            </Routes>
          ) : (
            ui
          )}
        </MemoryRouter>
      </SessionProvider>
    </QueryClientProvider>,
  );

  return { tokenStore, realtime, container, unmount };
}
