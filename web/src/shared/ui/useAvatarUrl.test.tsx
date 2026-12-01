import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SessionProvider } from '../session/SessionProvider';
import { createMemoryTokenStore } from '../api/tokenStore';
import type { Api } from '../api/api';
import { createMemoryRealtime, testProfile } from '../../test/fakes';
import { clearAvatarCache } from './avatarCache';
import { useAvatarUrl } from './useAvatarUrl';

/**
 * Ссылка на фото профиля (`BR-WEB-12`, `BR-PRIV-1`).
 *
 * <p>Файл закрыт токеном, поэтому адрес не годится для `src`: приходит blob, а
 * показ живёт на временной ссылке. Проверяем именно то, из-за чего такой подход
 * может сломаться в быту, — лишние запросы в ветке, утечку и падение экрана
 * из-за одного фото.
 */
describe('ссылка на фото профиля', () => {
  let createObjectURL: ReturnType<typeof vi.fn>;
  let revokeObjectURL: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    createObjectURL = vi.fn((_: Blob) => 'blob:avatar');
    revokeObjectURL = vi.fn();
    // jsdom не умеет объектные ссылки: подменяем их, иначе хук не проверить.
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
    // Склад картинок общий на модуль: иначе случаи влияли бы друг на друга.
    clearAvatarCache();
  });

  afterEach(() => {
    clearAvatarCache();
    vi.restoreAllMocks();
  });

  function wrapper(api: Partial<Api>) {
    const fullApi = { me: vi.fn().mockResolvedValue(testProfile), ...api } as unknown as Api;
    // Сессия держит кэш запросов и очищает его при выходе (`BR-WEB-4`), поэтому
    // провайдер кэша обязателен — без него `useQueryClient` бросает ошибку.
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

  it('фото есть — возвращается временная ссылка', async () => {
    const avatar = vi.fn().mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const { result } = renderHook(() => useAvatarUrl('u1', true), {
      wrapper: wrapper({ avatar }),
    });

    await waitFor(() => expect(result.current).toBe('blob:avatar'));
    expect(avatar).toHaveBeenCalledWith('u1');
    expect(createObjectURL).toHaveBeenCalledOnce();
  });

  it('фото нет — запрос не отправляется', async () => {
    const avatar = vi.fn();

    const { result } = renderHook(() => useAvatarUrl('u1', false), {
      wrapper: wrapper({ avatar }),
    });

    await waitFor(() => expect(result.current).toBeNull());
    expect(avatar).not.toHaveBeenCalled();
  });

  it('ошибка чтения файла — инициалы вместо падения', async () => {
    const avatar = vi.fn().mockRejectedValue(new Error('нет файла'));

    const { result } = renderHook(() => useAvatarUrl('u1', true), {
      wrapper: wrapper({ avatar }),
    });

    await waitFor(() => expect(avatar).toHaveBeenCalledOnce());
    expect(result.current).toBeNull();
  });

  it('две карточки одного автора дают один запрос, а не два', async () => {
    const avatar = vi.fn().mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const wrapperFor = wrapper({ avatar });
    const first = renderHook(() => useAvatarUrl('u1', true), { wrapper: wrapperFor });
    const second = renderHook(() => useAvatarUrl('u1', true), { wrapper: wrapperFor });

    await waitFor(() => {
      expect(first.result.current).toBe('blob:avatar');
      expect(second.result.current).toBe('blob:avatar');
    });
    expect(avatar).toHaveBeenCalledOnce();
    expect(createObjectURL).toHaveBeenCalledOnce();
  });

  it('новая ревизия файла — новый запрос, а не старое фото из памяти', async () => {
    const avatar = vi.fn().mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const { result, rerender } = renderHook(
      ({ revision }: { revision: string }) => useAvatarUrl('u1', true, revision),
      { wrapper: wrapper({ avatar }), initialProps: { revision: 'avatars/u1-1.png' } },
    );

    await waitFor(() => expect(result.current).toBe('blob:avatar'));

    rerender({ revision: 'avatars/u1-2.png' });

    await waitFor(() => expect(avatar).toHaveBeenCalledTimes(2));
  });

  it('ссылка живёт до выхода из сессии — прокрутка не перезапрашивает файл', async () => {
    const avatar = vi.fn().mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const { result, unmount } = renderHook(() => useAvatarUrl('u1', true), {
      wrapper: wrapper({ avatar }),
    });

    await waitFor(() => expect(result.current).toBe('blob:avatar'));

    unmount();
    expect(revokeObjectURL).not.toHaveBeenCalled();

    // Выход из сессии освобождает кадры: данные прошлого человека не остаются.
    clearAvatarCache();
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:avatar');
  });

  it('нет пользователя в сессии — ссылки нет', async () => {
    const avatar = vi.fn();

    const { result } = renderHook(() => useAvatarUrl(null, true), {
      wrapper: wrapper({ avatar }),
    });

    await waitFor(() => expect(result.current).toBeNull());
    expect(avatar).not.toHaveBeenCalled();
  });
});
