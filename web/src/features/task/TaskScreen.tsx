import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Button, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDateTime, formatMoney, formatSize } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import type { ReportComment, ReportEntry, Task } from '../../shared/api/types';
import { LegitimacySection } from '../legitimacy/LegitimacySection';
import { TaskClosureSection } from '../closure/TaskClosureSection';

/**
 * Страница задачи (`BR-TASK-2`, `BR-TASK-3`, `BR-TASK-5`, `BR-WEB-3`).
 *
 * <p>После разделения «делаем ли» и «как идёт работа» всё исполнение живёт
 * здесь: отчёты лидера, комментарии к ним, легитимность, выдвижение и
 * закрытие. Предложение остаётся архивом решения, и отсюда есть переход к
 * нему — прочитать обсуждение по-прежнему можно (`BR-TASK-2`).
 *
 * <p>Кнопки отчёта и запуска закрытия показывает сервер (`task.leader`):
 * правило «кто вправе» одно, и клиент его не выводит сам (`BR-WEB-5`).
 */
export function TaskScreen() {
  const { api, realtime } = useSession();
  const { taskId = '' } = useParams();

  const task = useQuery({
    queryKey: ['task', taskId],
    queryFn: () => api.task(taskId),
    enabled: Boolean(taskId),
  });

  useLiveRefresh(realtime, ['task', 'report', 'closure']);

  if (task.isLoading) {
    return <Skeleton count={3} />;
  }

  if (task.isError) {
    return <ErrorState message="Не удалось открыть задачу." onRetry={() => void task.refetch()} />;
  }

  const data = task.data;
  if (!data) {
    return <ErrorState message="Задача не найдена." />;
  }

  return (
    <div className="screen">
      <header className="screen-header">
        <Link to="/" className="small">
          ← К списку
        </Link>
      </header>

      <article className="card stack">
        <div className="row">
          <span className="badge">{data.stage === 'CLOSED' ? 'Закрыта' : 'В работе'}</span>
          {data.closureOpen && <span className="badge badge-warning">идёт закрытие</span>}
        </div>
        <h1>{data.title}</h1>
        <p className="message-text">{data.description}</p>
        <div className="row">
          <span className="badge">{formatMoney(data.ceiling)} потолок</span>
          {data.taskBudget != null && (
            <span className="badge badge-accent">
              {formatMoney(data.taskBudget)} бюджет задачи
            </span>
          )}
          <span className="spacer" />
          {data.leaderName ? (
            <span className="row small muted">
              <PersonAvatar
                userId={data.leaderId}
                name={data.leaderName}
                hasAvatar={data.leaderHasAvatar}
              />
              <span>
                лидер <PersonName userId={data.leaderId} name={data.leaderName} />
              </span>
            </span>
          ) : (
            <span className="small muted">лидера нет — ждём кандидата</span>
          )}
        </div>
        <div className="row">
          <Link to={`/proposals/${data.proposalId}`} className="btn btn-ghost">
            К предложению
          </Link>
        </div>
      </article>

      <div className="two-column">
        <div className="stack">
          <TaskReportSection task={data} />
        </div>
        <div className="stack">
          <LegitimacySection subject={{ kind: 'task', task: data }} />
          <TaskClosureSection task={data} />
        </div>
      </div>
    </div>
  );
}

/**
 * Отчёты задачи, их файлы, комментарии и траты (`BR-LIFE-7`, `BR-REPORT-1`,
 * `BR-REPORT-2`, `BR-BUDGET-4`, `BR-TASK-5`).
 *
 * <p>Порядок отчётов приходит с сервера и не зависит от меток (`BR-REPORT-1`):
 * клиент рисует присланное и не пересортировывает. Формы публикации и траты
 * видны только тому, кому сервер разрешил (`canReport`), и исчезают в закрытой
 * задаче.
 */
