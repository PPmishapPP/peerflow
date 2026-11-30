import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, Field, TextArea, TextInput } from '../../shared/ui/components';
import { ApiError } from '../../shared/api/client';

/**
 * Клиентские подсказки тех же правил, что проверяет сервер
 * (`RegisterRequest`): ошибку видно до отправки, но окончательное слово —
 * за сервером.
 */
export function validateRegistration(input: {
  login: string;
  password: string;
  displayName: string;
}): string | null {
  const login = input.login.trim();
  if (login.length < 3 || login.length > 64) {
    return 'Логин должен быть от 3 до 64 символов';
  }
  if (!/^[A-Za-z0-9._-]+$/.test(login)) {
    return 'Логин может содержать только латиницу, цифры, точку, дефис и подчёркивание';
  }
  if (input.password.length < 8 || input.password.length > 72) {
    return 'Пароль должен быть от 8 до 72 символов';
  }
  if (!input.displayName.trim()) {
    return 'Укажите имя — его видят другие члены сообщества';
  }
  return null;
}

/**
 * Регистрация (`BR-JOIN-1`, `BR-JOIN-4`).
 *
 * <p>Фото необязательно и уходит вместе с текстом одной multipart-формой:
 * аккаунт не должен остаться без аватара из-за второго неудачного вызова.
 * Пока сервер не отдаёт файл аватара, в карточках показываются инициалы.
 */
export function RegisterScreen() {
  const { api, signedIn } = useSession();
  const navigate = useNavigate();
  const [login, setLogin] = useState('');
  const [password, setPassword] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [about, setAbout] = useState('');
  const [avatar, setAvatar] = useState<File | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    setError(null);
    const problem = validateRegistration({ login, password, displayName });
    if (problem) {
      setError(problem);
      return;
    }
    const form = new FormData();
    form.append(
      'request',
      new Blob(
        [
          JSON.stringify({
            login: login.trim(),
            password,
            displayName: displayName.trim(),
            about: about.trim() || null,
          }),
        ],
        { type: 'application/json' },
      ),
    );
    if (avatar) {
      form.append('avatar', avatar, avatar.name);
    }
    setBusy(true);
    try {
      const auth = await api.register(form);
      await signedIn(auth.token);
      navigate('/', { replace: true });
    } catch (caught) {
      setError(caught instanceof ApiError ? caught.message : 'Не удалось зарегистрироваться.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="center-screen">
      <div className="card auth-card stack">
        <h1>Регистрация</h1>
        <form className="stack" onSubmit={submit} noValidate>
          {error && <Alert tone="error">{error}</Alert>}
          <Field id="reg-login" label="Логин" hint="Латиница, цифры, точка, дефис, подчёркивание">
            {({ id, describedBy }) => (
              <TextInput
                id={id}
                name="login"
                autoComplete="username"
                aria-describedby={describedBy}
                value={login}
                onChange={(event) => setLogin(event.target.value)}
              />
            )}
          </Field>
          <Field id="reg-password" label="Пароль" hint="От 8 символов">
            {({ id, describedBy }) => (
              <TextInput
                id={id}
                name="password"
                type="password"
                autoComplete="new-password"
                aria-describedby={describedBy}
                value={password}
                onChange={(event) => setPassword(event.target.value)}
              />
            )}
          </Field>
          <Field id="reg-name" label="Имя">
            {({ id }) => (
              <TextInput
                id={id}
                name="displayName"
                autoComplete="name"
                value={displayName}
                onChange={(event) => setDisplayName(event.target.value)}
              />
            )}
          </Field>
          <Field id="reg-about" label="О себе" hint="Это увидит сообщество при рассмотрении заявки">
            {({ id, describedBy }) => (
              <TextArea
                id={id}
                name="about"
                aria-describedby={describedBy}
                value={about}
                onChange={(event) => setAbout(event.target.value)}
              />
            )}
          </Field>
          <Field id="reg-avatar" label="Фото" hint="Необязательно: png, jpg или webp до 5 МБ">
            {({ id, describedBy }) => (
              <TextInput
                id={id}
                name="avatar"
                type="file"
                accept="image/png,image/jpeg,image/webp"
                aria-describedby={describedBy}
                onChange={(event) => setAvatar(event.target.files?.[0] ?? null)}
              />
            )}
          </Field>
          <Button type="submit" variant="primary" block disabled={busy}>
            {busy ? 'Создаём аккаунт…' : 'Зарегистрироваться'}
          </Button>
        </form>
        <p className="small muted">
          Уже есть аккаунт? <Link to="/login">Войти</Link>
        </p>
      </div>
    </div>
  );
}
