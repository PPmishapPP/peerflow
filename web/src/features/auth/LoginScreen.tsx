import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, Checkbox, Field, TextInput } from '../../shared/ui/components';
import { ApiError } from '../../shared/api/client';

/**
 * Вход по логину и паролю (`BR-JOIN-1`).
 *
 * <p>Неверная пара даёт один и тот же ответ, поэтому и подсказка одна: «не
 * подошли логин или пароль». Разделять её на клиенте незачем — сервер
 * специально не говорит, что именно неверно.
 */
export function LoginScreen() {
  const { api, signedIn, endedReason } = useSession();
  const navigate = useNavigate();
  const [login, setLogin] = useState('');
  const [password, setPassword] = useState('');
  // Нажата по умолчанию: убирать разлогин по времени — то, зачем сюда пришли;
  // снимают её осознанно, когда заходят с чужого компьютера (`BR-WEB-4`).
  const [remember, setRemember] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    setError(null);
    if (!login.trim() || !password) {
      setError('Укажите логин и пароль');
      return;
    }
    setBusy(true);
    try {
      const auth = await api.login(login.trim(), password, remember);
      await signedIn(auth.token, remember);
      navigate('/', { replace: true });
    } catch (caught) {
      setError(caught instanceof ApiError ? caught.message : 'Не удалось войти. Проверьте соединение.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="center-screen">
      <div className="card auth-card stack">
        <div className="stack">
          <h1>PeerFlow</h1>
          <p className="muted">
            Сообщество без постоянного лидера: вместе решаем, что делать, кто исполняет и
            достаточно ли хорошо сделано.
          </p>
        </div>
        <form className="stack" onSubmit={submit} noValidate>
          {endedReason && !error && <Alert tone="warning">{endedReason}</Alert>}
          {error && <Alert tone="error">{error}</Alert>}
          <Field id="login" label="Логин">
            {({ id }) => (
              <TextInput
                id={id}
                name="login"
                autoComplete="username"
                value={login}
                onChange={(event) => setLogin(event.target.value)}
              />
            )}
          </Field>
          <Field id="password" label="Пароль">
            {({ id }) => (
              <TextInput
                id={id}
                name="password"
                type="password"
                autoComplete="current-password"
                value={password}
                onChange={(event) => setPassword(event.target.value)}
              />
            )}
          </Field>
          <Checkbox
            id="remember-me"
            label="Запомнить меня"
            hint="Не выходить при закрытии браузера"
            checked={remember}
            onChange={(event) => setRemember(event.target.checked)}
          />
          <Button type="submit" variant="primary" block disabled={busy}>
            {busy ? 'Входим…' : 'Войти'}
          </Button>
        </form>
        <p className="small muted">
          Нет аккаунта? <Link to="/register">Зарегистрироваться</Link>
        </p>
      </div>
    </div>
  );
}
