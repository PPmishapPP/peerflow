import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Button, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDate, formatDateTime, formatDeadline, formatMoney, plural } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import type { Task } from '../../shared/api/types';
import { LegitimacySection } from '../legitimacy/LegitimacySection';
import { TaskClosureSection } from '../closure/TaskClosureSection';
import { PublishReportForm, ReportBlock } from '../report/ReportBlock';
import { RecognitionForm } from '../reputation/RecognitionForm';
import { SubtaskTreeSection } from '../subtask/SubtaskTreeSection';
import { ProposalRenderer } from '../proposal/ProposalRenderer';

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
 *
 * <p>У постоянной работы вместо состояния закрытия — ставка, срок, подписки и
 * подтверждение (`BR-TASK-3`). Различие видно по блоку `standing`: сервер
 * присылает его только там, где он имеет смысл, и клиент не выводит это сам.
 *
 * <p>У закрытой задачи нет ни легитимности, ни бюджета: мандат завершён, работу
 * закрыли, и действия там невозможны (`BR-TASK-5`, `BR-WEB-15`). Чтение —
 * отчёты, комментарии, траты, подзадачи — остаётся.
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

  const standing = data.standing;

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
          {/* Причина окончания видна и не переписывается (`BR-TASK-7`). */}
          {data.endReason && <span className="badge">{endReasonLabel[data.endReason]}</span>}
          {data.closureOpen && <span className="badge badge-warning">идёт закрытие</span>}
        </div>
        <h1>{data.title}</h1>
        {/* То же описание, что в предложении (`BR-FORMAT-4`): один рендер, и
            лидер читает итоги опросов там же, где их видело сообщество. */}
        <ProposalRenderer
          description={data.description}
          images={data.images}
          polls={data.polls}
          proposalId={null}
        />
        <div className="row">
          {standing ? (
            <>
              <span className="badge badge-accent">
                {formatMoney(standing.rate)} в сутки
              </span>
              <span className="badge">
                {standing.termEnd
                  ? `до ${formatDate(standing.termEnd)}`
                  : 'бессрочная'}
              </span>
              {/* Деньги постоянной работы — отдельный контур от ставки
                  (`BR-BUDGET-11`): нет бюджета — нет и блока (`BR-WEB-15`). */}
              {standing.monthlyBudget != null && (
                <span className="badge">
                  {formatMoney(standing.monthlyBudget)} в месяц
                </span>
              )}
              {standing.monthRemaining != null && (
                <span className="badge badge-accent">
                  остаток месяца {formatMoney(standing.monthRemaining)}
                </span>
              )}
            </>
          ) : (
            <>
              {/* Работа без денег не показывает ни потолка, ни нуля
                  (`BR-WEB-15`, `BR-BUDGET-12`). */}
              {data.ceiling != null && (
                <span className="badge">{formatMoney(data.ceiling)} потолок</span>
              )}
              {data.taskBudget != null && (
                <span className="badge badge-accent">
                  {formatMoney(data.taskBudget)} бюджет задачи
                </span>
              )}
            </>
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
                {standing ? 'держатель ' : 'лидер '}
                <PersonName userId={data.leaderId} name={data.leaderName} />
              </span>
            </span>
          ) : (
            <span className="small muted">
              {data.stage === 'CLOSED'
                ? standing
                  ? 'работа завершена'
                  : 'работа закрыта'
                : standing
                  ? 'держателя нет — ждём кандидата'
                  : 'лидера нет — ждём кандидата'}
            </span>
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
          {/* Выдвижение и доверие — только пока задача в работе (`BR-TASK-5`):
              у закрытой задачи лидера уже нет, и поддерживать некого. */}
          {data.stage !== 'CLOSED' && (
            <LegitimacySection subject={{ kind: 'task', task: data }} />
          )}
          {standing ? <StandingSection task={data} /> : <TaskClosureSection task={data} />}
        </div>
      </div>

      {/* Благодарность за работу (`BR-RECOG-3`). Кому уйдёт признание,
          решает сервер; клиент называет работу для человека. */}
      <RecognitionForm
        kind="TASK"
        subjectId={data.id}
        toWhom={
          data.leaderName
            ? `${standing ? 'держателю' : 'лидеру'} задачи ${data.leaderName}`
            : 'исполнителю задачи'
        }
      />
    </div>
  );
}

