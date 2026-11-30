import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Button, ErrorState, Skeleton } from '../../shared/ui/components';
import { formatDeadline } from '../../shared/format';
import { ApiError } from '../../shared/api/client';

/**
 * Закрытие задачи (`BR-LIFE-8`, `BR-LIFE-9`, `BR-VOTE-5`).
 *
 * <p>Лидер лишь запускает процедуру, решает сообщество. Ответ «не выполнено»
 * возвращает задачу в работу; при закрытии остаток легитимности лидера
 * становится репутацией — это показывает сервер (`reputationAwarded`).
 */
export function CloseTaskScreen() {
  const { api, realtime, state } = useSession();
  const { proposalId = '' } = useParams();
  const queryClient = useQueryClient();

  const closure = useQuery({
    queryKey: ['closure', proposalId],
    queryFn: () => api.closure(proposalId),
    enabled: Boolean(proposalId),
  });

  useLiveRefresh(realtime, ['closure']);

  const invalidate = () => {
    queryClient.invalidateQueries({ queryKey: ['closure', proposalId] });
    queryClient.invalidateQueries({ queryKey: ['proposal', proposalId] });
    queryClient.invalidateQueries({ queryKey: ['proposals'] });
  };

  const open = useMutation({
    mutationFn: () => api.openClosure(proposalId),
    onSuccess: invalidate,
  });

  const vote = useMutation({
    mutationFn: (completed: boolean) => api.voteClosure(proposalId, completed),
    onSuccess: invalidate,
  });

  if (closure.isLoading) {
    return <Skeleton count={2} />;
  }

  if (closure.isError) {
    return (
      <ErrorState message="Не удалось открыть закрытие." onRetry={() => void closure.refetch()} />
    );
  }

  const data = closure.data;
  if (!data) {
    return <ErrorState message="Состояние закрытия недоступно." />;
  }

  const me = state.status === 'authenticated' ? state.profile.id : null;
  const isLeader = me != null && data.leaderId === me;
  const myVote = data.myVote?.completed ?? null;
  const mutationError = open.error ?? vote.error;

  return (
    <div className="screen">
      <header className="screen-header">
        <Link to={`/proposals/${proposalId}`} className="small">
          ← К задаче
        </Link>
        <h1>Выполнена ли задача</h1>
      </header>

      {mutationError && (
        <Alert tone="error">
          {mutationError instanceof ApiError ? mutationError.message : 'Действие не сохранилось.'}
        </Alert>
      )}

      <div className="card stack">
        {data.status && <p>{data.status}</p>}

        {data.reputationAwarded > 0 && (
          <Alert tone="info">
            Задача закрыта как выполненная. Лидер {data.leaderName ?? ''} получил репутацию:{' '}
            {data.reputationAwarded}.
          </Alert>
        )}

        {!data.open && data.deadline == null && (
          <div className="stack">
            <p className="muted">
              Процедуру закрытия запускает лидер задачи. Сообщество решает большинством
              проголосовавших.
            </p>
            {isLeader ? (
              <div>
                <Button
                  variant="primary"
                  onClick={() => open.mutate()}
                  disabled={open.isPending}
                >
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
              выполнено {data.votesFor} · не выполнено {data.votesAgainst} · членов{' '}
              {data.members}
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
      </div>
    </div>
  );
}
