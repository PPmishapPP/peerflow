import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Button, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDateTime } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import type { Subtask, SubtaskReport } from '../../shared/api/types';
import { PublishReportForm, ReportBlock } from '../report/ReportBlock';
import { RecognitionForm } from '../reputation/RecognitionForm';

/**
 * Страница подзадачи (`BR-WEB-3`, `BR-SUB-4`, `BR-SUB-5`, `BR-SUB-6`).
 *
 * <p>Своя страница, а не раскрытая строка: подзадача накапливает отчёты,
 * комментарии и файлы, и в дереве списка это было бы нечитаемо. Адрес
 * «задача → подзадача» повторяет дерево и открывается напрямую
 * (`BR-WEB-8`).
 *
 * <p>Кнопки приходят признаками сервера (`canClaim`, `canConfirm`,
 * `canReturn`, `canAssignExecutor`): правило «кто вправе» одно, и клиент его не
 * выводит из полей (`BR-WEB-5`). В закрытой задаче признаков нет, и ветка
 * остаётся только для чтения (`BR-SUB-9`).
 *
 * <p>Собственного бюджета у подзадачи нет (`BR-SUB-6`): бюджет живёт на
 * странице задачи, и переход туда стоит в шапке.
 */
export function SubtaskScreen() {
  const { api, realtime } = useSession();
  const { taskId = '', subtaskId = '' } = useParams();

  const subtask = useQuery({
    queryKey: ['subtask', taskId, subtaskId],
    queryFn: () => api.subtask(taskId, subtaskId),
    enabled: Boolean(taskId && subtaskId),
  });

  useLiveRefresh(realtime, ['subtask', 'subtask-report', 'task']);

  if (subtask.isLoading) {
    return <Skeleton count={3} />;
  }

  if (subtask.isError) {
    return (
      <ErrorState message="Не удалось открыть подзадачу." onRetry={() => void subtask.refetch()} />
    );
  }

  const data = subtask.data;
  if (!data) {
    return <ErrorState message="Подзадача не найдена." />;
  }

  return (
    <div className="screen">
      <header className="screen-header">
        <Link to={`/tasks/${taskId}`} className="small">
          ← К задаче
        </Link>
      </header>

      <article className="card stack">
        <div className="row">
          <span
            className={
              data.stage === 'CLOSED'
                ? 'badge badge-success'
                : data.stage === 'ON_REVIEW'
                  ? 'badge badge-warning'
                  : 'badge'
            }
          >
            {data.stageLabel}
          </span>
          <span className="spacer" />
          <span className="small muted">создана {formatDateTime(data.createdAt)}</span>
        </div>
        <h1>{data.title}</h1>
        <p className="message-text">{data.description}</p>

        <div className="row">
          {data.executorName ? (
            <span className="row small muted">
              <PersonAvatar
                userId={data.executorId}
                name={data.executorName}
                hasAvatar={data.executorHasAvatar}
              />
              <span>
                исполняет{' '}
                <PersonName userId={data.executorId} name={data.executorName} />
                {data.executorAssigned ? '' : ' (лидер задачи)'}
              </span>
            </span>
          ) : (
            <span className="small muted">исполнитель не назначен, лидера у задачи нет</span>
          )}
        </div>

        {data.stage === 'ON_REVIEW' && data.claimedAt && (
          <p className="small muted">Готовность заявлена {formatDateTime(data.claimedAt)}</p>
        )}
        {data.stage === 'CLOSED' && data.closedAt && (
          <p className="small muted">Закрыта {formatDateTime(data.closedAt)}</p>
        )}

        <SubtaskActions subtask={data} />
      </article>

      {data.canAssignExecutor && <ExecutorForm subtask={data} />}

      <SubtaskReportSection subtask={data} />

      {/* Благодарность за подзадачу (`BR-RECOG-3`): получатель — назначенный
          исполнитель, а если его нет — лидер задачи. Кого именно, решает
          сервер; клиент называет его для человека. Признать можно и закрытую
          работу — это не действие над веткой, а отдельный жест. */}
      <RecognitionForm
        kind="SUBTASK"
        subjectId={data.id}
        toWhom={
          data.executorName
            ? `исполнителю ${data.executorName}`
            : 'исполнителю подзадачи'
        }
      />
    </div>
  );
}

