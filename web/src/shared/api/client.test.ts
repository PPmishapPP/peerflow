import { describe, expect, it, vi } from 'vitest';
import { createApiClient, toApiError, ApiError, NetworkError } from './client';
import { createMemoryTokenStore } from './tokenStore';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('HTTP-слой', () => {
  it('переводит `detail` сервера в текст ошибки для человека', async () => {
    const response = jsonResponse(
      { title: 'Ошибка', detail: 'бюджет должен быть больше нуля' },
      400,
    );
    const error = await toApiError(response);
    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(400);
    expect(error.message).toBe('бюджет должен быть больше нуля');
  });

  it('без тела ошибки отвечает понятным запасным текстом', async () => {
    const error = await toApiError(new Response('', { status: 500 }));
    expect(error.message).toContain('500');
  });

  it('подставляет Bearer и заголовок JSON в запрос', async () => {
    const fetchImpl = vi.fn().mockResolvedValue(jsonResponse({ ok: true }));
    const client = createApiClient({
      tokenStore: createMemoryTokenStore('token-1'),
      fetchImpl,
    });

    await client.post('/api/proposals', { title: 'Тема' });

    const [url, init] = fetchImpl.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/proposals');
    const headers = new Headers(init.headers);
    expect(headers.get('Authorization')).toBe('Bearer token-1');
    expect(headers.get('Content-Type')).toBe('application/json');
  });

  it('не ставит Content-Type на multipart: границу задаёт браузер', async () => {
    const fetchImpl = vi.fn().mockResolvedValue(jsonResponse({ ok: true }));
    const client = createApiClient({
      tokenStore: createMemoryTokenStore('token-1'),
      fetchImpl,
    });

    await client.postForm('/api/join-requests', new FormData());

    const [, init] = fetchImpl.mock.calls[0] as [string, RequestInit];
    expect(new Headers(init.headers).get('Content-Type')).toBeNull();
  });

  it('на 401 сообщает о выходе и не отдаёт данные', async () => {
    const onUnauthorized = vi.fn();
    const client = createApiClient({
      tokenStore: createMemoryTokenStore('expired'),
      fetchImpl: vi.fn().mockResolvedValue(jsonResponse({ detail: 'Требуется вход' }, 401)),
      onUnauthorized,
    });

    await expect(client.get('/api/auth/me')).rejects.toBeInstanceOf(ApiError);
    expect(onUnauthorized).toHaveBeenCalledOnce();
  });

  it('сбой сети не выглядит как ответ сервера', async () => {
    const client = createApiClient({
      tokenStore: createMemoryTokenStore('token'),
      fetchImpl: vi.fn().mockRejectedValue(new TypeError('failed')),
    });

    await expect(client.get('/api/proposals')).rejects.toBeInstanceOf(NetworkError);
  });

  it('пустой ответ `204` не пытается разбирать как JSON', async () => {
    const client = createApiClient({
      tokenStore: createMemoryTokenStore('token'),
      fetchImpl: vi.fn().mockResolvedValue(new Response(null, { status: 204 })),
    });

    await expect(client.get('/api/join-requests/mine')).resolves.toBeUndefined();
  });
});