/**
 * Причина окончания словами (`BR-TASK-7`).
 *
 * <p>Перевод строки сервера в подпись, а не правило: клиент не решает, почему
 * задача закончилась, — он только называет присланную причину.
 */
const endReasonLabel: Record<NonNullable<Task['endReason']>, string> = {
  COMPLETED: 'выполнена',
  TERMINATED: 'прекращена сообществом',
  TERM_EXPIRED: 'срок истёк',
};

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
      {/* Денежный блок — только если сервер прислал бюджет и задача ещё идёт
          (`BR-WEB-15`). Работа без денег не показывает ни бюджета, ни
          остатка, ни нулей (`BR-BUDGET-12`); блок отчётов остаётся на месте. */}
      {data.budget != null && task.stage !== 'CLOSED' && (
        <section className="card stack" aria-labelledby="budget-title">
          <h2 id="budget-title">Бюджет</h2>
          <div className="row">
            <span className="badge">бюджет задачи {formatMoney(data.budget)}</span>
            <span className="badge">потрачено {formatMoney(data.spent)}</span>
            {data.remaining != null && (
              <span className="badge badge-accent">
                остаток {formatMoney(data.remaining)}
              </span>
            )}
          </div>
          <div
            className="scale"
            role="img"
            aria-label={`Потрачено ${data.spent} из ${data.budget}`}
          >
            <div
              className="scale-fill"
              style={{
                width: `${Math.min(100, (data.spent / data.budget) * 100)}%`,
              }}
            />
          </div>
        </section>
      )}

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

      {data.canSpend && data.remaining != null && (
        <SpendForm taskId={taskId} remaining={data.remaining} />
      )}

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

/**
 * Постоянная работа: ставка, подписки, подтверждение и претензия
 * (`BR-WORK-2` – `BR-WORK-6`, `BR-VOTE-17`).
 *
 * <p>Заменяет состояние закрытия (`BR-TASK-3`): у постоянной работы нет
 * «выполнено / не выполнено» — она кончается сроком или решением сообщества
 * (`BR-WORK-7`), поэтому кнопки запуска закрытия здесь нет вовсе.
 *
 * <p>Все числа и все признаки «что я могу сделать» приходят с сервера
 * (`BR-WEB-5`): клиент не делит ставку между подписчиками и не решает сам,
 * закрыт ли разбор претензии. Каждое действие возвращает карточку с уже
 * пересчитанным состоянием, поэтому после нажатия клиент просто перечитывает её.
 */
