import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, ErrorState, Skeleton } from '../../shared/ui/components';
import { formatDeadline } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import type { Task } from '../../shared/api/types';

/**
 * Состояние закрытия задачи (`BR-LIFE-8`, `BR-LIFE-9`, `BR-VOTE-5`,
 * `BR-OVER-9`, `BR-TASK-5`).
 *
 * <p>Лидер лишь запускает процедуру, решает сообщество. Ответ «не выполнено»
 * возвращает задачу в работу; при закрытии остаток легитимности лидера
 * становится репутацией — это показывает сервер (`reputationAwarded`).
 *
 * <p>Кнопка запуска видна только действующему лидеру: признак `task.leader`
 * посчитал сервер, и клиент не выводит его сам (`BR-WEB-5`). В закрытой задаче
 * голосование только читается (`BR-TASK-5`).
 */
export function TaskClosureSection({ task }: { task: Task }) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const taskId = task.id;

  const closure = useQuery({
    queryKey: ['closure', taskId],
    queryFn: () => api.closure(taskId),
  });

  const invalidate = () => {
    queryClient.invalidateQueries({ queryKey: ['closure', taskId] });
    queryClient.invalidateQueries({ queryKey: ['task', taskId] });
    queryClient.invalidateQueries({ queryKey: ['report', taskId] });
    queryClient.invalidateQueries({ queryKey: ['proposals'] });
  };

  const open = useMutation({
    mutationFn: () => api.openClosure(taskId),
    onSuccess: invalidate,
  });

  const vote = useMutation({
    mutationFn: (completed: boolean) => api.voteClosure(taskId, completed),
    onSuccess: invalidate,
  });

  if (closure.isLoading) {
    return <Skeleton count={1} />;
  }

  if (closure.isError) {
    return (
      <ErrorState
        message="Не удалось открыть закрытие."
        onRetry={() => void closure.refetch()}
      />
    );
  }

  const data = closure.data;
  if (!data) {
    return null;
  }

  const myVote = data.myVote?.completed ?? null;
  const mutationError = open.error ?? vote.error;
  const closed = task.stage === 'CLOSED';

  return (
    <section className="card stack" aria-labelledby="closure-title">
      <h2 id="closure-title">Закрытие задачи</h2>

      {mutationError && (
        <Alert tone="error">
          {mutationError instanceof ApiError
            ? mutationError.message
            : 'Действие не сохранилось.'}
        </Alert>
      )}

      {data.status && <p>{data.status}</p>}

      {data.reputationAwarded > 0 && (
        <Alert tone="info">
          Задача закрыта как выполненная. Лидер получил репутацию: {data.reputationAwarded}.
        </Alert>
      )}

      {!closed && !data.open && data.deadline == null && (
        <div className="stack">
          <p className="muted">
            Процедуру закрытия запускает лидер задачи. Сообщество решает большинством
            проголосовавших.
          </p>
          {task.leader ? (
            <div>
              <Button variant="primary" onClick={() => open.mutate()} disabled={open.isPending}>
                {open.isPending ? 'Запускаем…' : 'Запустить закрытие'}
              </Button>
            </div>
          ) : (
            <p className="small muted">
              Вы не лидер этой задачи — запуск закрытия доступен только лидеру.
            </p>
          )}
        </div>
      )}

      {(data.open || data.deadline != null) && (
        <div className="stack">
          <div className="tally" aria-hidden="true">
            <div
              className="tally-for"
              style={{
                width: `${
                  data.votesFor + data.votesAgainst > 0
                    ? (data.votesFor / (data.votesFor + data.votesAgainst)) * 100
                    : 0
                }%`,
              }}
            />
            <div
              className="tally-against"
              style={{
                width: `${
                  data.votesFor + data.votesAgainst > 0
                    ? (data.votesAgainst / (data.votesFor + data.votesAgainst)) * 100
                    : 0
                }%`,
              }}
            />
          </div>
          <p className="small muted">
            выполнено {data.votesFor} · не выполнено {data.votesAgainst}
            {data.deadline ? ` · закроется ${formatDeadline(data.deadline)}` : ''}
          </p>

          {data.open ? (
            <div className="vote-row">
              <button
                type="button"
                className="vote-btn"
                data-choice="yes"
                aria-pressed={myVote === true}
                disabled={vote.isPending}
                onClick={() => vote.mutate(true)}
              >
                Выполнено
              </button>
              <button
                type="button"
                className="vote-btn"
                data-choice="no"
                aria-pressed={myVote === false}
                disabled={vote.isPending}
                onClick={() => vote.mutate(false)}
              >
                Не выполнено
              </button>
            </div>
          ) : (
            <p className="small muted">Голосование закрыто.</p>
          )}
        </div>
      )}
    </section>
  );
}
