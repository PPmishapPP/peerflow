import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { Avatar, ErrorState, Skeleton } from '../../shared/ui/components';

/**
 * Профиль (`BR-REP-2`, `BR-LEGIT-3`).
 *
 * <p>Репутация и передачи доверия приходят одним ответом, поэтому на экране
 * они не могут относиться к разным моментам времени. Пустой список передач —
 * это не «задач нет», а «доверие осталось у себя», и так и подписано.
 */
export function ProfileScreen() {
  const { api, state } = useSession();

  const legitimacy = useQuery({
    queryKey: ['me', 'legitimacy'],
    queryFn: () => api.myLegitimacy(),
  });

  const profile = state.status === 'authenticated' ? state.profile : null;
  if (!profile) {
    return null;
  }

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Профиль</h1>
      </header>

      <section className="card stack" aria-labelledby="profile-title">
        <div className="row">
          <Avatar name={profile.displayName} />
          <div>
            <h2 id="profile-title">{profile.displayName}</h2>
            <p className="small muted">@{profile.login}</p>
          </div>
        </div>
        {profile.about && <p className="message-text">{profile.about}</p>}
      </section>

      <section className="card stack" aria-labelledby="reputation-title">
        <div className="row">
          <h2 id="reputation-title">Репутация</h2>
          <span className="spacer" />
          {legitimacy.isLoading ? (
            <span className="muted small">…</span>
          ) : (
            <strong>{legitimacy.data?.reputation ?? 0}</strong>
          )}
        </div>
        <p className="small muted">
          Репутация — витрина выполненных задач. Она не даёт власти и не заменяет голос.
        </p>
      </section>

      <section className="card stack" aria-labelledby="delegations-title">
        <h2 id="delegations-title">Кому передано доверие</h2>

        {legitimacy.isLoading && <Skeleton count={1} />}

        {legitimacy.isError && (
          <ErrorState
            message="Не удалось загрузить передачи доверия."
            onRetry={() => void legitimacy.refetch()}
          />
        )}

        {legitimacy.data && legitimacy.data.delegations.length === 0 && (
          <p className="muted">
            По активным задачам доверие осталось у вас — вы голосуете своей долей сами.
          </p>
        )}

        {legitimacy.data && legitimacy.data.delegations.length > 0 && (
          <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
            {legitimacy.data.delegations.map((delegation) => {
              // Строка ведёт туда, где живёт доверие: работа — задача,
              // обсуждение — предложение (`BR-LEGIT-2`, `BR-TASK-2`).
              const to = delegation.taskId
                ? `/tasks/${delegation.taskId}`
                : `/proposals/${delegation.proposalId}`;
              return (
                <li className="row" key={delegation.taskId ?? delegation.proposalId}>
                  <Link to={to}>{delegation.title}</Link>
                  <span className="spacer" />
                  <span className="small muted">
                    {delegation.recipientName
                      ? `передано: ${delegation.recipientName}`
                      : 'доверие у себя'}
                  </span>
                </li>
              );
            })}
          </ul>
        )}
      </section>
    </div>
  );
}
