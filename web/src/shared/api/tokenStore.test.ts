import { describe, expect, it } from 'vitest';
import { browserTokenStore, createMemoryTokenStore } from './tokenStore';

/**
 * Место хранения токена (`BR-WEB-4`).
 *
 * <p>Галочка «запомнить меня» решает не только срок токена на сервере, но и
 * хранилище в браузере: с галочкой — `localStorage` (переживает браузер), без
 * неё — `sessionStorage` (живёт до закрытия вкладки). Здесь проверяется именно
 * это соответствие, иначе выбор человека терялся бы на клиенте.
 */
describe('хранилище токена', () => {
  it('с запоминанием кладёт токен в localStorage', () => {
    browserTokenStore.clear();

    browserTokenStore.write('token-1', true);

    expect(window.localStorage.getItem('peerflow.token')).toBe('token-1');
    expect(window.sessionStorage.getItem('peerflow.token')).toBeNull();
    browserTokenStore.clear();
  });

  it('без запоминания кладёт токен в sessionStorage', () => {
    browserTokenStore.clear();

    browserTokenStore.write('token-2', false);

    expect(window.sessionStorage.getItem('peerflow.token')).toBe('token-2');
    expect(window.localStorage.getItem('peerflow.token')).toBeNull();
    browserTokenStore.clear();
  });

  it('читает токен из любого хранилища', () => {
    browserTokenStore.clear();
    window.localStorage.setItem('peerflow.token', 'from-local');
    expect(browserTokenStore.read()).toBe('from-local');

    browserTokenStore.clear();
    window.sessionStorage.setItem('peerflow.token', 'from-session');
    expect(browserTokenStore.read()).toBe('from-session');

    browserTokenStore.clear();
    expect(browserTokenStore.read()).toBeNull();
  });

  it('новая запись не оставляет токен в двух местах сразу', () => {
    // Иначе выход не смог бы отличить, что чистить, а старая сессия ожила бы.
    browserTokenStore.write('remembered', true);
    browserTokenStore.write('not-remembered', false);

    expect(window.localStorage.getItem('peerflow.token')).toBeNull();
    expect(window.sessionStorage.getItem('peerflow.token')).toBe('not-remembered');
    expect(browserTokenStore.read()).toBe('not-remembered');
    browserTokenStore.clear();
  });

  it('очистка убирает токен из обоих хранилищ', () => {
    window.localStorage.setItem('peerflow.token', 'a');
    window.sessionStorage.setItem('peerflow.token', 'b');

    browserTokenStore.clear();

    expect(browserTokenStore.read()).toBeNull();
  });

  it('запись в памяти запоминает режим сохранения', () => {
    const store = createMemoryTokenStore();

    store.write('token', false);
    expect(store.read()).toBe('token');
    expect(store.isRemembered()).toBe(false);

    store.clear();
    expect(store.read()).toBeNull();
    expect(store.isRemembered()).toBeNull();
  });
});
