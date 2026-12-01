/**
 * Общий склад ссылок на фото людей (`BR-WEB-12`, `BR-PRIV-1`).
 *
 * <p>Фото отдаётся только по токену, поэтому каждая картинка — отдельный
 * запрос и `objectURL`. Без общего склада ветка обсуждения из двадцати
 * сообщений одного автора сделала бы двадцать запросов, а каждое
 * перемонтирование карточки — ещё столько же. Здесь один файл запрашивается
 * один раз на ключ, а все карточки берут готовую ссылку.
 *
 * <p>Ссылка живёт до выхода из сессии: `objectURL` освобождается
 * {@link clearAvatarCache}. Так экран не мигает инициалами при прокрутке, а
 * после выхода данные прошлого человека не остаются в памяти (`BR-WEB-4`).
 *
 * <p>Ключ включает ревизию файла: после замены фото путь меняется, и старый
 * кадр из склада больше не используется.
 */

type Status = 'loading' | 'ready' | 'failed';

interface Entry {
  status: Status;
  url: string | null;
  error: boolean;
}

/** Сколько ссылок держим: хватает на прокрученный список, но не на всю базу. */
const MAX_ENTRIES = 200;

const entries = new Map<string, Entry>();
const loading = new Map<string, Promise<void>>();
const listeners = new Map<string, Set<() => void>>();

function notify(key: string) {
  listeners.get(key)?.forEach((listener) => listener());
}

function remember(key: string, entry: Entry) {
  entries.set(key, entry);
  // Старые записи вытесняются: браузер не должен копить кадры бесконечно.
  while (entries.size > MAX_ENTRIES) {
    const oldest = entries.keys().next().value as string | undefined;
    if (oldest === undefined) {
      break;
    }
    release(oldest);
  }
}

function release(key: string) {
  const entry = entries.get(key);
  if (entry?.url) {
    URL.revokeObjectURL(entry.url);
  }
  entries.delete(key);
  loading.delete(key);
}

/**
 * Подписка на появление ссылки. Возвращает отписку.
 *
 * <p>Совместима с `useSyncExternalStore`: карточка перерисовывается, когда
 * файл догрузился или стало понятно, что его нет.
 */
export function subscribeAvatar(key: string, listener: () => void): () => void {
  const set = listeners.get(key) ?? new Set<() => void>();
  set.add(listener);
  listeners.set(key, set);
  return () => {
    set.delete(listener);
    if (set.size === 0) {
      listeners.delete(key);
    }
  };
}

/** Готовая ссылка или `null`, если фото ещё грузится либо его нет. */
export function avatarUrl(key: string): string | null {
  return entries.get(key)?.url ?? null;
}

/**
 * Начинает загрузку, если по ключу ещё ничего не запрашивали.
 *
 * <p>Повторные вызовы переиспользуют тот же запрос: двадцать карточек одного
 * автора дают один запрос, а не двадцать.
 *
 * @param key    ключ файла: вид записи, человек и ревизия
 * @param loader откуда взять файл
 */
export function ensureAvatar(key: string, loader: () => Promise<Blob>): void {
  if (entries.has(key) || loading.has(key)) {
    return;
  }
  remember(key, { status: 'loading', url: null, error: false });
  const request = loader()
    .then((blob) => {
      remember(key, { status: 'ready', url: URL.createObjectURL(blob), error: false });
    })
    .catch(() => {
      // Файла нет или нет доступа: карточка покажет инициалы (`BR-WEB-12`).
      remember(key, { status: 'failed', url: null, error: true });
    })
    .finally(() => {
      loading.delete(key);
      notify(key);
    });
  loading.set(key, request);
}

/** Ошибка загрузки уже известна: запрашивать повторно не нужно. */
export function avatarFailed(key: string): boolean {
  return entries.get(key)?.error === true;
}

/**
 * Ключ фото профиля. Ревизия — путь файла из ответа сервера.
 */
export function userAvatarKey(userId: string, revision?: string | null): string {
  return revision ? `user:${userId}:${revision}` : `user:${userId}`;
}

/** Ключ фото из заявки: до приёма оно принадлежит заявке, а не профилю. */
export function joinRequestAvatarKey(requestId: string): string {
  return `join-request:${requestId}`;
}

/**
 * Забывает все ссылки: вызывается при выходе, чтобы следующий вошедший не
 * увидел фото прошлого человека (`BR-WEB-4`), и в тестах между случаями.
 */
export function clearAvatarCache(): void {
  for (const key of [...entries.keys()]) {
    release(key);
  }
}
