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

const dateOnly = new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
});

const DAY_MS = 24 * 60 * 60 * 1000;

export function formatMoney(amount: number): string {
  return rubles.format(amount);
}

export function formatDateTime(iso: string): string {
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? '' : dateTime.format(date);
}

/**
 * «01.10.2026» — дата без времени.
 *
 * <p>Для дат, у которых время суток ничего не сообщает: человек вступил в
 * сообщество в какой-то день, а не в 14:37. Дата показывается такой, какой её
 * прислал сервер, — клиент её не пересчитывает (`BR-WEB-5`).
 */
export function formatDate(iso: string | null): string {
  if (!iso) {
    return '';
  }
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? '' : dateOnly.format(date);
}

/**
 * «2 месяца» — сколько человек уже в сообществе, по присланной дате вступления
 * (`BR-JOIN-8`).
 *
 * <p>Округление грубое намеренно: точность в днях у многолетнего участника
 * меняется каждые сутки и ничего не сообщает, поэтому дни показываются только
 * до месяца, дальше — месяцы, дальше — годы с остатком месяцев. Месяц считается
 * как 30 суток: календарная арифметика ради подписи была бы дороже, чем сама
 * подпись.
 *
 * <p>Это подпись, а не правило: никакое право от стажа не зависит, поэтому его
 * считает клиент. Будущая дата (сбитые часы) не даёт отрицательного стажа.
 */
export function formatTenure(iso: string | null, now = Date.now()): string {
  if (!iso) {
    return '';
  }
  const from = new Date(iso).getTime();
  if (Number.isNaN(from)) {
    return '';
  }
  const days = Math.floor((now - from) / DAY_MS);
  if (days < 1) {
    return 'меньше дня';
  }
  if (days < 31) {
    return `${days} ${plural(days, 'день', 'дня', 'дней')}`;
  }
  const months = Math.floor(days / 30);
  if (months < 12) {
    return `${months} ${plural(months, 'месяц', 'месяца', 'месяцев')}`;
  }
  const years = Math.floor(months / 12);
  const restMonths = months % 12;
  const yearsText = `${years} ${plural(years, 'год', 'года', 'лет')}`;
  return restMonths > 0
    ? `${yearsText} ${restMonths} ${plural(restMonths, 'месяц', 'месяца', 'месяцев')}`
    : yearsText;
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