/**
 * Кнопки стадии (`BR-SUB-5`): заявляет исполнитель, закрывает и возвращает
 * лидер. Показывается только то, что сервер разрешил, — по одной кнопке на
 * действие, без «недоступных» вариантов.
 */
function SubtaskActions({ subtask }: { subtask: Subtask }) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [error, setError] = useState<string | null>(null);

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['subtask', subtask.taskId, subtask.id] });
    void queryClient.invalidateQueries({ queryKey: ['subtasks', subtask.taskId] });
    void queryClient.invalidateQueries({ queryKey: ['task', subtask.taskId] });
    void queryClient.invalidateQueries({ queryKey: ['tasks'] });
  };

  const act = useMutation({
    mutationFn: (action: 'claim' | 'close' | 'reopen') => {
      if (action === 'claim') {
        return api.claimSubtask(subtask.taskId, subtask.id);
      }
      return action === 'close'
        ? api.closeSubtask(subtask.taskId, subtask.id)
        : api.reopenSubtask(subtask.taskId, subtask.id);
    },
    onSuccess: () => {
      setError(null);
      refresh();
    },
    onError: (caught) => {
      setError(caught instanceof ApiError ? caught.message : 'Действие не выполнено.');
      refresh();
    },
  });

  if (!subtask.canClaim && !subtask.canConfirm && !subtask.canReturn) {
    return null;
  }

  return (
    <div className="stack">
      {error && <Alert tone="error">{error}</Alert>}
      <div className="row">
        {subtask.canClaim && (
          <Button
            variant="primary"
            disabled={act.isPending}
            onClick={() => act.mutate('claim')}
          >
            Заявить готовность
          </Button>
        )}
        {subtask.canConfirm && (
          <Button
            variant="primary"
            disabled={act.isPending}
            onClick={() => act.mutate('close')}
          >
            Подтвердить закрытие
          </Button>
        )}
        {subtask.canReturn && (
          <Button variant="ghost" disabled={act.isPending} onClick={() => act.mutate('reopen')}>
            Вернуть в работу
          </Button>
        )}
      </div>
      {subtask.canClaim && (
        <span className="small muted">
          Закрыть подзадачу может только лидер задачи — после вашей заявки.
        </span>
      )}
    </div>
  );
}

/**
 * Назначение и снятие исполнителя (`BR-SUB-2`).
 *
 * <p>Пустой выбор — снятие: подзадачу снова исполняет действующий лидер
 * (`BR-SUB-3`). Это подписано словами, иначе пустой пункт читался бы как
 * «никто».
 */
