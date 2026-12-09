import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDateTime, formatDeadline, formatMoney } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import { DiscussionSection } from '../discussion/DiscussionSection';
import { LegitimacySection } from '../legitimacy/LegitimacySection';
import { ProposalMarks, voteIsClosed } from './ProposalParts';
import { ProposalRenderer } from './ProposalRenderer';

/**
 * Карточка предложения (`BR-VOTE-4`, `BR-VOTE-13`, `BR-REL-1`, `BR-LIFE-2`).
 *
 * <p>Голос один на человека и меняет сторону при повторном нажатии — это
 * держит сервер, клиент только показывает `myVote` из ответа. Под карточкой —
 * обсуждение и легитимность; на широком экране они идут второй колонкой, на
 * телефоне — друг под другом (`BR-WEB-2`).
 *
 * <p>После решения предложение становится архивом (`BR-LIFE-2`): голосование,
 * метки и форма сообщения скрываются, обсуждение и голоса остаются для
 * чтения. Работа переезжает в задачу, и отсюда есть переход к ней
 * (`BR-TASK-2`): дальше всё, что касается исполнения, живёт там.
 */
export function ProposalDetailScreen() {
  const { api, realtime } = useSession();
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

  return (
    <div className="screen">
      <header className="screen-header">
        <Link to="/proposals" className="small">
          ← К предложениям
        </Link>
      </header>

      <div className="two-column">
        <div className="stack">
          <article className="card stack">
            <div className="stack">
              <div className="row">
                <span className="badge">{stageLabel[item.stage]}</span>
                {item.waitingForReview && !closed && (
                  <span className="badge badge-warning">Ждёт оценки</span>
                )}
              </div>
              <h1>{item.title}</h1>
              <p className="row muted small">
                <PersonAvatar
                  userId={item.authorId}
                  name={item.authorName}
                  hasAvatar={item.authorHasAvatar}
                />
                <span>
                  <PersonName userId={item.authorId} name={item.authorName} /> · внесено{' '}
                  {formatDateTime(item.createdAt)}
                </span>
              </p>
            </div>

            <ProposalRenderer
              description={item.description}
              images={item.images}
              polls={item.polls}
              proposalId={item.id}
            />

            <div className="row">
              {item.kind === 'STANDING' ? (
                <>
                  <span className="badge">
                    {formatMoney(item.rate ?? 0)} в сутки
                  </span>
                  {item.monthlyBudget != null && (
                    <span className="badge">{formatMoney(item.monthlyBudget)} в месяц</span>
                  )}
                </>
              ) : (
                // Работа без денег не показывает «0 ₽» (`BR-BUDGET-12`).
                item.budget != null && (
                  <span className="badge">{formatMoney(item.budget)} потолок</span>
                )
              )}
              <span className="spacer" />
              {!closed ? (
                <ProposalMarks proposal={item} />
              ) : (
                <span className="small muted">
                  метки {item.up} вверх · {item.down} вниз
                </span>
              )}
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
              {item.taskId && (
                <Link to={`/tasks/${item.taskId}`} className="btn btn-primary">
                  Перейти к задаче
                </Link>
              )}
            </div>

            {closed && (
              <p className="small muted">
                Предложение решено и открыто только для чтения: обсуждение и голоса видны, но
                новые сообщения и метки не принимаются. Работа ведётся в задаче.
              </p>
            )}
          </article>

          {item.stage === 'DISCUSSION' && <LegitimacySection subject={{ kind: 'proposal', proposal: item }} />}
        </div>

        <DiscussionSection proposalId={item.id} readOnly={closed} />
      </div>
    </div>
  );
}

const stageLabel = {
  DISCUSSION: 'На обсуждении',
  ACCEPTED: 'Принято — есть задача',
  REJECTED: 'Отклонено',
} as const;

function share(votesFor: number, votesAgainst: number, positive: boolean): number {
  const total = votesFor + votesAgainst;
  if (total <= 0) {
    return 0;
  }
  return ((positive ? votesFor : votesAgainst) / total) * 100;
}