function TaskReportSection({ task }: { task: Task }) {
  const { api } = useSession();
  const taskId = task.id;

  const report = useQuery({
    queryKey: ['report', taskId],
    queryFn: () => api.report(taskId),
  });

  if (report.isLoading) {
    return <Skeleton count={2} />;
  }

  if (report.isError) {
    return (
      <ErrorState message="Не удалось открыть отчёты." onRetry={() => void report.refetch()} />
    );
  }

  const data = report.data;
  if (!data) {
    return <ErrorState message="Отчётов нет." />;
  }

  return (
    <>
      <section className="card stack" aria-labelledby="budget-title">
        <h2 id="budget-title">Бюджет</h2>
        <div className="row">
          <span className="badge">бюджет задачи {formatMoney(data.budget)}</span>
          <span className="badge">потрачено {formatMoney(data.spent)}</span>
          <span className="badge badge-accent">остаток {formatMoney(data.remaining)}</span>
        </div>
        <div
          className="scale"
          role="img"
          aria-label={`Потрачено ${data.spent} из ${data.budget}`}
        >
          <div
            className="scale-fill"
            style={{
              width: `${data.budget > 0 ? Math.min(100, (data.spent / data.budget) * 100) : 0}%`,
            }}
          />
        </div>
      </section>

      {data.canReport && <PublishReportForm taskId={taskId} />}

      <section className="card stack" aria-labelledby="reports-title">
        <h2 id="reports-title">Отчёты</h2>
        {data.reports.length === 0 ? (
          <EmptyState>Отчётов пока нет.</EmptyState>
        ) : (
          <div className="stack" style={{ gap: 16 }}>
            {data.reports.map((entry) => (
              // Комментировать и оценивать может любой член, пока задача в
              // работе; в закрытой задаче всё только читается (`BR-TASK-5`,
              // `BR-REPORT-2`). `canReport` про право публиковать отчёт, а не
              // про комментарии, поэтому режим чтения берём из стадии задачи.
              <ReportBlock
                key={entry.id}
                taskId={taskId}
                entry={entry}
                readOnly={task.stage === 'CLOSED'}
              />
            ))}
          </div>
        )}
      </section>

      {data.canReport && <SpendForm taskId={taskId} remaining={data.remaining} />}

      <section className="card stack" aria-labelledby="expenses-title">
        <h2 id="expenses-title">Траты</h2>
        {data.expenses.length === 0 ? (
          <p className="muted">Трат пока нет.</p>
        ) : (
          <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
            {data.expenses.map((expense) => (
              <li className="row" key={expense.id}>
                <strong>{formatMoney(expense.amount)}</strong>
                <span>{expense.note ?? '—'}</span>
                <span className="row small muted">
                  <PersonAvatar
                    userId={expense.memberId}
                    name={expense.memberName}
                    hasAvatar={expense.memberHasAvatar}
                  />
                  <span>
                    <PersonName userId={expense.memberId} name={expense.memberName} /> ·{' '}
                    {formatDateTime(expense.createdAt)}
                  </span>
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>
    </>
  );
}

/** Публикация отчёта: текст, файл или оба одной отправкой (`BR-LIFE-7`). */
function PublishReportForm({ taskId }: { taskId: string }) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [text, setText] = useState('');
  const [file, setFile] = useState<File | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const publish = useMutation({
    mutationFn: async () => {
      const form = new FormData();
      if (text.trim()) {
        form.append('text', text.trim());
      }
      if (file) {
        form.append('file', file, file.name);
      }
      return api.publishReport(taskId, form);
    },
    onSuccess: () => {
      setText('');
      setFile(null);
      setError(null);
      setNotice('Отчёт опубликован.');
      queryClient.invalidateQueries({ queryKey: ['report', taskId] });
    },
    onError: (caught) => {
      setNotice(null);
      setError(caught instanceof ApiError ? caught.message : 'Отчёт не опубликован.');
    },
  });

  return (
    <form
      className="card stack"
      onSubmit={(event) => {
        event.preventDefault();
        setNotice(null);
        if (!text.trim() && !file) {
          setError('Добавьте текст отчёта или файл');
          return;
        }
        publish.mutate();
      }}
      noValidate
    >
      <h2>Опубликовать отчёт</h2>
      {error && <Alert tone="error">{error}</Alert>}
      {!error && notice && <Alert>{notice}</Alert>}
      <div className="field">
        <label className="field-label" htmlFor="report-text">
          Что сделано
        </label>
        <textarea
          id="report-text"
          className="textarea"
          value={text}
          onChange={(event) => setText(event.target.value)}
        />
      </div>
      <div className="field">
        <label className="field-label" htmlFor="report-file">
          Файл
        </label>
        <input
          id="report-file"
          className="input"
          type="file"
          accept=".pdf,.txt,.md,.csv,.png,.jpg,.jpeg,.webp,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.odt,.ods,.odp"
          onChange={(event) => setFile(event.target.files?.[0] ?? null)}
        />
        <span className="field-hint">До 10 МБ.</span>
      </div>
      <div>
        <Button type="submit" variant="primary" disabled={publish.isPending}>
          {publish.isPending ? 'Публикуем…' : 'Опубликовать'}
        </Button>
      </div>
    </form>
  );
}

/** Запись траты лидером (`BR-BUDGET-4`). */
function SpendForm({ taskId, remaining }: { taskId: string; remaining: number }) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [amount, setAmount] = useState('');
  const [note, setNote] = useState('');
  const [error, setError] = useState<string | null>(null);

  const spend = useMutation({
    mutationFn: () => api.spend(taskId, Math.round(Number(amount)), note.trim() || null),
    onSuccess: () => {
      setAmount('');
      setNote('');
      setError(null);
      queryClient.invalidateQueries({ queryKey: ['report', taskId] });
    },
    onError: (caught) =>
      setError(caught instanceof ApiError ? caught.message : 'Трата не записана.'),
  });

  return (
    <form
      className="card stack"
      onSubmit={(event) => {
        event.preventDefault();
        const value = Number(amount);
        if (!Number.isFinite(value) || value <= 0) {
          setError('Сумма траты должна быть больше нуля');
          return;
        }
        if (value > remaining) {
          setError('Трата не может превысить остаток бюджета');
          return;
        }
        spend.mutate();
      }}
      noValidate
    >
      <h2>Записать трату</h2>
      {error && <Alert tone="error">{error}</Alert>}
      <div className="row" style={{ alignItems: 'flex-end' }}>
        <div className="field" style={{ flex: '1 1 160px' }}>
          <label className="field-label" htmlFor="expense-amount">
            Сумма, ₽
          </label>
          <input
            id="expense-amount"
            className="input"
            type="number"
            inputMode="numeric"
            min={1}
            step={1}
            value={amount}
            onChange={(event) => setAmount(event.target.value)}
          />
        </div>
        <div className="field" style={{ flex: '2 1 240px' }}>
          <label className="field-label" htmlFor="expense-note">
            На что
          </label>
          <input
            id="expense-note"
            className="input"
            value={note}
            onChange={(event) => setNote(event.target.value)}
          />
        </div>
        <Button type="submit" variant="ghost" disabled={spend.isPending}>
          Записать
        </Button>
      </div>
      <span className="field-hint">
        Бюджет виртуальный: запись — учётная строка, перевода денег нет.
      </span>
    </form>
  );
}

/**
 * Один отчёт: текст, файлы, метки и комментарии (`BR-REPORT-1`,
 * `BR-REPORT-2`, `BR-DISC-8`).
 *
 * <p>Метки отчёта — только счётчики: место отчёта не меняется
 * (`BR-REL-4`). Комментарии приходят уже отсортированными по значимости.
 */
function ReportBlock({
  taskId,
  entry,
  readOnly,
}: {
  taskId: string;
  entry: ReportEntry;
  readOnly: boolean;
}) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [downloading, setDownloading] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const refresh = () => queryClient.invalidateQueries({ queryKey: ['report', taskId] });

  const mark = useMutation({
    mutationFn: (kind: 'UP' | 'DOWN') => api.markReport(entry.id, kind),
    onSuccess: refresh,
  });

  const comment = useMutation({
    mutationFn: (body: string) => api.commentReport(entry.id, body),
    onSuccess: refresh,
  });

  /**
   * Скачивание с токеном (`BR-WEB-7`): ссылка не приложит `Authorization`, и
   * сервер закроет файл как чужой (`BR-PRIV-1`).
   */
  async function download(id: string, fileName: string) {
    setDownloading(id);
    setError(null);
    try {
      const blob = await api.attachment(id);
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = fileName;
      link.click();
      URL.revokeObjectURL(url);
    } catch (caught) {
      setError(caught instanceof ApiError ? caught.message : 'Файл не скачался.');
    } finally {
      setDownloading(null);
    }
  }

  return (
    <article className="card stack" style={{ boxShadow: 'none' }}>
      <div className="row">
        <PersonAvatar
          userId={entry.authorId}
          name={entry.authorName}
          hasAvatar={entry.authorHasAvatar}
        />
        <strong>
          <PersonName userId={entry.authorId} name={entry.authorName} />
        </strong>
        <span className="small muted">{formatDateTime(entry.createdAt)}</span>
        <span className="spacer" />
        <span className="mark-group">
          <button
            type="button"
            className="mark-btn"
            data-kind="UP"
            aria-pressed={entry.myMark === 'UP'}
            aria-label={`Отчёт по делу: ${entry.up}`}
            disabled={readOnly || !entry.canMark || mark.isPending}
            onClick={() => mark.mutate('UP')}
            title={entry.canMark && !readOnly ? 'По делу' : 'Оценивать нельзя'}
          >
            ↑ {entry.up}
          </button>
          <button
            type="button"
            className="mark-btn"
            data-kind="DOWN"
            aria-pressed={entry.myMark === 'DOWN'}
            aria-label={`Отчёт не по делу: ${entry.down}`}
            disabled={readOnly || !entry.canMark || mark.isPending}
            onClick={() => mark.mutate('DOWN')}
            title={entry.canMark && !readOnly ? 'Не по делу' : 'Оценивать нельзя'}
          >
            ↓ {entry.down}
          </button>
        </span>
      </div>

      {entry.body && <p className="message-text">{entry.body}</p>}

      {error && <Alert tone="error">{error}</Alert>}

      {entry.files.length > 0 && (
        <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
          {entry.files.map((attachment) => (
            <li className="row" key={attachment.id}>
              <Button
                variant="ghost"
                small
                onClick={() => void download(attachment.id, attachment.fileName)}
                disabled={downloading === attachment.id}
              >
                {attachment.fileName}
              </Button>
              <span className="small muted">
                {formatSize(attachment.sizeBytes)} · {formatDateTime(attachment.createdAt)}
              </span>
            </li>
          ))}
        </ul>
      )}

      {entry.comments.length > 0 && (
        <div className="stack" style={{ gap: 10, paddingLeft: 16 }}>
          {entry.comments.map((item) => (
            <CommentBlock
              key={item.id}
              taskId={taskId}
              reportId={entry.id}
              comment={item}
              readOnly={readOnly}
            />
          ))}
        </div>
      )}

      {!readOnly && (
        <CommentForm
          label={`Комментировать отчёт ${entry.authorName}`}
          onSubmit={(body) => comment.mutate(body)}
          pending={comment.isPending}
        />
      )}
    </article>
  );
}

/** Комментарий к отчёту с ответом лидера ровно одним уровнем (`BR-DISC-8`). */
function CommentBlock({
  taskId,
  reportId,
  comment,
  readOnly,
}: {
  taskId: string;
  reportId: string;
  comment: ReportComment;
  readOnly: boolean;
}) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [replying, setReplying] = useState(false);

  const refresh = () => queryClient.invalidateQueries({ queryKey: ['report', taskId] });

  const mark = useMutation({
    mutationFn: (kind: 'UP' | 'DOWN') => api.markReportComment(reportId, comment.id, kind),
    onSuccess: refresh,
  });

  const reply = useMutation({
    mutationFn: (body: string) => api.commentReport(reportId, body, comment.id),
    onSuccess: () => {
      setReplying(false);
      refresh();
    },
  });

  return (
    <div className="stack" style={{ gap: 4 }}>
      <div className="row">
        <PersonAvatar
          userId={comment.authorId}
          name={comment.authorName}
          hasAvatar={comment.authorHasAvatar}
        />
        <span>
          <PersonName userId={comment.authorId} name={comment.authorName} />
        </span>
        <span className="small muted">{formatDateTime(comment.createdAt)}</span>
      </div>
      <p className="message-text">{comment.body}</p>
      <div className="row">
        <span className="mark-group">
          <button
            type="button"
            className="mark-btn"
            data-kind="UP"
            aria-pressed={comment.myMark === 'UP'}
            aria-label={`Комментарий по делу: ${comment.up}`}
            disabled={readOnly || !comment.canMark || mark.isPending}
            onClick={() => mark.mutate('UP')}
          >
            ↑ {comment.up}
          </button>
          <button
            type="button"
            className="mark-btn"
            data-kind="DOWN"
            aria-pressed={comment.myMark === 'DOWN'}
            aria-label={`Комментарий не по делу: ${comment.down}`}
            disabled={readOnly || !comment.canMark || mark.isPending}
            onClick={() => mark.mutate('DOWN')}
          >
            ↓ {comment.down}
          </button>
        </span>
        {!readOnly && !comment.reply && (
          <Button variant="ghost" small onClick={() => setReplying((open) => !open)}>
            Ответить
          </Button>
        )}
      </div>

      {comment.reply && (
        <div className="replies" style={{ paddingLeft: 16 }}>
          <div className="row">
            <PersonAvatar
              userId={comment.reply.authorId}
              name={comment.reply.authorName}
              hasAvatar={comment.reply.authorHasAvatar}
              size="sm"
            />
            <span>
              <PersonName userId={comment.reply.authorId} name={comment.reply.authorName} />
            </span>
            <span className="badge">лидер</span>
            <span className="small muted">{formatDateTime(comment.reply.createdAt)}</span>
          </div>
          <p className="message-text">{comment.reply.body}</p>
        </div>
      )}

      {replying && (
        <CommentForm
          label="Ответ на комментарий"
          onSubmit={(body) => reply.mutate(body)}
          pending={reply.isPending}
        />
      )}
    </div>
  );
}

function CommentForm({
  label,
  onSubmit,
  pending,
}: {
  label: string;
  onSubmit: (body: string) => void;
  pending: boolean;
}) {
  const [body, setBody] = useState('');
  const [error, setError] = useState<string | null>(null);

  return (
    <form
      className="stack"
      onSubmit={(event) => {
        event.preventDefault();
        if (!body.trim()) {
          setError('Комментарий не может быть пустым');
          return;
        }
        setError(null);
        onSubmit(body.trim());
        setBody('');
      }}
      noValidate
    >
      {error && <Alert tone="error">{error}</Alert>}
      <label className="visually-hidden" htmlFor={`comment-${label}`}>
        {label}
      </label>
      <textarea
        id={`comment-${label}`}
        className="textarea"
        placeholder="Комментарий…"
        value={body}
        onChange={(event) => setBody(event.target.value)}
      />
      <div>
        <Button type="submit" variant="ghost" small disabled={pending}>
          Отправить
        </Button>
      </div>
    </form>
  );
}
