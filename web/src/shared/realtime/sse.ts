import type { ProposalEvent } from '../api/types';

/**
 * Разбор потока событий (`BR-WEB-6`).
 *
 * <p>SSE приходит строками; событие — это блок до пустой строки, где
 * `event:` задаёт вид, а `data:` — JSON. Разбор вынесен из соединения,
 * чтобы его можно было проверить без сети и повторить в любом транспорте.
 */

/** Хвост незавершённого блока — то, что не пришло целиком в прошлом куске. */
export interface SseState {
  buffer: string;
  currentEvent: string | null;
  currentData: string[];
  pending: ProposalEvent[];
}

export function createSseState(): SseState {
  return { buffer: '', currentEvent: null, currentData: [], pending: [] };
}

/**
 * Дописывает кусок потока и возвращает готовые события.
 *
 * <p>`ready` — подтверждение открытия потока, а не изменение контента: оно
 * отбрасывается, иначе экран перезапрашивался бы на каждом переподключении.
 */
export function pushChunk(state: SseState, chunk: string): ProposalEvent[] {
  state.buffer += chunk;
  const lines = state.buffer.split(/\r?\n/);
  // Последняя часть может быть обрезана — оставляем её до следующего куска.
  state.buffer = lines.pop() ?? '';

  for (const line of lines) {
    consumeLine(state, line);
  }
  const events = state.pending;
  state.pending = [];
  return events;
}

function consumeLine(state: SseState, line: string): void {
  if (line === '') {
    flush(state);
    return;
  }
  if (line.startsWith(':')) {
    // Комментарий-пульс: держит соединение, событием не является.
    return;
  }
  const colon = line.indexOf(':');
  const field = colon < 0 ? line : line.slice(0, colon);
  let value = colon < 0 ? '' : line.slice(colon + 1);
  if (value.startsWith(' ')) {
    value = value.slice(1);
  }

  if (field === 'event') {
    state.currentEvent = value;
  } else if (field === 'data') {
    state.currentData.push(value);
  }
}

function flush(state: SseState): void {
  if (state.currentEvent == null && state.currentData.length === 0) {
    return;
  }
  const event = state.currentEvent;
  const payload = state.currentData.join('\n');
  state.currentEvent = null;
  state.currentData = [];

  if (event === 'ready') {
    return;
  }
  if (!event || !payload) {
    return;
  }

  try {
    const parsed = JSON.parse(payload) as ProposalEvent;
    // Вид берём из `event:`, если в теле его нет: формат события — часть
    // контракта сервера, но порядок полей клиенту не важен.
    state.pending.push({ ...parsed, type: (parsed.type ?? event) as ProposalEvent['type'] });
  } catch {
    // Битое событие не должно ронять поток: пропускаем и живём дальше.
  }
}
