import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { ApplicantAvatar } from '../../shared/ui/PersonAvatar';
import { formatDateTime } from '../../shared/format';
import { ApiError } from '../../shared/api/client';

/**
 * Очередь заявок для действующего члена (`BR-JOIN-5`, `BR-VOTE-8`).
 *
 * <p>Прогресс до порога показывает сервер (`accepts` / `required`); клиент его
 * не пересчитывает, иначе после приёма заявителя порог «поехал» бы на экране.
 * Повторный голос сервер отвергает, поэтому кнопки после голоса блокируются.
 */
export function JoinRequestsScreen() {
  const { api } = useSession();
  const queryClient = useQueryClient();

  const requests = useQuery({
    queryKey: ['join-requests', 'pending'],
    queryFn: () => api.pendingJoinRequests(),
  });

  const vote = useMutation({
    mutationFn: ({ id, accept }: { id: string; accept: boolean }) =>
      api.voteJoinRequest(id, accept),
    onSettled: () => {
      queryClient.invalidateQueries({ queryKey: ['join-requests', 'pending'] });
    },
  });

  if (requests.isLoading) {
    return <Skeleton count={3} />;
  }

  if (requests.isError) {
    return (
      <ErrorState
        message="Не удалось загрузить заявки."
        onRetry={() => void requests.refetch()}
      />
    );
  }

  const items = requests.data ?? [];

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Заявки на вступление</h1>
        <span className="count-pill">{items.length}</span>
      </header>

      {vote.isError && (
        <Alert tone="error">
          {vote.error instanceof ApiError ? vote.error.message : 'Не удалось проголосовать.'}
        </Alert>
      )}

      {items.length === 0 ? (
        <EmptyState>Открытых заявок нет — очередь пуста.</EmptyState>
      ) : (
        <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
          {items.map((request) => {
            const progress = request.required > 0 ? request.accepts / request.required : 0;
            const busy = vote.isPending && vote.variables?.id === request.id;
            return (
              <li className="card stack" key={request.id}>
                <div className="row">
                  <ApplicantAvatar
                    requestId={request.id}
                    name={request.applicantName}
                    hasAvatar={request.hasAvatar}
                  />
                  <div>
                    <div className="card-title">{request.applicantName}</div>
                    <div className="small muted">Подана {formatDateTime(request.createdAt)}</div>
                  </div>
                </div>
                {request.about && <p className="message-text">{request.about}</p>}
                <div className="stack">
                  <div className="tally" aria-hidden="true">
                    <div
                      className="tally-for"
                      style={{ width: `${Math.min(100, Math.max(0, progress * 100))}%` }}
                    />
                  </div>
                  <p className="small muted">
                    За приём: {request.accepts} из {request.required} нужных голосов
                    {request.votes > 0 ? `, всего голосов ${request.votes}` : ''}
                  </p>
                </div>
                {request.votedByMe ? (
                  <span className="badge">Вы уже голосовали</span>
                ) : (
                  <div className="vote-row">
                    <Button
                      variant="primary"
                      disabled={busy}
                      onClick={() => vote.mutate({ id: request.id, accept: true })}
                    >
                      Принять
                    </Button>
                    <Button
                      variant="danger"
                      disabled={busy}
                      onClick={() => vote.mutate({ id: request.id, accept: false })}
                    >
                      Отклонить
                    </Button>
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
