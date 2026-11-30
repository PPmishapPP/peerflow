import type { ApiClient } from '../api/client';
import type { ProposalEvent } from '../api/types';
import { createSseState, pushChunk } from './sse';

/**
 * Одно соединение живых обновлений на вкладку (`BR-WEB-6`).
 *
 * <p>`EventSource` не умеет заголовки, поэтому поток читаем сами через
 * `fetch` с `Authorization`. Обрыв не стирает показанные данные: экраны
 * получают событие только когда оно действительно пришло, а соединение
 * восстанавливается само.
 */

export type EventListener = (event: ProposalEvent) => void;
export type StatusListener = (connected: boolean) => void;

export interface RealtimeClient {
  subscribe(listener: EventListener): () => void;
  subscribeStatus(listener: StatusListener): () => void;
  start(): void;
  stop(): void;
}

export interface RealtimeOptions {
  client: ApiClient;
  /** Задержка перед переподключением; в тестах уменьшается. */
  retryDelayMs?: number;
  /** Восстановление постоянного обрыва: не бесконечно частим сервер. */
  maxRetryDelayMs?: number;
}

export function createRealtimeClient(options: RealtimeOptions): RealtimeClient {
  const listeners = new Set<EventListener>();
  const statusListeners = new Set<StatusListener>();
  const retryDelayMs = options.retryDelayMs ?? 3000;
  const maxRetryDelayMs = options.maxRetryDelayMs ?? 30000;

  let controller: AbortController | null = null;
  let running = false;
  let attempt = 0;
  let timer: ReturnType<typeof setTimeout> | null = null;

  function notify(event: ProposalEvent): void {
    for (const listener of listeners) {
      listener(event);
    }
  }

  function setConnected(connected: boolean): void {
    for (const listener of statusListeners) {
      listener(connected);
    }
  }

  function scheduleReconnect(): void {
    if (!running) {
      return;
    }
    const delay = Math.min(retryDelayMs * 2 ** attempt, maxRetryDelayMs);
    attempt += 1;
    timer = setTimeout(() => {
      timer = null;
      void connect();
    }, delay);
  }

  async function connect(): Promise<void> {
    if (!running) {
      return;
    }
    controller?.abort();
    controller = new AbortController();
    const state = createSseState();

    try {
      const response = await options.client.stream('/api/events', controller.signal);
      attempt = 0;
      setConnected(true);
      const reader = response.body?.getReader();
      if (!reader) {
        throw new Error('поток событий без тела');
      }
      const decoder = new TextDecoder();
      for (;;) {
        const { done, value } = await reader.read();
        if (done) {
          break;
        }
        const events = pushChunk(state, decoder.decode(value, { stream: true }));
        for (const event of events) {
          notify(event);
        }
      }
      setConnected(false);
      scheduleReconnect();
    } catch (error) {
      if (error instanceof DOMException && error.name === 'AbortError') {
        return;
      }
      setConnected(false);
      scheduleReconnect();
    }
  }

  return {
    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    subscribeStatus(listener) {
      statusListeners.add(listener);
      return () => statusListeners.delete(listener);
    },
    start() {
      if (running) {
        return;
      }
      running = true;
      void connect();
    },
    stop() {
      running = false;
      controller?.abort();
      controller = null;
      if (timer) {
        clearTimeout(timer);
        timer = null;
      }
      setConnected(false);
    },
  };
}
