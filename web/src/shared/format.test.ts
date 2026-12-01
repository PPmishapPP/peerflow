import { describe, expect, it } from 'vitest';
import { formatDate, formatSize, formatTenure, plural } from './format';

/**
 * Подписи, которые человек читает на экране.
 *
 * <p>`BR-WEB-5` запрещает клиенту пересчитывать правила сообщества, но размер
 * файла — не правило, а единица измерения; её формат должен быть один на всех
 * экранах и не превращать маленький файл в «0 КБ».
 */
describe('подписи', () => {
  it('маленький файл показывается в байтах, а не нулём килобайт', () => {
    expect(formatSize(39)).toBe('39 Б');
    expect(formatSize(1023)).toBe('1023 Б');
  });

  it('килобайты и мегабайты округляются вверх до целого килобайта', () => {
    expect(formatSize(1024)).toBe('1 КБ');
    expect(formatSize(2048)).toBe('2 КБ');
    expect(formatSize(1536)).toBe('2 КБ');
    expect(formatSize(3 * 1024 * 1024)).toBe('3,0 МБ');
  });

  it('пустой размер не притворяется числом', () => {
    expect(formatSize(0)).toBe('—');
    expect(formatSize(Number.NaN)).toBe('—');
  });

  it('русские формы множественного числа', () => {
    expect(plural(1, 'участник', 'участника', 'участников')).toBe('участник');
    expect(plural(2, 'участник', 'участника', 'участников')).toBe('участника');
    expect(plural(5, 'участник', 'участника', 'участников')).toBe('участников');
    expect(plural(11, 'участник', 'участника', 'участников')).toBe('участников');
    expect(plural(21, 'участник', 'участника', 'участников')).toBe('участник');
  });
});

/**
 * Дата вступления и стаж (`BR-JOIN-8`).
 *
 * <p>Стаж — подпись к присланной дате, поэтому проверяются границы округления:
 * дни до месяца, месяцы до года, годы с остатком. Будущая дата не должна
 * давать отрицательный стаж — часы устройства могут отставать.
 */
describe('стаж в сообществе', () => {
  const now = Date.parse('2026-12-01T12:00:00Z');
  const daysAgo = (days: number) => new Date(now - days * 24 * 60 * 60 * 1000).toISOString();

  it('дата вступления показывается без времени', () => {
    // Время без `Z` — местное, поэтому подпись не зависит от часового пояса машины.
    expect(formatDate('2026-10-01T10:00:00')).toBe('01.10.2026');
  });

  it('пустая и битая дата не превращаются в текст', () => {
    expect(formatDate(null)).toBe('');
    expect(formatDate('не дата')).toBe('');
    expect(formatTenure(null, now)).toBe('');
    expect(formatTenure('не дата', now)).toBe('');
  });

  it('только что вступивший не остаётся без стажа', () => {
    expect(formatTenure(daysAgo(0), now)).toBe('меньше дня');
    expect(formatTenure(daysAgo(1), now)).toBe('1 день');
  });

  it('до месяца стаж считается днями', () => {
    expect(formatTenure(daysAgo(5), now)).toBe('5 дней');
    expect(formatTenure(daysAgo(21), now)).toBe('21 день');
    expect(formatTenure(daysAgo(30), now)).toBe('30 дней');
  });

  it('от месяца до года стаж считается месяцами', () => {
    expect(formatTenure(daysAgo(31), now)).toBe('1 месяц');
    expect(formatTenure(daysAgo(61), now)).toBe('2 месяца');
    expect(formatTenure(daysAgo(350), now)).toBe('11 месяцев');
  });

  it('от года стаж считается годами с остатком месяцев', () => {
    expect(formatTenure(daysAgo(365), now)).toBe('1 год');
    expect(formatTenure(daysAgo(455), now)).toBe('1 год 3 месяца');
    expect(formatTenure(daysAgo(365 * 5), now)).toBe('5 лет');
  });

  it('будущая дата не даёт отрицательного стажа', () => {
    expect(formatTenure(new Date(now + 5 * 24 * 60 * 60 * 1000).toISOString(), now))
      .toBe('меньше дня');
  });
});
