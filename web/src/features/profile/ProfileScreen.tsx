import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { AvatarPicker } from '../../shared/ui/AvatarPicker';
import {
  Alert,
  Avatar,
  Button,
  ErrorState,
  Field,
  Skeleton,
  TextArea,
  TextInput,
} from '../../shared/ui/components';
import { formatDateTime, formatMoney, formatSpan } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { useAvatarUrl } from '../../shared/ui/useAvatarUrl';
import { ReputationShowcase } from '../reputation/ReputationShowcase';

/**
 * Профиль (`BR-REP-2`, `BR-LEGIT-3`, `BR-WEB-10`, `BR-WEB-11`).
 *
 * <p>Экран показывает один момент времени: профиль, репутация, передачи
 * доверия, свои голоса по открытым предложениям и задачи с мандатом лидера
 * приходят одним ответом (`BR-WEB-11`). Отдельные запросы по блокам дали бы
 * четыре разных момента, и список голосов мог бы разойтись со сроками.
 *
 * <p>Репутация показана записями, а сумма — её сводкой (`BR-RECOG-4`), и рядом
 * стоит свой запас признания (`BR-RECOG-2`): сколько осталось и сколько
 * возвращается за сутки.
 *
 * <p>Стадии, состояния голосования и оставшееся время — ответ сервера
 * (`BR-WEB-5`): клиент их показывает, но не выводит из дат сам.
 *
 * <p>Правка имени, описания и фото (`BR-WEB-10`): отказ сервера показан рядом с
 * полями, прежние значения при этом сохраняются — человек не теряет введённое
 * из-за одной неудачной попытки. Пустой список передач — это не «задач нет»,
 * а «доверие осталось у себя», и так и подписано.
 */
