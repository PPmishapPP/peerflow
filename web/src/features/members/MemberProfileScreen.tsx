import { useQuery } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDate, formatDateTime, formatTenure } from '../../shared/format';
import { ReputationShowcase } from '../reputation/ReputationShowcase';

/**
 * Профиль другого члена сообщества (`BR-JOIN-9`, `BR-LEGIT-8`,
 * `BR-VOTE-16`, `BR-WEB-13`).
 *
 * <p>Карточка, репутация, голоса по предложениям и передачи доверия приходят
 * одним ответом (`GET /api/members/{userId}/overview`): экран показывает один
 * момент времени, а не четыре. Иначе голосование, закрытое между запросами,
 * выглядело бы одновременно открытым и решённым.
 *
 * <p>Репутация показана записями, а сумма — её сводкой (`BR-RECOG-4`): по
 * каждой строке видно, кто признал и за какую работу.
 *
 * <p>Стадии, состояния голосования и признак идущего закрытия — ответ сервера
 * (`BR-WEB-5`): клиент показывает их, но не выводит из дат и счётчиков сам.
 *
 * <p>Пустой блок объясняется словами (`BR-WEB-13`): «нет голосов» и «доверие
 * осталось у себя» — разные состояния, и ни одно из них не ошибка загрузки.
 */
export function MemberProfileScreen() {
  const { api, realtime } = useSession();
  const { userId } = useParams<{ userId: string }>();

  const profile = useQuery({
    queryKey: ['members', userId, 'overview'],
    queryFn: () => api.memberOverview(userId as string),
    enabled: Boolean(userId),
  });

  useLiveRefresh(realtime, ['members']);

  const data = profile.data;

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Профиль члена</h1>
        <div className="screen-header-actions">
          <Link to="/members" className="btn btn-ghost">
            К списку
          </Link>
        </div>
      </header>

      {profile.isLoading && <Skeleton count={3} />}

      {profile.isError && (
        <ErrorState
          message="Не удалось загрузить профиль. Возможно, человек больше не в сообществе."
          onRetry={() => void profile.refetch()}
        />
      )}

      {data && (
        <>
          <section className="card stack" aria-labelledby="member-title">
            <div className="row">
              <PersonAvatar
                userId={data.member.id}
                name={data.member.displayName}
                hasAvatar={data.member.hasAvatar}
                revision={data.member.avatarPath}
                size="lg"
              />
              <div className="stack" style={{ gap: 2 }}>
                <h2 id="member-title">{data.member.displayName}</h2>
                {data.member.about ? (
                  <p className="message-text">{data.member.about}</p>
                ) : (
                  <p className="muted small">Рассказ о себе не заполнен.</p>
                )}
              </div>
            </div>
            <p className="small muted">
              В сообществе с {formatDate(data.member.joinedAt)} ·{' '}
              {formatTenure(data.member.joinedAt)}
              {/* Дата вступления и стаж — из одного значения сервера (`BR-WEB-5`). */}
            </p>
            <p className="small muted">
              Аккаунт зарегистрирован{' '}
              {formatDate(data.registeredAt)}
              {/* Регистрация — отдельная дата, а не дата вступления (`BR-JOIN-9`). */}
            </p>
          </section>

          <section className="card stack" aria-labelledby="member-reputation-title">
            <div className="row">
              <h2 id="member-reputation-title">Репутация</h2>
              <span className="spacer" />
              {/* Репутация посчитана сервером (`BR-WEB-5`). */}
              <strong>{data.reputation}</strong>
            </div>
            <p className="small muted">
              Репутация — витрина признанной работы. Она не даёт власти и не
              заменяет голос.
            </p>
            {/* Сумма — сводка записей (`BR-RECOG-4`): видно, кто и за что
                признал, а не только число. */}
            <ReputationShowcase entries={data.reputationEntries} />
          </section>

          <section className="card stack" aria-labelledby="member-votes-title">
            <h2 id="member-votes-title">Голоса по предложениям</h2>

            {data.votes.length === 0 ? (
              <p className="muted">
                Этот член ещё не голосовал по предложениям сообщества.
              </p>
            ) : (
              <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
                {data.votes.map((vote) => (
                  <li className="stack" key={vote.proposalId} style={{ gap: 4 }}>
                    <div className="row">
                      <Link to={`/proposals/${vote.proposalId}`}>{vote.title}</Link>
                      <span className="spacer" />
                      <span className="badge">{vote.stage}</span>
                    </div>
                    <span className="small muted">
                      голос: {vote.inFavor ? 'за' : 'против'} · за {vote.votesFor}, против{' '}
                      {vote.votesAgainst}
                    </span>
                    <span className="small muted">
                      {/* Состояние голосования — текст сервера (`BR-WEB-5`). */}
                      {vote.votingStatus} · голос отдан {formatDateTime(vote.castAt)}
                    </span>
                    {vote.taskId && (
                      <Link className="small" to={`/tasks/${vote.taskId}`}>
                        Открыть задачу
                      </Link>
                    )}
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className="card stack" aria-labelledby="member-delegations-title">
            <h2 id="member-delegations-title">Кому передано доверие</h2>

            {data.delegations.length === 0 ? (
              <p className="muted">
                Нет активных предложений и задач, по которым этот человек мог бы
                распорядиться доверием.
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
        </>
      )}
    </div>
  );
}
