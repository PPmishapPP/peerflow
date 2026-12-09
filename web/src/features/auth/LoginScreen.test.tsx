import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { ApiError } from '../../shared/api/client';
import { LoginScreen } from './LoginScreen';

/**
 * Вход (`BR-JOIN-1`): пустые поля не уходят на сервер, отказ сервера
 * показывается его же текстом.
 */
describe('вход', () => {
  it('без логина и пароля не отправляет запрос', async () => {
    const login = vi.fn();
    renderScreen(<LoginScreen />, { token: null, api: { login } });

    await userEvent.click(screen.getByRole('button', { name: 'Войти' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Укажите логин и пароль');
    expect(login).not.toHaveBeenCalled();
  });

  it('показывает текст отказа сервера, а не код ответа', async () => {
    const login = vi.fn().mockRejectedValue(new ApiError(401, 'Не подошли логин или пароль'));
    renderScreen(<LoginScreen />, { token: null, api: { login } });

    await userEvent.type(screen.getByLabelText('Логин'), 'anna');
    await userEvent.type(screen.getByLabelText('Пароль'), 'secret123');
    await userEvent.click(screen.getByRole('button', { name: 'Войти' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Не подошли логин или пароль');
  });

  it('после истёкшей сессии экран входа объясняет, что произошло', async () => {
    // `BR-WEB-4`: человека не просто выкидывает на вход, а говорят почему.
    renderScreen(<LoginScreen />, {
      route: '/login',
      api: { me: vi.fn().mockRejectedValue(new ApiError(401, 'Требуется вход')) },
    });

    expect(await screen.findByRole('status')).toHaveTextContent('Сессия истекла');
  });

  it('успешный вход сохраняет токен', async () => {
    const login = vi.fn().mockResolvedValue({
      token: 'token-1',
      expiresAt: '2026-12-01T00:00:00Z',
      userId: 'u1',
      login: 'anna',
      displayName: 'Анна',
      member: true,
      communityId: 'c1',
    });
    const { tokenStore } = renderScreen(<LoginScreen />, { token: null, api: { login } });

    await userEvent.type(screen.getByLabelText('Логин'), ' anna ');
    await userEvent.type(screen.getByLabelText('Пароль'), 'secret123');
    await userEvent.click(screen.getByRole('button', { name: 'Войти' }));

    // Пробелы по краям обрезаны до отправки — логин уходит как есть.
    // Галочка «Запомнить меня» нажата по умолчанию, поэтому флаг `true`.
    expect(login).toHaveBeenCalledWith('anna', 'secret123', true);
    expect(tokenStore.read()).toBe('token-1');
    // Вход с галочкой держит токен так, что он переживёт браузер.
    expect(tokenStore.isRemembered()).toBe(true);
  });

  it('снятая галочка отправляет отказ от запоминания', async () => {
    // `BR-WEB-4`: без галочки сессия не должна переживать закрытие вкладки.
    const login = vi.fn().mockResolvedValue({
      token: 'token-2',
      expiresAt: '2026-12-01T00:00:00Z',
      userId: 'u1',
      login: 'anna',
      displayName: 'Анна',
      member: true,
      communityId: 'c1',
    });
    const { tokenStore } = renderScreen(<LoginScreen />, { token: null, api: { login } });

    await userEvent.type(screen.getByLabelText('Логин'), 'anna');
    await userEvent.type(screen.getByLabelText('Пароль'), 'secret123');
    await userEvent.click(screen.getByLabelText('Запомнить меня'));
    await userEvent.click(screen.getByRole('button', { name: 'Войти' }));

    expect(login).toHaveBeenCalledWith('anna', 'secret123', false);
    // Без галочки токен живёт до закрытия вкладки.
    expect(tokenStore.isRemembered()).toBe(false);
  });
});
