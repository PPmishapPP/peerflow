import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Chip, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { formatDateTime, formatDeadline, formatMoney, plural } from '../../shared/format';
import type { Proposal, ProposalSort } from '../../shared/api/types';
import { ProposalMarks, voteIsClosed } from './ProposalParts';

const sortOptions: Array<{ value: ProposalSort; label: string }> = [
  { value: 'relevant', label: 'По делу' },
  { value: 'budget', label: 'По бюджету' },
  { value: 'new', label: 'Новые' },
];

/**
 * Список предложений двумя секциями (`BR-RANK-4`–`BR-RANK-6`, `BR-REL-3`).
 *
 * <p>Секции, их состав и порядок приходят с сервера (`BR-WEB-5`): клиент
 * рисует «В работе» и «На обсуждении» как есть и не сортирует элементы сам.
 * Флаг «ждёт оценки» — только повод нарисовать заголовок блока; сам блок уже
 * стоит первым в присланном порядке (`BR-REL-3`).
 */
export function ProposalListScreen() {
  const { api, realtime } = useSession();
  const [sort, setSort] = useState<ProposalSort>('relevant');

  const proposals = useQuery({
    queryKey: ['proposals', sort],
    queryFn: () => api.proposals(sort),
  });

  useLiveRefresh(realtime, ['proposals']);

  const inWork = proposals.data?.inWork ?? [];
  const discussing = proposals.data?.discussing ?? [];

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Предложения</h1>
        <div className="screen-header-actions">
          <Link to="/proposals/new" className="btn btn-primary">
            Внести предложение
          </Link>
        </div>
      </header>

      <div className="chips" role="group" aria-label="Сортировка предложений">
        {sortOptions.map((option) => (
          <Chip
            key={option.value}
            active={sort === option.value}
            onClick={() => setSort(option.value)}
          >
            {option.label}
          </Chip>
        ))}
      </div>

      {proposals.isLoading && <Skeleton count={4} />}

      {proposals.isError && (
        <ErrorState
          message="Не удалось загрузить предложения."
          onRetry={() => void proposals.refetch()}
        />
      )}

      {proposals.data && (
        <div className="stack" style={{ gap: 20 }}>
          <section className="stack" aria-labelledby="section-in-work">
            <h2 className="section-title" id="section-in-work">
              В работе
              <span className="count-pill">{inWork.length}</span>
            </h2>
            {inWork.length === 0 ? (
              <EmptyState>Задач в работе пока нет.</EmptyState>
            ) : (
              <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
                {inWork.map((proposal) => (
                  <li key={proposal.id}>
                    <ProposalCard proposal={proposal} />
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className="stack" aria-labelledby="section-discussing">
            <h2 className="section-title" id="section-discussing">
              На обсуждении
              <span className="count-pill">{discussing.length}</span>
            </h2>

            {discussing.length === 0 ? (
              <EmptyState>Предложений на обсуждении нет.</EmptyState>
            ) : (
              <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
                {discussing.map((proposal, index) => (
                  <li key={proposal.id} className="stack">
                    {proposal.waitingForReview && !hasWaitingComparedBefore(discussing, index) && (
                      <h3 className="muted small">Ждёт оценки</h3>
                    )}
                    <ProposalCard proposal={proposal} />
                  </li>
                ))}
              </ul>
            )}
          </section>
        </div>
      )}
    </div>
  );
}

/** Заголовок «Ждёт оценки» ставится один раз — перед первым неоценённым. */
function hasWaitingComparedBefore(items: Proposal[], index: number): boolean {
  return items.slice(0, index).some((item) => item.waitingForReview);
}

function ProposalCard({ proposal }: { proposal: Proposal }) {
  const closed = voteIsClosed(proposal);
  return (
    <article className="card stack">
      <Link to={`/proposals/${proposal.id}`} className="card-link stack">
        <span className="card-title">{proposal.title}</span>
        <span className="muted small">
          {proposal.authorName} · {formatDateTime(proposal.createdAt)}
        </span>
        <span className="row small">
          <span className="badge">{formatMoney(proposal.budget)} потолок</span>
          {proposal.taskBudget != null && (
            <span className="badge badge-accent">
              {formatMoney(proposal.taskBudget)} цена лидера
            </span>
          )}
        </span>
      </Link>
      <div className="row">
        <span className="small muted">
          делаем {proposal.votesFor} · не делаем {proposal.votesAgainst}
        </span>
        {!closed && proposal.votingDeadline && (
          <span className="small muted">· {formatDeadline(proposal.votingDeadline)}</span>
        )}
        <span className="spacer" />
        <ProposalMarks proposal={proposal} />
        <span className="small muted" title="участников">
          {proposal.participants}{' '}
          {plural(proposal.participants, 'участник', 'участника', 'участников')}
        </span>
      </div>
      {closed && proposal.votingStatus && <Alert tone="info">{proposal.votingStatus}</Alert>}
    </article>
  );
}
