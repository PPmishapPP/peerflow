import { describe, expect, it } from 'vitest';
import { splitAnchors } from './anchors';

/**
 * Якоря описания (`BR-FORMAT-3`, `BR-POLL-2`).
 *
 * <p>Клиент находит место якоря в тексте и заменяет его компонентом. Разбор
 * должен совпадать с серверным `DescriptionAnchors`: иначе сервер примет
 * описание, а карточка покажет якорь текстом.
 */
describe('якоря описания', () => {
  it('текст без якорей остаётся одним куском', () => {
    const segments = splitAnchors('Просто описание без картинок');
    expect(segments).toEqual([{ type: 'text', text: 'Просто описание без картинок' }]);
  });

  it('картинка и опрос находятся в порядке появления', () => {
    const id = '8f14e45f-ceea-467f-a8b1-4c1a2b3c4d5e';
    const segments = splitAnchors(`До\n[[image:${id}]]\nМежду\n[[poll:coffee]]\nПосле`);

    expect(segments).toEqual([
      { type: 'text', text: 'До\n' },
      { type: 'anchor', anchor: { kind: 'image', id } },
      { type: 'text', text: '\nМежду\n' },
      { type: 'anchor', anchor: { kind: 'poll', key: 'coffee' } },
      { type: 'text', text: '\nПосле' },
    ]);
  });

  it('якорь с испорченным видом остаётся текстом', () => {
    const segments = splitAnchors('Смотри [[video:abc]] тут');
    expect(segments).toEqual([{ type: 'text', text: 'Смотри [[video:abc]] тут' }]);
  });

  it('ключ опроса с дефисом и подчёркиванием распознаётся', () => {
    const segments = splitAnchors('[[poll:coffee_machine-2]]');
    expect(segments).toEqual([
      { type: 'anchor', anchor: { kind: 'poll', key: 'coffee_machine-2' } },
    ]);
  });

  it('картинка и опрос рядом не склеиваются', () => {
    const id = '8f14e45f-ceea-467f-a8b1-4c1a2b3c4d5e';
    const segments = splitAnchors(`[[image:${id}]][[poll:a]]`);
    expect(segments).toEqual([
      { type: 'anchor', anchor: { kind: 'image', id } },
      { type: 'anchor', anchor: { kind: 'poll', key: 'a' } },
    ]);
  });
});
