import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, ErrorState, Skeleton } from '../../shared/ui/components';
import { formatDateTime, formatDeadline, formatMoney } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import { DiscussionSection } from '../discussion/DiscussionSection';
import { LegitimacySection } from '../legitimacy/LegitimacySection';
import { ProposalMarks, voteIsClosed } from './ProposalParts';

/**
 * Карточка предложения (`BR-VOTE-4`, `BR-VOTE-13`, `BR-REL-1`).
 *
 * <p>Голос один на человека и меняет сторону при повторном нажатии — это
 * держит сервер, клиент только показывает `myVote` из ответа. Под карточкой —
 * обсуждение и легитимность; на широком экране они идут второй колонкой, на
 * телефоне — друг под другом (`BR-WEB-2`).
 */
export function ProposalDetailScreen() {
  const { api, realtime, state } = useSession();
  const { proposalId = '' } = useParams();
  const queryClient = useQueryClient();

  const proposal = useQuery({
    queryKey: ['proposal', proposalId],
    queryFn: () => api.proposal(proposalId),
    enabled: Boolean(proposalId),
  });

  useLiveRefresh(realtime, ['proposal']);

  const vote = useMutation({
    mutationFn: (inFavor: boolean) => api.voteProposal(proposalId, inFavor),
    onSuccess: (updated) => {
      queryClient.setQueryData(['proposal', proposalId], updated);
      queryClient.invalidateQueries({ queryKey: ['proposals'] });
      queryClient.invalidateQueries({ queryKey: ['legitimacy', proposalId] });
    },
  });

  if (proposal.isLoading) {
    return <Skeleton count={3} />;
  }

  if (proposal.isError) {
    return (
      <ErrorState
        message="Не удалось открыть предложение."
        onRetry={() => void proposal.refetch()}
      />
    );
  }

  const item = proposal.data;
  if (!item) {
    return <ErrorState message="Предложение не найдено." />;
  }

  const closed = voteIsClosed(item);
  const myVote = item.myVote?.inFavor ?? null;
  const author = state.status === 'authenticated' ? state.profile : null;
  const isLeaderView = item.stage === 'IN_WORK';

  return (
    <div className="screen">
      <header className="screen-header">
        <Link to="/" className="small">
          ← К списку
        </Link>
      </header>

      <div className="two-column">
        <div className="stack">
          <article className="card stack">
            <div className="stack">
              <div className="row">
                <span className="badge">{stageLabel[item.stage]}</span>
                {item.waitingForReview && <span className="badge badge-warning">Ждёт оценки</span>}
              </div>
              <h1>{item.title}</h1>
              <p className="muted small">
                {item.authorName} · внесено {formatDateTime(item.createdAt)}
              </p>
            </div>

            <p className="message-text">{item.description}</p>

            <div className="row">
              <span className="badge">{formatMoney(item.budget)} потолок</span>
              {item.taskBudget != null && (
                <span className="badge badge-accent">
                  {formatMoney(item.taskBudget)} цена действующего лидера
                </span>
              )}
              <span className="spacer" />
              <ProposalMarks proposal={item} />
            </div>

            {closed ? (
              <Alert tone="info">
                <div className="stack">
                  <strong>{item.votingStatus ?? 'Голосование закрыто'}</strong>
                  <span className="small">
                    делаем {item.votesFor} · не делаем {item.votesAgainst}
                  </span>
                </div>
              </Alert>
            ) : (
              <div className="stack">
                <div className="tally" aria-hidden="true">
                  <div
                    className="tally-for"
                    style={{ width: `${share(item.votesFor, item.votesAgainst, true)}%` }}
                  />
                  <div
                    className="tally-against"
                    style={{ width: `${share(item.votesFor, item.votesAgainst, false)}%` }}
                  />
                </div>
                <p className="small muted">
                  делаем {item.votesFor} · не делаем {item.votesAgainst}
                  {item.votingDeadline
                    ? ` · закроется ${formatDeadline(item.votingDeadline)}`
                    : ''}
                </p>
                <div className="vote-row">
                  <button
                    type="button"
                    className="vote-btn"
                    data-choice="yes"
                    aria-pressed={myVote === true}
                    disabled={vote.isPending}
                    onClick={() => vote.mutate(true)}
                  >
                    Делаем
                  </button>
                  <button
                    type="button"
                    className="vote-btn"
                    data-choice="no"
                    aria-pressed={myVote === false}
                    disabled={vote.isPending}
                    onClick={() => vote.mutate(false)}
                  >
                    Не делаем
                  </button>
                </div>
                <p className="small muted">
                  Голос можно менять до закрытия. Молчание не считается согласием.
                </p>
              </div>
            )}

            {vote.isError && (
              <Alert tone="error">
                {vote.error instanceof ApiError ? vote.error.message : 'Голос не сохранился.'}
              </Alert>
            )}

            <div className="row">
              {isLeaderView && (
                <>
                  <Link to={`/proposals/${item.id}/report`} className="btn btn-ghost">
                    Отчёт лидера
                  </Link>
                  <Link to={`/proposals/${item.id}/closure`} className="btn btn-ghost">
                    Закрытие задачи
                  </Link>
                </>
              )}
              {author && author.displayName === item.authorName && (
                <span className="badge">Ваше предложение — метки недоступны</span>
              )}
            </div>
          </article>

          <LegitimacySection proposal={item} />
        </div>

        <DiscussionSection proposalId={item.id} />
      </div>
    </div>
  );
}

const stageLabel = {
  DISCUSSION: 'На обсуждении',
  IN_WORK: 'В работе',
  CLOSED: 'Закрыто',
  REJECTED: 'Не делаем',
} as const;

function share(votesFor: number, votesAgainst: number, positive: boolean): number {
  const total = votesFor + votesAgainst;
  if (total <= 0) {
    return 0;
  }
  return ((positive ? votesFor : votesAgainst) / total) * 100;
}
