/**
 * Мелочи форматирования, общие для экранов.
 *
 * <p>Здесь нет правил сообщества: только перевод присланных сервером чисел и
 * дат в текст, чтобы одинаковые подписи не расползались по экранам.
 */

const rubles = new Intl.NumberFormat('ru-RU', {
  style: 'currency',
  currency: 'RUB',
  maximumFractionDigits: 0,
});

const dateTime = new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
});

export function formatMoney(amount: number): string {
  return rubles.format(amount);
}

export function formatDateTime(iso: string): string {
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? '' : dateTime.format(date);
}

/**
 * «через 3 ч 20 мин» или «срок истёк» — подпись к сроку.
 *
 * <p>Принимает уже посчитанное сервером число секунд (`BR-WEB-5`): клиент не
 * решает сам, когда истекает срок, — иначе его ответ разошёлся бы с ответом
 * сервера на границе.
 */
export function formatSpan(totalSeconds: number): string {
  if (!Number.isFinite(totalSeconds) || totalSeconds <= 0) {
    return 'срок истёк';
  }
  const minutes = Math.floor(totalSeconds / 60);
  const hours = Math.floor(minutes / 60);
  const days = Math.floor(hours / 24);
  if (days > 0) {
    const restHours = hours % 24;
    return restHours > 0 ? `через ${days} д ${restHours} ч` : `через ${days} д`;
  }
  if (hours > 0) {
    const rest = minutes % 60;
    return rest > 0 ? `через ${hours} ч ${rest} мин` : `через ${hours} ч`;
  }
  return `через ${minutes} мин`;
}

/** Та же подпись, но от момента, присланного сервером датой. */
export function formatDeadline(iso: string | null, now = Date.now()): string {
  if (!iso) {
    return '';
  }
  const target = new Date(iso).getTime();
  if (Number.isNaN(target)) {
    return '';
  }
  return formatSpan((target - now) / 1000);
}

/** Размер файла для человека: мелочь не должна выглядеть как «0 КБ». */
export function formatSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) {
    return '—';
  }
  if (bytes < 1024) {
    return `${bytes} Б`;
  }
  const kilobytes = bytes / 1024;
  if (kilobytes < 1024) {
    return `${Math.max(1, Math.round(kilobytes))} КБ`;
  }
  return `${(kilobytes / 1024).toFixed(1).replace('.', ',')} МБ`;
}

/** Инициалы для аватара: имя человека может быть любым. */
export function initials(name: string): string {
  return name
    .trim()
    .split(/\s+/)
    .slice(0, 2)
    .map((part) => part[0]?.toUpperCase() ?? '')
    .join('');
}

export function plural(count: number, one: string, few: string, many: string): string {
  const mod10 = count % 10;
  const mod100 = count % 100;
  if (mod10 === 1 && mod100 !== 11) {
    return one;
  }
  if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
    return few;
  }
  return many;
}
