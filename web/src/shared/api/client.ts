import type { TokenStore } from './tokenStore';

/**
 * HTTP-слой клиента.
 *
 * <p>Одно место, где живут адрес API, подстановка токена и перевод ошибок
 * сервера в понятный текст. Ошибки сервера приходят как
 * `application/problem+json` (`title`, `detail`), поэтому показываем `detail`
 * человеку, а не «HTTP 400».
 */

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

export class NetworkError extends Error {
  constructor(message = 'Нет связи с сервером. Проверьте соединение.') {
    super(message);
    this.name = 'NetworkError';
  }
}

/** Перевод кодов и тела ошибки в одно исключение. */
export async function toApiError(response: Response): Promise<ApiError> {
  const fallback = `Сервер ответил ошибкой ${response.status}`;
  try {
    const problem = (await response.json()) as { title?: string; detail?: string };
    const message = problem.detail ?? problem.title;
    return new ApiError(response.status, message && message.trim() ? message : fallback);
  } catch {
    return new ApiError(response.status, fallback);
  }
}

export interface ApiClient {
  get<T>(path: string): Promise<T>;
  post<T>(path: string, body?: unknown): Promise<T>;
  /**
   * Частичное изменение. Правка профиля передаёт только изменённые поля —
   * отсутствующее в теле остаётся прежним (`BR-JOIN-6`).
   */
  patch<T>(path: string, body?: unknown): Promise<T>;
  /**
   * Полная замена части ресурса. Используется назначением исполнителя
   * подзадачи: `PUT …/executor` присылает всё, что нужно знать этому адресу
   * (`BR-SUB-2`), а не «измени поле».
   */
  put<T>(path: string, body?: unknown): Promise<T>;
  postForm<T>(path: string, form: FormData): Promise<T>;
  delete<T>(path: string): Promise<T>;
  /**
   * Двоичный ответ. Нужен файлам отчёта: браузер по обычной ссылке не
   * приложил бы заголовок `Authorization`, и сервер ответил бы `401`.
   */
  blob(path: string): Promise<Blob>;
  /** Поток живых событий: токен, которого не умеет `EventSource`. */
  stream(path: string, signal: AbortSignal): Promise<Response>;
}

export interface ApiClientOptions {
  /** Базовый адрес; пусто — тот же origin (в образе клиент и API рядом). */
  baseUrl?: string;
  tokenStore: TokenStore;
  /** Вызывается на любой `401`: сессия кончилась (`BR-WEB-4`). */
  onUnauthorized?: () => void;
  fetchImpl?: typeof fetch;
}

export function createApiClient(options: ApiClientOptions): ApiClient {
  const baseUrl = (options.baseUrl ?? '').replace(/\/$/, '');
  const doFetch = options.fetchImpl ?? fetch;

  async function send(path: string, init: RequestInit): Promise<Response> {
    const token = options.tokenStore.read();
    const headers = new Headers(init.headers);
    if (token) {
      headers.set('Authorization', `Bearer ${token}`);
    }
    if (init.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) {
      headers.set('Content-Type', 'application/json');
    }

    let response: Response;
    try {
      response = await doFetch(`${baseUrl}${path}`, { ...init, headers });
    } catch (error) {
      if (error instanceof DOMException && error.name === 'AbortError') {
        throw error;
      }
      throw new NetworkError();
    }

    if (response.status === 401) {
      options.onUnauthorized?.();
      throw await toApiError(response);
    }
    if (!response.ok) {
      throw await toApiError(response);
    }
    return response;
  }

  async function json<T>(path: string, init: RequestInit): Promise<T> {
    const response = await send(path, init);
    if (response.status === 204) {
      return undefined as T;
    }
    return (await response.json()) as T;
  }

  return {
    get: <T>(path: string) => json<T>(path, { method: 'GET' }),
    post: <T>(path: string, body?: unknown) =>
      json<T>(path, {
        method: 'POST',
        body: body === undefined ? undefined : JSON.stringify(body),
      }),
    postForm: <T>(path: string, form: FormData) =>
      json<T>(path, { method: 'POST', body: form }),
    patch: <T>(path: string, body?: unknown) =>
      json<T>(path, {
        method: 'PATCH',
        body: body === undefined ? undefined : JSON.stringify(body),
      }),
    put: <T>(path: string, body?: unknown) =>
      json<T>(path, {
        method: 'PUT',
        body: body === undefined ? undefined : JSON.stringify(body),
      }),
    delete: <T>(path: string) => json<T>(path, { method: 'DELETE' }),
    blob: async (path: string) => {
      const response = await send(path, { method: 'GET' });
      return response.blob();
    },
    stream: (path: string, signal: AbortSignal) => send(path, { method: 'GET', signal }),
  };
}