function ExecutorForm({ subtask }: { subtask: Subtask }) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [executorId, setExecutorId] = useState(subtask.executorAssigned ? subtask.executorId ?? '' : '');
  const [error, setError] = useState<string | null>(null);

  const members = useQuery({
    queryKey: ['members'],
    queryFn: () => api.members(),
  });

  const assign = useMutation({
    mutationFn: () => api.assignSubtaskExecutor(subtask.taskId, subtask.id, executorId || null),
    onSuccess: () => {
      setError(null);
      void queryClient.invalidateQueries({ queryKey: ['subtask', subtask.taskId, subtask.id] });
      void queryClient.invalidateQueries({ queryKey: ['subtasks', subtask.taskId] });
      void queryClient.invalidateQueries({ queryKey: ['task', subtask.taskId] });
    },
    onError: (caught) => {
      setError(caught instanceof ApiError ? caught.message : 'Исполнитель не изменён.');
    },
  });

  return (
    <form
      className="card stack"
      onSubmit={(event) => {
        event.preventDefault();
        assign.mutate();
      }}
    >
      <h2>Исполнитель</h2>
      {error && <Alert tone="error">{error}</Alert>}
      <div className="row" style={{ alignItems: 'flex-end' }}>
        <div className="field" style={{ flex: '1 1 240px' }}>
          <label className="field-label" htmlFor="subtask-executor">
            Кто исполняет
          </label>
          <select
            id="subtask-executor"
            className="select"
            value={executorId}
            onChange={(event) => setExecutorId(event.target.value)}
          >
            <option value="">Без назначения — исполняет лидер задачи</option>
            {(members.data ?? []).map((member) => (
              <option key={member.id} value={member.id}>
                {member.displayName}
              </option>
            ))}
          </select>
        </div>
        <Button type="submit" variant="ghost" disabled={assign.isPending}>
          {assign.isPending ? 'Сохраняем…' : 'Сохранить'}
        </Button>
      </div>
      <span className="field-hint">
        Снять исполнителя может только лидер задачи; сам исполнитель себя не меняет.
      </span>
    </form>
  );
}

/**
 * Отчёты подзадачи (`BR-SUB-4`).
 *
 * <p>Бюджета и трат здесь нет (`BR-SUB-6`): нужен бюджет — открывается задача.
 * Форма публикации видна по `canReport` от сервера — исполнителю и лидеру.
 */
function SubtaskReportSection({ subtask }: { subtask: Subtask }) {
  const { api } = useSession();
  const refreshKey = ['subtask-report', subtask.taskId, subtask.id] as const;

  const report = useQuery({
    queryKey: refreshKey,
    queryFn: () => api.subtaskReport(subtask.taskId, subtask.id),
  });

  if (report.isLoading) {
    return <Skeleton count={2} />;
  }

  if (report.isError) {
    return (
      <ErrorState message="Не удалось открыть отчёты." onRetry={() => void report.refetch()} />
    );
  }

  const data: SubtaskReport | undefined = report.data;
  if (!data) {
    return <ErrorState message="Отчётов нет." />;
  }

  // Режим чтения — признак сервера «ветка заморожена» (`BR-SUB-9`): закрытая
  // задача запрещает отчёты и комментарии во всём дереве. Стадия самой
  // подзадачи об этом не говорит — закрытая подзадача в открытой задаче
  // продолжает жить.
  const readOnly = data.frozen;

  return (
    <>
      <section className="card stack" aria-labelledby="subtask-budget-note">
        <h2 id="subtask-budget-note">Бюджет</h2>
        <p className="muted">
          У подзадачи нет своего бюджета. Траты и остаток — на странице задачи.
        </p>
        <div className="row">
          <Link to={`/tasks/${subtask.taskId}`} className="btn btn-ghost">
            Бюджет и закрытие задачи
          </Link>
        </div>
      </section>

      {data.canReport && (
        <PublishReportForm
          publish={(form) => api.publishSubtaskReport(subtask.taskId, subtask.id, form)}
          refreshKey={refreshKey}
        />
      )}

      <section className="card stack" aria-labelledby="subtask-reports-title">
        <h2 id="subtask-reports-title">Отчёты</h2>
        {data.frozen && <Alert tone="info">Задача закрыта: ветка только для чтения.</Alert>}
        {data.reports.length === 0 ? (
          <EmptyState>Отчётов пока нет.</EmptyState>
        ) : (
          <div className="stack" style={{ gap: 16 }}>
            {data.reports.map((entry) => (
              <ReportBlock
                key={entry.id}
                entry={entry}
                readOnly={readOnly}
                refreshKey={refreshKey}
                // Под отчётом подзадачи ведущий — исполнитель или лидер
                // задачи (`BR-DISC-8`), поэтому слово «лидер» здесь было бы
                // неправдой для исполняющего исполнителя.
                leadBadge="ведущий"
              />
            ))}
          </div>
        )}
      </section>
    </>
  );
}
