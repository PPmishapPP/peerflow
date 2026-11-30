import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, Field, TextArea, TextInput } from '../../shared/ui/components';
import { ApiError } from '../../shared/api/client';
import { formatDateTime } from '../../shared/format';
import type { JoinRequestStatus } from '../../shared/api/types';

const statusLabel: Record<JoinRequestStatus, string> = {
  PENDING: 'На рассмотрении',
  ACCEPTED: 'Принята',
  REJECTED: 'Отклонена',
};

/**
 * Своя заявка на вступление (`BR-JOIN-4`).
 *
 * <p>Экран один для трёх состояний: заявки ещё нет, она на рассмотрении,
 * решение принято. Повторно подать заявку поверх ожидающей нельзя — сервер
 * ответит `409`, и это же правило видно на экране.
 */
export function JoinScreen() {
  const { api, signOut } = useSession();
  const queryClient = useQueryClient();
  const [about, setAbout] = useState('');
  const [avatar, setAvatar] = useState<File | null>(null);
  const [error, setError] = useState<string | null>(null);

  const mine = useQuery({
    queryKey: ['join-requests', 'mine'],
    queryFn: () => api.myJoinRequest(),
  });

  const submit = useMutation({
    mutationFn: async () => {
      const form = new FormData();
      form.append(
        'request',
        new Blob([JSON.stringify({ about: about.trim() })], { type: 'application/json' }),
      );
      if (avatar) {
        form.append('avatar', avatar, avatar.name);
      }
      return api.submitJoinRequest(form);
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['join-requests'] });
    },
    onError: (caught) => {
      setError(caught instanceof ApiError ? caught.message : 'Не удалось отправить заявку.');
    },
  });

  const request = mine.data ?? null;

  if (mine.isLoading) {
    return <p className="muted">Проверяем заявку…</p>;
  }

  if (mine.isError) {
    return (
      <Alert tone="error">
        Не удалось получить заявку. Проверьте соединение и обновите страницу.
      </Alert>
    );
  }

  if (request && request.status !== 'REJECTED') {
    return (
      <div className="screen">
        <header className="screen-header">
          <h1>Заявка в сообщество</h1>
          <div className="screen-header-actions">
            <Button variant="ghost" onClick={signOut}>
              Выйти
            </Button>
          </div>
        </header>
        <div className="card stack">
          <span className={`badge ${request.status === 'ACCEPTED' ? 'badge-success' : 'badge-warning'}`}>
            {statusLabel[request.status]}
          </span>
          {request.status === 'PENDING' ? (
            <p>
              Сообщество голосует по вашей заявке. Доступ к контенту появится после приёма;
              страницу можно обновить позже.
            </p>
          ) : (
            <p>Вы приняты. Обновите страницу, чтобы начать работу.</p>
          )}
          <p className="small muted">Подана {formatDateTime(request.createdAt)}</p>
          <p className="small">
            За приём: {request.accepts} из {request.required} нужных голосов.
          </p>
        </div>
      </div>
    );
  }

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Заявка в сообщество</h1>
        <div className="screen-header-actions">
          <Button variant="ghost" onClick={signOut}>
            Выйти
          </Button>
        </div>
      </header>

      {request?.status === 'REJECTED' && (
        <Alert tone="warning">
          Предыдущую заявку отклонили {request.decidedAt ? formatDateTime(request.decidedAt) : ''}.
          Можно рассказать о себе заново и подать ещё раз.
        </Alert>
      )}

      <form
        className="card stack"
        onSubmit={(event) => {
          event.preventDefault();
          setError(null);
          if (!about.trim()) {
            setError('Расскажите о себе — без этого сообщество не сможет решить');
            return;
          }
          submit.mutate();
        }}
        noValidate
      >
        {error && <Alert tone="error">{error}</Alert>}
        <p className="muted">
          Заявку рассматривают действующие члены сообщества. Расскажите, кто вы и почему хотите
          участвовать.
        </p>
        <Field id="join-about" label="О себе">
          {({ id }) => (
            <TextArea
              id={id}
              name="about"
              value={about}
              onChange={(event) => setAbout(event.target.value)}
            />
          )}
        </Field>
        <Field id="join-avatar" label="Фото" hint="Необязательно: png, jpg или webp до 5 МБ">
          {({ id }) => (
            <TextInput
              id={id}
              name="avatar"
              type="file"
              accept="image/png,image/jpeg,image/webp"
              onChange={(event) => setAvatar(event.target.files?.[0] ?? null)}
            />
          )}
        </Field>
        <Button type="submit" variant="primary" disabled={submit.isPending}>
          {submit.isPending ? 'Отправляем…' : 'Подать заявку'}
        </Button>
      </form>
    </div>
  );
}
