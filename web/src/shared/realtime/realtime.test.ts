import { waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { createRealtimeClient } from './realtime';

/** Поток, который «виснет» после выдачи тела: соединение не закрывается. */
function stuckStream(body: ReadableStream<Uint8Array>): Response {
  return new Response(body, {
    status: 200,
    headers: { 'Content-Type': 'text/event-stream' },
  });
}

function encoderStream(chunks: string[]): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  return new ReadableStream({
    start(controller) {
      for (const chunk of chunks) {
        controller.enqueue(encoder.encode(chunk));
      }
      // Поток не закрываем: сервер держит соединение открытым.
    },
  });
}

describe('живые обновления', () => {
  it('раздаёт событие подписчику', async () => {
    const client = {
      stream: vi.fn().mockResolvedValue(
        stuckStream(
          encoderStream(['event: VOTE_CHANGED\ndata: {"proposalId":"p1","at":"2026-01-01T10:00:00Z"}\n\n']),
        ),
      ),
    };

    const realtime = createRealtimeClient({
      client: client as never,
      retryDelayMs: 10,
    });
    const received: string[] = [];
    realtime.subscribe((event) => received.push(event.type));

    realtime.start();
    await waitFor(() => expect(received).toEqual(['VOTE_CHANGED']));
    realtime.stop();
  });

  it('после обрыва переподключается и снова получает события', async () => {
    const closed = new Response(
      new ReadableStream<Uint8Array>({
        start(controller) {
          controller.close();
        },
      }),
      { status: 200, headers: { 'Content-Type': 'text/event-stream' } },
    );
    const open = stuckStream(
      encoderStream(['event: REPORT_POSTED\ndata: {"proposalId":"p2","at":"2026-01-01T10:00:00Z"}\n\n']),
    );

    const stream = vi.fn().mockResolvedValueOnce(closed).mockResolvedValue(open);
    const realtime = createRealtimeClient({ client: { stream } as never, retryDelayMs: 5 });

    const received: string[] = [];
    const statuses: boolean[] = [];
    realtime.subscribe((event) => received.push(event.type));
    realtime.subscribeStatus((connected) => statuses.push(connected));

    realtime.start();
    await waitFor(() => expect(received).toEqual(['REPORT_POSTED']), { timeout: 2000 });
    expect(stream.mock.calls.length).toBeGreaterThanOrEqual(2);
    expect(statuses).toContain(true);
    realtime.stop();
  });

  it('стоп отменяет соединение и не продолжает переподключение', async () => {
    const controllerSpy = vi.fn();
    const stream = vi.fn().mockImplementation((_path: string, signal: AbortSignal) => {
      signal.addEventListener('abort', controllerSpy);
      return Promise.resolve(
        stuckStream(encoderStream(['event: ready\ndata: {}\n\n'])),
      );
    });

    const realtime = createRealtimeClient({ client: { stream } as never, retryDelayMs: 5 });
    realtime.start();
    await waitFor(() => expect(stream).toHaveBeenCalled());
    realtime.stop();

    await waitFor(() => expect(controllerSpy).toHaveBeenCalled());
    const calls = stream.mock.calls.length;
    await new Promise((resolve) => setTimeout(resolve, 60));
    expect(stream.mock.calls.length).toBe(calls);
  });
});
