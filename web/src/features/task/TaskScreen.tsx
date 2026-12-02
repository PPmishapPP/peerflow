import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Button, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDateTime, formatMoney } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import type { Task } from '../../shared/api/types';
import { LegitimacySection } from '../legitimacy/LegitimacySection';
import { TaskClosureSection } from '../closure/TaskClosureSection';
import { PublishReportForm, ReportBlock } from '../report/ReportBlock';
import { SubtaskTreeSection } from '../subtask/SubtaskTreeSection';

/**
 * Страница задачи (`BR-TASK-2`, `BR-TASK-3`, `BR-TASK-5`, `BR-WEB-3`).
 *
 * <p>После разделения «делаем ли» и «как идёт работа» всё исполнение живёт
 * здесь: отчёты лидера, комментарии к ним, легитимность, выдвижение, закрытие и
 * дерево подзадач (`BR-TASK-3`). Предложение остаётся архивом решения, и отсюда
 * есть переход к нему — прочитать обсуждение по-прежнему можно.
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

  useLiveRefresh(realtime, ['task', 'report', 'closure', 'subtasks']);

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
        <Link to="/tasks" className="small">
          ← К задачам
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
          <SubtaskTreeSection task={data} />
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
  const refreshKey = ['report', taskId] as const;

  const report = useQuery({
    queryKey: refreshKey,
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

      {data.canReport && (
        <PublishReportForm
          publish={(form) => api.publishReport(taskId, form)}
          refreshKey={refreshKey}
        />
      )}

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
                entry={entry}
                readOnly={task.stage === 'CLOSED'}
                refreshKey={refreshKey}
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
