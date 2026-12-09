import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { ApiError } from '../../shared/api/client';
import { RegisterScreen, validateRegistration } from './RegisterScreen';

/** jsdom-овский `Blob` не умеет `text()` — читаем через `FileReader`. */
function blobText(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(reader.error);
    reader.readAsText(blob);
  });
}

/**
 * Регистрация (`BR-JOIN-1`, `BR-WEB-7`): клиент повторяет те же границы, что
 * сервер, и не отправляет заведомо неверную форму. Фото уходит одной
 * multipart-формой, отдельного вызова для него нет.
 */
describe('регистрация', () => {
  it('проверяет те же правила, что сервер', () => {
    expect(validateRegistration({ login: 'ab', password: 'secret123', displayName: 'Анна' })).toContain(
      'от 3 до 64',
    );
    expect(
      validateRegistration({ login: 'анна', password: 'secret123', displayName: 'Анна' }),
    ).toContain('латиницу');
    expect(validateRegistration({ login: 'anna', password: 'short', displayName: 'Анна' })).toContain(
      'от 8 до 72',
    );
    expect(validateRegistration({ login: 'anna', password: 'secret123', displayName: ' ' })).toContain(
      'Укажите имя',
    );
    expect(validateRegistration({ login: 'anna', password: 'secret123', displayName: 'Анна' })).toBeNull();
  });

  it('неверная форма не уходит на сервер', async () => {
    const register = vi.fn();
    renderScreen(<RegisterScreen />, { token: null, api: { register } });

    await userEvent.type(screen.getByLabelText('Логин'), 'anna');
    await userEvent.type(screen.getByLabelText('Пароль'), 'short');
    await userEvent.type(screen.getByLabelText('Имя'), 'Анна');
    await userEvent.click(screen.getByRole('button', { name: 'Зарегистрироваться' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('от 8 до 72');
    expect(register).not.toHaveBeenCalled();
  });

  it('отправляет фото вместе с текстом одной формой', async () => {
    const register = vi.fn().mockResolvedValue({
      token: 'token-1',
      expiresAt: '2026-12-01T00:00:00Z',
      userId: 'u1',
      login: 'anna',
      displayName: 'Анна',
      member: false,
      communityId: 'c1',
    });
    renderScreen(<RegisterScreen />, { token: null, api: { register } });

    await userEvent.type(screen.getByLabelText('Логин'), 'anna');
    await userEvent.type(screen.getByLabelText('Пароль'), 'secret123');
    await userEvent.type(screen.getByLabelText('Имя'), 'Анна');
    await userEvent.upload(
      screen.getByLabelText('Фото'),
      new File(['image'], 'avatar.png', { type: 'image/png' }),
    );
    await userEvent.click(screen.getByRole('button', { name: 'Зарегистрироваться' }));

    expect(await screen.findByLabelText('Логин')).toBeInTheDocument();
    const form = register.mock.calls[0]?.[0] as FormData;
    expect(form.get('avatar')).toBeInstanceOf(File);
    expect(form.get('request')).toBeInstanceOf(Blob);
    // Галочка «Запомнить меня» нажата по умолчанию (`BR-WEB-4`).
    const json = JSON.parse(await blobText(form.get('request') as Blob)) as { rememberMe: boolean };
    expect(json.rememberMe).toBe(true);
  });

  it('снятая галочка регистрирует без запоминания', async () => {
    const register = vi.fn().mockResolvedValue({
      token: 'token-1',
      expiresAt: '2026-12-01T00:00:00Z',
      userId: 'u1',
      login: 'anna',
      displayName: 'Анна',
      member: false,
      communityId: 'c1',
    });
    renderScreen(<RegisterScreen />, { token: null, api: { register } });

    await userEvent.type(screen.getByLabelText('Логин'), 'anna');
    await userEvent.type(screen.getByLabelText('Пароль'), 'secret123');
    await userEvent.type(screen.getByLabelText('Имя'), 'Анна');
    await userEvent.click(screen.getByLabelText('Запомнить меня'));
    await userEvent.click(screen.getByRole('button', { name: 'Зарегистрироваться' }));

    expect(await screen.findByLabelText('Логин')).toBeInTheDocument();
    const form = register.mock.calls[0]?.[0] as FormData;
    const json = JSON.parse(await blobText(form.get('request') as Blob)) as { rememberMe: boolean };
    expect(json.rememberMe).toBe(false);
  });

  it('отказ сервера (например, занятый логин) показан текстом', async () => {
    const register = vi
      .fn()
      .mockRejectedValue(new ApiError(409, 'Логин уже занят'));
    renderScreen(<RegisterScreen />, { token: null, api: { register } });

    await userEvent.type(screen.getByLabelText('Логин'), 'anna');
    await userEvent.type(screen.getByLabelText('Пароль'), 'secret123');
    await userEvent.type(screen.getByLabelText('Имя'), 'Анна');
    await userEvent.click(screen.getByRole('button', { name: 'Зарегистрироваться' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Логин уже занят');
  });
});