export function ProfileScreen() {
  const { api, realtime, state, refreshProfile } = useSession();
  const queryClient = useQueryClient();

  const overview = useQuery({
    queryKey: ['me', 'overview'],
    queryFn: () => api.myOverview(),
  });

  useLiveRefresh(realtime, ['me']);

  const [editing, setEditing] = useState(false);
  const [displayName, setDisplayName] = useState('');
  const [about, setAbout] = useState('');
  const [formError, setFormError] = useState<string | null>(null);

  const [photoOpen, setPhotoOpen] = useState(false);
  const [avatarFile, setAvatarFile] = useState<File | null>(null);
  const [photoError, setPhotoError] = useState<string | null>(null);

  const profile = state.status === 'authenticated' ? state.profile : null;
  // Ссылка пересоздаётся при смене файла: путь фото с сервера несёт ревизию.
  const avatarSrc = useAvatarUrl(profile?.id, profile?.hasAvatar ?? false, profile?.avatarPath);

  /** После любой правки профиль перечитывается: он виден в шапке и карточках. */
  const afterProfileChange = async () => {
    await refreshProfile();
    await queryClient.invalidateQueries({ queryKey: ['me'] });
  };

  const saveProfile = useMutation({
    mutationFn: (input: { displayName: string; about: string }) => api.updateProfile(input),
    onSuccess: async () => {
      setEditing(false);
      setFormError(null);
      await afterProfileChange();
    },
    onError: (caught) => {
      setFormError(readError(caught, 'Не удалось сохранить профиль.'));
    },
  });

  const uploadPhoto = useMutation({
    mutationFn: (file: File) => api.uploadAvatar(file, file.name || 'avatar.png'),
    onSuccess: async () => {
      setPhotoOpen(false);
      setAvatarFile(null);
      setPhotoError(null);
      await afterProfileChange();
    },
    onError: (caught) => {
      setPhotoError(readError(caught, 'Не удалось загрузить фото.'));
    },
  });

  const removePhoto = useMutation({
    mutationFn: () => api.deleteAvatar(),
    onSuccess: async () => {
      setPhotoOpen(false);
      setAvatarFile(null);
      setPhotoError(null);
      await afterProfileChange();
    },
    onError: (caught) => {
      setPhotoError(readError(caught, 'Не удалось убрать фото.'));
    },
  });

  if (!profile) {
    return null;
  }

  const data = overview.data;
  const busy = uploadPhoto.isPending || removePhoto.isPending;

  const startEdit = () => {
    setDisplayName(profile.displayName);
    setAbout(profile.about ?? '');
    setFormError(null);
    setEditing(true);
  };

  const submitEdit = () => {
    const name = displayName.trim();
    if (!name) {
      setFormError('Укажите имя — его видят другие члены сообщества.');
      return;
    }
    setFormError(null);
    saveProfile.mutate({ displayName: name, about: about.trim() });
  };

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Профиль</h1>
      </header>

      <section className="card stack" aria-labelledby="profile-title">
        <div className="row">
          <Avatar name={profile.displayName} src={avatarSrc} size="lg" />
          <div className="stack">
            <h2 id="profile-title">{profile.displayName}</h2>
            <p className="small muted">@{profile.login}</p>
          </div>
          <span className="spacer" />
          <Button variant="ghost" small onClick={() => setPhotoOpen((open) => !open)}>
            {photoOpen ? 'Скрыть фото' : profile.hasAvatar ? 'Сменить фото' : 'Добавить фото'}
          </Button>
        </div>

        {photoOpen && (
          <div className="stack">
            <AvatarPicker
              label="Новое фото"
              disabled={busy}
              onChange={setAvatarFile}
            />
            {photoError && <Alert tone="error">{photoError}</Alert>}
            <div className="row">
              <Button
                variant="primary"
                disabled={!avatarFile || busy}
                onClick={() => avatarFile && uploadPhoto.mutate(avatarFile)}
              >
                {uploadPhoto.isPending ? 'Загружаем…' : 'Сохранить фото'}
              </Button>
              {profile.hasAvatar && (
                <Button
                  variant="danger"
                  disabled={busy}
                  onClick={() => removePhoto.mutate()}
                >
                  {removePhoto.isPending ? 'Убираем…' : 'Убрать фото'}
                </Button>
              )}
              <span className="spacer" />
              <Button
                variant="plain"
                disabled={busy}
                onClick={() => {
                  setPhotoOpen(false);
                  setAvatarFile(null);
                  setPhotoError(null);
                }}
              >
                Отмена
              </Button>
            </div>
          </div>
        )}

        {editing ? (
          <div className="stack">
            <Field id="profile-name" label="Имя" error={formError ?? undefined}>
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  aria-describedby={describedBy}
                  value={displayName}
                  maxLength={100}
                  onChange={(event) => setDisplayName(event.target.value)}
                />
              )}
            </Field>
            <Field
              id="profile-about"
              label="О себе"
              hint="Необязательно: до 1000 символов"
            >
              {({ id, describedBy }) => (
                <TextArea
                  id={id}
                  aria-describedby={describedBy}
                  rows={4}
                  maxLength={1000}
                  value={about}
                  onChange={(event) => setAbout(event.target.value)}
                />
              )}
            </Field>
            <div className="row">
              <Button
                variant="primary"
                disabled={saveProfile.isPending}
                onClick={submitEdit}
              >
                {saveProfile.isPending ? 'Сохраняем…' : 'Сохранить'}
              </Button>
              <Button
                variant="plain"
                disabled={saveProfile.isPending}
                onClick={() => {
                  setEditing(false);
                  setFormError(null);
                }}
              >
                Отмена
              </Button>
            </div>
          </div>
        ) : (
          <div className="stack">
            {profile.about ? (
              <p className="message-text">{profile.about}</p>
            ) : (
              <p className="muted">Расскажите о себе — это увидят другие члены сообщества.</p>
            )}
            <div>
              <Button variant="ghost" small onClick={startEdit}>
                Изменить имя и описание
              </Button>
            </div>
          </div>
        )}
      </section>

      <section className="card stack" aria-labelledby="reputation-title">
        <div className="row">
          <h2 id="reputation-title">Репутация</h2>
          <span className="spacer" />
          {overview.isLoading ? (
            <span className="muted small">…</span>
          ) : (
            <strong>{data?.reputation ?? 0}</strong>
          )}
        </div>
        <p className="small muted">
          Репутация — витрина признанной работы. Она не даёт власти и не заменяет
          голос.
        </p>
        {/* Сумма — сводка записей, а не единственная форма показа
            (`BR-RECOG-4`). */}
        {data && <ReputationShowcase entries={data.reputationEntries} />}
      </section>

      {data && (
        <section className="card stack" aria-labelledby="recognition-title">
          <div className="row">
            <h2 id="recognition-title">Признание</h2>
            <span className="spacer" />
            <strong>{data.recognition.balance}</strong>
          </div>
          <p className="small muted">
            Признание — запас благодарности. Он возвращается по норме за сутки и
            не копится выше потолка; репутация и стаж его не увеличивают.
          </p>
          <span className="small muted">
            {/* Норма и потолок — числа сервера (`BR-RECOG-2`). */}
            за сутки возвращается {data.recognition.dailyNorm}, потолок{' '}
            {data.recognition.cap}
          </span>
        </section>
      )}

      {overview.isError && (
        <ErrorState
          message="Не удалось загрузить сводку профиля."
          onRetry={() => void overview.refetch()}
        />
      )}

      {overview.isLoading && <Skeleton count={3} />}

      {data && (
        <section className="card stack" aria-labelledby="delegations-title">
          <h2 id="delegations-title">Кому передано доверие</h2>

          {data.delegations.length === 0 ? (
            <p className="muted">
              По активным задачам доверие осталось у вас — вы голосуете своей долей сами.
            </p>
          ) : (
            <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
              {data.delegations.map((delegation) => {
                // Строка ведёт туда, где живёт доверие: работа — задача,
                // обсуждение — предложение (`BR-LEGIT-2`, `BR-TASK-2`).
                const to = delegation.taskId
                  ? `/tasks/${delegation.taskId}`
                  : `/proposals/${delegation.proposalId}`;
                return (
                  <li className="stack" key={delegation.taskId ?? delegation.proposalId}>
                    <div className="row">
                      <Link to={to}>{delegation.title}</Link>
                      <span className="spacer" />
                      <span className="badge">{delegation.stage}</span>
                    </div>
                    <span className="row small muted">
                      {delegation.recipientId && delegation.recipientName && (
                        <PersonAvatar
                          userId={delegation.recipientId}
                          name={delegation.recipientName}
                          hasAvatar={delegation.recipientHasAvatar}
                        />
                      )}
                      <span>
                        {delegation.recipientName ? (
                          <>
                            передано:{' '}
                            <PersonName
                              userId={delegation.recipientId}
                              name={delegation.recipientName}
                            />
                          </>
                        ) : (
                          'доверие у себя'
                        )}
                        {delegation.closureOpen ? ' · идёт голосование о закрытии' : ''}
                      </span>
                    </span>
                  </li>
                );
              })}
            </ul>
          )}
        </section>
      )}

      {data && (
        <section className="card stack" aria-labelledby="votes-title">
          <h2 id="votes-title">Мои голоса на обсуждении</h2>

          {data.openVotes.length === 0 ? (
            <p className="muted">
              Вы ещё не голосовали по предложениям, которые обсуждаются.
            </p>
          ) : (
            <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
              {data.openVotes.map((vote) => (
                <li className="stack" key={vote.proposalId}>
                  <div className="row">
                    <Link to={`/proposals/${vote.proposalId}`}>{vote.title}</Link>
                    <span className="spacer" />
                    <span className="badge">{vote.stage}</span>
                  </div>
                  <span className="small muted">
                    ваш голос: {vote.inFavor ? 'за' : 'против'} · за {vote.votesFor}, против{' '}
                    {vote.votesAgainst}
                  </span>
                  <span className="small muted">
                    {/* Состояние и срок — ответ сервера (`BR-WEB-5`). */}
                    {vote.votingStatus} · {formatSpan(vote.secondsRemaining)} · решение{' '}
                    {formatDateTime(vote.decideAt)}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      {data && (
        <section className="card stack" aria-labelledby="executing-subtasks-title">
          <h2 id="executing-subtasks-title">Подзадачи, где я исполнитель</h2>

          {data.executingSubtasks.length === 0 ? (
            <p className="muted">Сейчас вы не исполняете ни одной подзадачи.</p>
          ) : (
            <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
              {data.executingSubtasks.map((subtask) => (
                <li className="stack" key={subtask.subtaskId}>
                  <div className="row">
                    {/* Адрес ведёт в саму подзадачу: оттуда — в задачу и её бюджет
                        (`BR-SUB-6`, `BR-SUB-11`). */}
                    <Link to={`/tasks/${subtask.taskId}/subtasks/${subtask.subtaskId}`}>
                      {subtask.title}
                    </Link>
                    <span className="spacer" />
                    <span className="badge">{subtask.stage}</span>
                  </div>
                  <span className="small muted">
                    задача: <Link to={`/tasks/${subtask.taskId}`}>{subtask.taskTitle}</Link>
                  </span>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      {data && (
        <section className="card stack" aria-labelledby="leader-tasks-title">
          <h2 id="leader-tasks-title">Задачи, где я лидер</h2>

          {data.leaderTasks.length === 0 ? (
            <p className="muted">Сейчас у вас нет действующего мандата лидера.</p>
          ) : (
            <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
              {data.leaderTasks.map((task) => (
                <li className="stack" key={task.taskId}>
                  <div className="row">
                    <Link to={`/tasks/${task.taskId}`}>{task.title}</Link>
                    <span className="spacer" />
                    <span className="badge">{task.stage}</span>
                  </div>
                  <span className="small muted">
                    {/* Легитимность и бюджет лидера посчитаны сервером (`BR-WEB-5`). */}
                    легитимность: {task.support}
                    {task.taskBudget !== null ? ` · цена лидера: ${formatMoney(task.taskBudget)}` : ''}
                  </span>
                  <span className="small muted">
                    лидер с {formatDateTime(task.startedAt)}
                    {task.closureOpen ? ' · идёт голосование о закрытии' : ''}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}
    </div>
  );
}

/** Отказ сервера — текстом: `detail` из `problem+json` уже говорит причину. */
function readError(caught: unknown, fallback: string): string {
  if (caught instanceof ApiError || caught instanceof Error) {
    const message = caught.message?.trim();
    if (message) {
      return message;
    }
  }
  return fallback;
}
