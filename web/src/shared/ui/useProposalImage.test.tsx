import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SessionProvider } from '../session/SessionProvider';
import { createMemoryTokenStore } from '../api/tokenStore';
import type { Api } from '../api/api';
import { createMemoryRealtime, testProfile } from '../../test/fakes';
import { clearMediaCache } from './mediaCache';
import { useProposalImage } from './useProposalImage';

/**
 * Картинка описания (`BR-FORMAT-3`, `BR-PRIV-1`, `design.md`, решение 7).
 *
 * <p>Файл закрыт токеном, поэтому приходит блобом через общий склад медиа.
 * Проверяем то, из-за чего карточка может мигать или течь: лишние запросы,
 * запрос без идентификатора, различие «грузится / нет файла» и освобождение
 * ссылок при выходе из сессии.
 */
describe('картинка описания', () => {
  let createObjectURL: ReturnType<typeof vi.fn>;
  let revokeObjectURL: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    createObjectURL = vi.fn((_: Blob) => 'blob:image');
    revokeObjectURL = vi.fn();
    Object.defineProperty(URL, 'createObjectURL', {
      configurable: true,
      writable: true,
      value: createObjectURL,
    });
    Object.defineProperty(URL, 'revokeObjectURL', {
      configurable: true,
      writable: true,
      value: revokeObjectURL,
    });
    clearMediaCache();
  });

  afterEach(() => {
    clearMediaCache();
    vi.restoreAllMocks();
  });

  function wrapper(api: Partial<Api>) {
    const fullApi = { me: vi.fn().mockResolvedValue(testProfile), ...api } as unknown as Api;
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });
    return function Wrapper({ children }: { children: ReactNode }) {
      return (
        <QueryClientProvider client={queryClient}>
          <SessionProvider
            tokenStore={createMemoryTokenStore('token')}
            apiOverride={fullApi}
            realtime={createMemoryRealtime()}
          >
            {children}
          </SessionProvider>
        </QueryClientProvider>
      );
    };
  }

  it('файл скачивается с токеном и показывается по ссылке (BR-FORMAT-3)', async () => {
    const proposalImage = vi
      .fn()
      .mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const { result } = renderHook(() => useProposalImage('i1'), {
      wrapper: wrapper({ proposalImage }),
    });

    await waitFor(() => expect(result.current.status).toBe('ready'));
    expect(result.current.url).toBe('blob:image');
    expect(proposalImage).toHaveBeenCalledWith('i1');
    expect(createObjectURL).toHaveBeenCalledOnce();
  });

  it('две карточки одной картинки дают один запрос', async () => {
    const proposalImage = vi
      .fn()
      .mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const wrapperFor = wrapper({ proposalImage });
    const first = renderHook(() => useProposalImage('i1'), { wrapper: wrapperFor });
    const second = renderHook(() => useProposalImage('i1'), { wrapper: wrapperFor });

    await waitFor(() => {
      expect(first.result.current.status).toBe('ready');
      expect(second.result.current.status).toBe('ready');
    });
    expect(proposalImage).toHaveBeenCalledOnce();
  });

  it('ошибка — «нет файла», а не вечная загрузка (design.md, решение 2)', async () => {
    const proposalImage = vi.fn().mockRejectedValue(new Error('нет доступа'));

    const { result } = renderHook(() => useProposalImage('i1'), {
      wrapper: wrapper({ proposalImage }),
    });

    await waitFor(() => expect(result.current.status).toBe('failed'));
    expect(result.current.url).toBeNull();
  });

  it('без идентификатора запрос не отправляется', async () => {
    const proposalImage = vi.fn();

    const { result } = renderHook(() => useProposalImage(null), {
      wrapper: wrapper({ proposalImage }),
    });

    await waitFor(() => expect(result.current.status).toBe('failed'));
    expect(proposalImage).not.toHaveBeenCalled();
  });

  it('выход из сессии освобождает ссылку (BR-WEB-4)', async () => {
    const proposalImage = vi
      .fn()
      .mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const { result } = renderHook(() => useProposalImage('i1'), {
      wrapper: wrapper({ proposalImage }),
    });

    await waitFor(() => expect(result.current.status).toBe('ready'));

    clearMediaCache();
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:image');
  });
});