function StandingSection({ task }: { task: Task }) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const standing = task.standing;

  const refresh = () => {
    queryClient.invalidateQueries({ queryKey: ['task', task.id] });
    queryClient.invalidateQueries({ queryKey: ['tasks'] });
    queryClient.invalidateQueries({ queryKey: ['recognition'] });
  };

  const subscribe = useMutation({
    mutationFn: () => api.subscribeToTask(task.id),
    onSuccess: refresh,
  });
  const unsubscribe = useMutation({
    mutationFn: () => api.unsubscribeFromTask(task.id),
    onSuccess: refresh,
  });
  const confirm = useMutation({
    mutationFn: () => api.confirmStandingTask(task.id),
    onSuccess: refresh,
  });
  const complain = useMutation({
    mutationFn: () => api.complainAboutTask(task.id),
    onSuccess: refresh,
  });
  const vote = useMutation({
    mutationFn: (terminate: boolean) => api.voteOnComplaint(task.id, terminate),
    onSuccess: refresh,
  });

  if (!standing) {
    return null;
  }

  const pending =
    subscribe.isPending ||
    unsubscribe.isPending ||
    confirm.isPending ||
    complain.isPending ||
    vote.isPending;
  const mutationError = subscribe.error ?? unsubscribe.error ?? confirm.error
    ?? complain.error ?? vote.error;
  const closed = task.stage === 'CLOSED';

  return (
    <section className="card stack" aria-labelledby="standing-title">
      <h2 id="standing-title">Постоянная работа</h2>

      {mutationError && (
        <Alert tone="error">
          {mutationError instanceof ApiError
            ? mutationError.message
            : 'Действие не сохранилось.'}
        </Alert>
      )}

      <div className="row">
        <span className="badge badge-accent">{formatMoney(standing.rate)} в сутки</span>
        <span className="badge">
          {standing.termEnd ? `до ${formatDate(standing.termEnd)}` : 'бессрочная'}
        </span>
        <span className="badge">
          {standing.subscribers}{' '}
          {plural(standing.subscribers, 'подписчик', 'подписчика', 'подписчиков')}
        </span>
      </div>

      <div className="row">
        <span className="badge">покрыто {formatMoney(standing.covered)}</span>
        {standing.shortfall > 0 ? (
          <span className="badge badge-warning">
            недобор {formatMoney(standing.shortfall)}
          </span>
        ) : (
          <span className="badge badge-success">ставка покрыта</span>
        )}
        {standing.myShare != null && (
          <span className="badge">моя доля {formatMoney(standing.myShare)}</span>
        )}
      </div>

      {standing.shortfall > 0 && !closed && (
        <p className="small muted">
          Недобор — часть ставки, которую пока никто не оплачивает. Работа от
          этого не останавливается: сообщество видит, что обязанность держится на
          меньшем числе людей.
        </p>
      )}

      {/* Подписка (`BR-WORK-3`): добровольная доля, а не голос и не власть. */}
      {!closed && (
        <div className="row">
          {standing.subscribed ? (
            <Button
              variant="ghost"
              disabled={pending}
              onClick={() => unsubscribe.mutate()}
            >
              {unsubscribe.isPending ? 'Отписываемся…' : 'Отписаться'}
            </Button>
          ) : standing.canSubscribe ? (
            <Button
              variant="primary"
              disabled={pending}
              onClick={() => subscribe.mutate()}
            >
              {subscribe.isPending ? 'Подписываемся…' : 'Подписаться'}
            </Button>
          ) : (
            <span className="small muted">
              {standing.holder
                ? 'Вы держатель: на свою работу подписаться нельзя.'
                : 'Подписка недоступна.'}
            </span>
          )}
        </div>
      )}

      {/* Подтверждение продолжения (`BR-WORK-5`). Без него работа не
          заканчивается — она ждёт нового держателя. */}
      {!closed && (
        <div className="stack">
          {standing.periodConfirmedAt ? (
            <p className="small muted">
              Период подтверждён {formatDateTime(standing.periodConfirmedAt)}.
            </p>
          ) : standing.canConfirm ? (
            <div className="row">
              <Button
                variant="primary"
                disabled={pending}
                onClick={() => confirm.mutate()}
              >
                {confirm.isPending ? 'Подтверждаем…' : 'Подтвердить продолжение'}
              </Button>
              <span className="small muted">
                Без подтверждения оплата останавливается, и работа ждёт нового
                держателя.
              </span>
            </div>
          ) : (
            <p className="small muted">
              {standing.holder
                ? 'Текущий период подтверждён.'
                : 'Продолжение подтверждает держатель работы.'}
            </p>
          )}
        </div>
      )}

      {/* Претензия (`BR-WORK-6`, `BR-VOTE-17`). */}
      {standing.complaintOpen ? (
        <div className="stack">
          <h3>Разбор претензии</h3>
          {standing.complaintStatus && <p>{standing.complaintStatus}</p>}
          {standing.complaintDeadline && (
            <p className="small muted">
              Голосование закроется {formatDeadline(standing.complaintDeadline)}.
            </p>
          )}
          <div className="vote-row">
            <button
              type="button"
              className="vote-btn"
              data-choice="yes"
              aria-pressed={standing.myComplaintVote === false}
              disabled={pending || closed}
              onClick={() => vote.mutate(false)}
            >
              Продолжать
            </button>
            <button
              type="button"
              className="vote-btn"
              data-choice="no"
              aria-pressed={standing.myComplaintVote === true}
              disabled={pending || closed}
              onClick={() => vote.mutate(true)}
            >
              Прекратить
            </button>
          </div>
        </div>
      ) : (
        !closed &&
        standing.canComplain && (
          <div className="row">
            <Button variant="ghost" disabled={pending} onClick={() => complain.mutate()}>
              {complain.isPending ? 'Отправляем…' : 'Подать претензию'}
            </Button>
            <span className="small muted">
              Претензия останавливает оплату и открывает голосование сообщества.
            </span>
          </div>
        )
      )}
    </section>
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
