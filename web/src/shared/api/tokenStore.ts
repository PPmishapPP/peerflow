/**
 * Хранилище токена между перезагрузками страницы (`BR-WEB-4`).
 *
 * <p>Место хранения решает выбор «запомнить меня» при входе. С запоминанием
 * токен лежит в `localStorage` и переживает закрытие браузера; без запоминания —
 * в `sessionStorage`, то есть живёт до закрытия вкладки. У каждой вкладки своё
 * `sessionStorage`, поэтому вход без запоминания не переносится в новую
 * вкладку — это осознанный предел, а не дефект: серверных сессий нет.
 *
 * <p>`read()` смотрит оба хранилища: место хранения — следствие выбора при
 * входе, а не состояние, которое надо помнить отдельно.
 */

const TOKEN_KEY = 'peerflow.token';

export interface TokenStore {
  read(): string | null;
  /**
   * Сохраняет токен, выбрав хранилище.
   *
   * @param token    значение для заголовка `Authorization`
   * @param remember переживает ли сессия закрытие браузера
   */
  write(token: string, remember: boolean): void;
  clear(): void;
}

function readFrom(storage: Storage): string | null {
  try {
    return storage.getItem(TOKEN_KEY);
  } catch {
    // Приватный режим может запрещать хранилище: тогда живём без сессии.
    return null;
  }
}

function writeTo(storage: Storage, token: string): void {
  try {
    storage.setItem(TOKEN_KEY, token);
  } catch {
    // Сохранить не удалось — запросы этого жизненного цикла всё равно уйдут
    // с токеном из памяти.
  }
}

function clearFrom(storage: Storage): void {
  try {
    storage.removeItem(TOKEN_KEY);
  } catch {
    // Нечего очищать.
  }
}

export const browserTokenStore: TokenStore = {
  read() {
    return readFrom(window.localStorage) ?? readFrom(window.sessionStorage);
  },
  write(token, remember) {
    // Пишем только в одно место: иначе выход не смог бы отличить, что чистить.
    clearFrom(window.localStorage);
    clearFrom(window.sessionStorage);
    writeTo(remember ? window.localStorage : window.sessionStorage, token);
  },
  clear() {
    clearFrom(window.localStorage);
    clearFrom(window.sessionStorage);
  },
};

/** Хранилище в памяти — для тестов и окружений без `localStorage`. */
export interface MemoryTokenStore extends TokenStore {
  /** В каком режиме сохранён токен; `null` — ничего не сохранено. */
  isRemembered(): boolean | null;
}

export function createMemoryTokenStore(initial: string | null = null): MemoryTokenStore {
  let token = initial;
  let remembered: boolean | null = null;
  return {
    read: () => token,
    write(next, remember) {
      token = next;
      remembered = remember;
    },
    clear() {
      token = null;
      remembered = null;
    },
    isRemembered: () => remembered,
  };
}
