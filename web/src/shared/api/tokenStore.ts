/**
 * Хранилище токена между перезагрузками страницы (`BR-WEB-4`).
 *
 * <p>`localStorage`, а не `sessionStorage`: человек остаётся в системе при
 * закрытии вкладки, как и в Android-приложении. Выход чистит запись.
 */

const TOKEN_KEY = 'peerflow.token';

export interface TokenStore {
  read(): string | null;
  write(token: string): void;
  clear(): void;
}

export const browserTokenStore: TokenStore = {
  read() {
    try {
      return window.localStorage.getItem(TOKEN_KEY);
    } catch {
      // Приватный режим может запрещать хранилище: тогда живём без сессии.
      return null;
    }
  },
  write(token) {
    try {
      window.localStorage.setItem(TOKEN_KEY, token);
    } catch {
      // Сохранить не удалось — запросы этого жизненного цикла всё равно уйдут
      // с токеном из памяти.
    }
  },
  clear() {
    try {
      window.localStorage.removeItem(TOKEN_KEY);
    } catch {
      // Нечего очищать.
    }
  },
};

/** Хранилище в памяти — для тестов и окружений без `localStorage`. */
export function createMemoryTokenStore(initial: string | null = null): TokenStore {
  let token = initial;
  return {
    read: () => token,
    write(next) {
      token = next;
    },
    clear() {
      token = null;
    },
  };
}
