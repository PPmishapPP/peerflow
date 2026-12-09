/**
 * Якоря картинок и опросов внутри описания (`BR-FORMAT-3`, `BR-POLL-2`,
 * `design.md`, решения 2 и 3).
 *
 * <p>Сервер проверяет якоря и хранит пары «токен ↔ запись», а клиент должен
 * найти место токена в тексте и заменить его картинкой или опросом. Форма
 * токенов та же, что у `DescriptionAnchors` на сервере: `[[image:<uuid>]]` и
 * `[[poll:<key>]]`.
 */

const IMAGE = /\[\[image:([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})]]/g;

const POLL = /\[\[poll:([A-Za-z0-9_-]{1,64})]]/g;

/** Вид якоря и то, на что он ссылается. */
export type Anchor =
  | { kind: 'image'; id: string }
  | { kind: 'poll'; key: string };

/**
 * Разбирает текст на куски: обычный текст и якоря, в порядке появления.
 *
 * <p>Разбор один на весь клиент: предпросмотр в форме и карточка после
 * отправки читают описание одинаково, иначе автор увидел бы одно, а получил
 * другое (`BR-FORMAT-5`).
 */
export type Segment = { type: 'text'; text: string } | { type: 'anchor'; anchor: Anchor };

export function splitAnchors(description: string): Segment[] {
  const segments: Segment[] = [];
  let cursor = 0;

  // Ищем ближайший якорь любого вида: картинки и опросы могут чередоваться, и
  // разбирать их двумя проходами значило бы потерять порядок.
  const pattern = new RegExp(`${IMAGE.source}|${POLL.source}`, 'g');
  pattern.lastIndex = 0;
  let match: RegExpExecArray | null;
  while ((match = pattern.exec(description)) !== null) {
    if (match.index > cursor) {
      segments.push({ type: 'text', text: description.slice(cursor, match.index) });
    }
    if (match[1]) {
      segments.push({ type: 'anchor', anchor: { kind: 'image', id: match[1] } });
    } else if (match[2]) {
      segments.push({ type: 'anchor', anchor: { kind: 'poll', key: match[2] } });
    }
    cursor = match.index + match[0].length;
  }
  if (cursor < description.length) {
    segments.push({ type: 'text', text: description.slice(cursor) });
  }
  return segments;
}
