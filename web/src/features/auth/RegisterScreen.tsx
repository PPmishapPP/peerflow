import { useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { useForm } from 'react-hook-form';
import { Link, useNavigate } from 'react-router-dom';
import { z } from 'zod';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, Checkbox, Field, TextArea, TextInput } from '../../shared/ui/components';
import { AvatarPicker } from '../../shared/ui/AvatarPicker';
import { ApiError } from '../../shared/api/client';

/**
 * Клиентские подсказки тех же правил, что проверяет сервер
 * (`RegisterRequest`): ошибку видно до отправки, но окончательное слово —
 * за сервером.
 *
 * <p>Правила записаны один раз — схемой ниже. Форма берёт из неё живую
 * проверку по каждому полю, а `validateRegistration` — тот же ответ строкой
 * для мест, где форма не нужна. Тексты совпадают с серверными: человек не
 * должен видеть две разные формулировки одного правила.
 */
export const registrationSchema = z.object({
  login: z
    .string()
    .refine((value) => {
      const trimmed = value.trim();
      return trimmed.length >= 3 && trimmed.length <= 64;
    }, 'Логин должен быть от 3 до 64 символов')
    .refine(
      (value) => /^[A-Za-z0-9._-]+$/.test(value.trim()),
      'Логин может содержать только латиницу, цифры, точку, дефис и подчёркивание',
    ),
  password: z
    .string()
    .refine(
      (value) => value.length >= 8 && value.length <= 72,
      'Пароль должен быть от 8 до 72 символов',
    ),
  displayName: z
    .string()
    .refine((value) => value.trim().length > 0, 'Укажите имя — его видят другие члены сообщества'),
  /** Необязательно: пустая строка и `null` для сервера — одно и то же. */
  about: z.string().optional(),
});

/** Значения полей формы — выводятся из схемы, а не пишутся второй раз. */
export type RegistrationForm = z.infer<typeof registrationSchema>;

/** Тот же разбор, что делает форма, но ответом строкой: первая ошибка или `null`. */
export function validateRegistration(input: {
  login: string;
  password: string;
  displayName: string;
}): string | null {
  const result = registrationSchema.safeParse(input);
  if (result.success) {
    return null;
  }
  return result.error.issues[0]?.message ?? 'Проверьте поля формы';
}

/**
 * Регистрация (`BR-JOIN-1`, `BR-JOIN-4`).
 *
 * <p>Фото необязательно и уходит вместе с текстом одной multipart-формой:
 * аккаунт не должен остаться без аватара из-за второго неудачного вызова.
 * Область на фото выбирается до отправки (`BR-WEB-9`), поэтому на сервер
 * приходит уже кадр, а не исходный снимок.
 */
export function RegisterScreen() {
  const { api, signedIn } = useSession();
  const navigate = useNavigate();
  // Файл не входит в правила полей: он либо выбран, либо нет. Держим его
  // отдельно от формы, чтобы схема осталась описанием того, что проверяется.
  const [avatar, setAvatar] = useState<File | null>(null);
  const [serverError, setServerError] = useState<string | null>(null);
  // Нажата по умолчанию — как и на входе (`BR-WEB-4`).
  const [remember, setRemember] = useState(true);
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<RegistrationForm>({
    resolver: zodResolver(registrationSchema),
    defaultValues: { login: '', password: '', displayName: '', about: '' },
  });

  const submit = handleSubmit(async (values) => {
    setServerError(null);
    const form = new FormData();
    form.append(
      'request',
      new Blob(
        [
          JSON.stringify({
            login: values.login.trim(),
            password: values.password,
            displayName: values.displayName.trim(),
            about: values.about?.trim() || null,
            rememberMe: remember,
          }),
        ],
        { type: 'application/json' },
      ),
    );
    if (avatar) {
      form.append('avatar', avatar, avatar.name);
    }
    try {
      const auth = await api.register(form);
      await signedIn(auth.token, remember);
      navigate('/', { replace: true });
    } catch (caught) {
      setServerError(
        caught instanceof ApiError ? caught.message : 'Не удалось зарегистрироваться.',
      );
    }
  });

  return (
    <div className="center-screen">
      <div className="card auth-card stack">
        <h1>Регистрация</h1>
        <form className="stack" onSubmit={submit} noValidate>
          {serverError && <Alert tone="error">{serverError}</Alert>}
          <Field
            id="reg-login"
            label="Логин"
            hint="Латиница, цифры, точка, дефис, подчёркивание"
            error={errors.login?.message}
          >
            {({ id, describedBy }) => (
              <TextInput
                id={id}
                autoComplete="username"
                aria-describedby={describedBy}
                invalid={Boolean(errors.login)}
                {...register('login')}
              />
            )}
          </Field>
          <Field
            id="reg-password"
            label="Пароль"
            hint="От 8 символов"
            error={errors.password?.message}
          >
            {({ id, describedBy }) => (
              <TextInput
                id={id}
                type="password"
                autoComplete="new-password"
                aria-describedby={describedBy}
                invalid={Boolean(errors.password)}
                {...register('password')}
              />
            )}
          </Field>
          <Field id="reg-name" label="Имя" error={errors.displayName?.message}>
            {({ id, describedBy }) => (
              <TextInput
                id={id}
                autoComplete="name"
                aria-describedby={describedBy}
                invalid={Boolean(errors.displayName)}
                {...register('displayName')}
              />
            )}
          </Field>
          <Field id="reg-about" label="О себе" hint="Это увидит сообщество при рассмотрении заявки">
            {({ id, describedBy }) => (
              <TextArea id={id} aria-describedby={describedBy} {...register('about')} />
            )}
          </Field>
          <AvatarPicker onChange={setAvatar} disabled={isSubmitting} />
          <Checkbox
            id="reg-remember-me"
            label="Запомнить меня"
            hint="Не выходить при закрытии браузера"
            checked={remember}
            onChange={(event) => setRemember(event.target.checked)}
          />
          <Button type="submit" variant="primary" block disabled={isSubmitting}>
            {isSubmitting ? 'Создаём аккаунт…' : 'Зарегистрироваться'}
          </Button>
        </form>
        <p className="small muted">
          Уже есть аккаунт? <Link to="/login">Войти</Link>
        </p>
      </div>
    </div>
  );
}
