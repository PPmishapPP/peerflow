import { describe, expect, it } from 'vitest';
import { createSseState, pushChunk } from './sse';

describe('разбор потока событий', () => {
  it('читает событие, пришедшее целиком', () => {
    const state = createSseState();
    const events = pushChunk(
      state,
      'event: MESSAGE_POSTED\ndata: {"proposalId":"p1","at":"2026-01-01T10:00:00Z"}\n\n',
    );

    expect(events).toHaveLength(1);
    expect(events[0]).toMatchObject({ type: 'MESSAGE_POSTED', proposalId: 'p1' });
  });

  it('склеивает событие, разрезанное между кусками', () => {
    const state = createSseState();
    expect(pushChunk(state, 'event: VOTE_CHANGED\ndata: {"propo')).toHaveLength(0);

    const events = pushChunk(state, 'salId":"p2","at":"2026-01-01T10:00:00Z"}\n\n');
    expect(events).toHaveLength(1);
    expect(events[0]).toMatchObject({ type: 'VOTE_CHANGED', proposalId: 'p2' });
  });

  it('пропускает подтверждение `ready`: оно не меняет контент', () => {
    const state = createSseState();
    const events = pushChunk(state, 'event: ready\ndata: {}\n\n');
    expect(events).toHaveLength(0);
  });

  it('игнорирует комментарии-пульс', () => {
    const state = createSseState();
    expect(pushChunk(state, ': keep-alive\n\n')).toHaveLength(0);
  });

  it('битое событие не роняет поток', () => {
    const state = createSseState();
    const events = pushChunk(state, 'event: REPORT_POSTED\ndata: {not json}\n\n');
    expect(events).toHaveLength(0);

    const next = pushChunk(state, 'event: TASK_CLOSED\ndata: {"proposalId":"p3"}\n\n');
    expect(next).toHaveLength(1);
    expect(next[0]?.type).toBe('TASK_CLOSED');
  });

  it('поддерживает несколько событий в одном куске', () => {
    const state = createSseState();
    const events = pushChunk(
      state,
      'event: MESSAGE_POSTED\ndata: {"proposalId":"a"}\n\n' +
        'event: REPORT_POSTED\ndata: {"proposalId":"b"}\n\n',
    );
    expect(events.map((event) => event.type)).toEqual(['MESSAGE_POSTED', 'REPORT_POSTED']);
  });
});
