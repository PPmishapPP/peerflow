import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Chip, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar } from '../../shared/ui/PersonAvatar';
import { formatDateTime, formatDeadline, formatMoney, plural } from '../../shared/format';
import type { Proposal, ProposalSort } from '../../shared/api/types';
import { ProposalMarks, voteIsClosed } from './ProposalParts';

const proposalSortOptions: Array<{ value: ProposalSort; label: string }> = [
  { value: 'relevant', label: 'По делу' },
  { value: 'budget', label: 'По бюджету' },
  { value: 'new', label: 'Новые' },
];

/**
 * Раздел «Предложения» (`BR-RANK-4`–`BR-RANK-6`, `BR-WEB-8`).
 *
 * <p>«Задачи» и «Предложения» — не секции одного списка, а два раздела с
 * разными адресами и шкалами (`BR-RANK-5`): у задачи место определяет цена
 * лидера или новизна, у предложения — значимость меток. Здесь только то, по
 * чему решения ещё нет: принятое предложение ушло в «Задачи».
 *
 * <p>Состав и порядок приходят с сервера (`BR-WEB-5`): клиент рисует
 * присланное и не пересортировывает. Флаг «ждёт оценки» — только повод
 * нарисовать заголовок блока; сам блок уже стоит первым (`BR-REL-3`).
 */
export function ProposalListScreen() {
  const { api, realtime } = useSession();
  const [sort, setSort] = useState<ProposalSort>('relevant');

  const proposals = useQuery({
    queryKey: ['proposals', sort],
    queryFn: () => api.proposals(sort),
  });

  useLiveRefresh(realtime, ['proposals']);

  const discussing = proposals.data ?? [];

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

      {proposals.isLoading && <Skeleton count={4} />}

      {proposals.isError && (
        <ErrorState
          message="Не удалось загрузить список."
          onRetry={() => void proposals.refetch()}
        />
      )}

      {proposals.data && (
        <section className="stack" aria-labelledby="section-proposals">
          <div className="row">
            <h2 className="section-title" id="section-proposals">
              Обсуждаются
              <span className="count-pill">{discussing.length}</span>
            </h2>
            <span className="spacer" />
            <div className="chips" role="group" aria-label="Сортировка предложений">
              {proposalSortOptions.map((option) => (
                <Chip
                  key={option.value}
                  active={sort === option.value}
                  onClick={() => setSort(option.value)}
                >
                  {option.label}
                </Chip>
              ))}
            </div>
          </div>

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
        <span className="row muted small">
          <PersonAvatar
            userId={proposal.authorId}
            name={proposal.authorName}
            hasAvatar={proposal.authorHasAvatar}
          />
          {/* Вся карточка — ссылка в предложение, поэтому имя здесь текстом:
              вложенные ссылки недопустимы. */}
          <span>
            {proposal.authorName} · {formatDateTime(proposal.createdAt)}
          </span>
        </span>
        <span className="row small">
          {proposal.kind === 'STANDING' ? (
            <>
              <span className="badge">{formatMoney(proposal.rate ?? 0)} в сутки</span>
              {/* Денежный бюджет — отдельно от ставки и только если он есть
                  (`BR-BUDGET-11`, `BR-BUDGET-13`, `BR-WEB-15`). */}
              {proposal.monthlyBudget != null && (
                <span className="badge">{formatMoney(proposal.monthlyBudget)} в месяц</span>
              )}
            </>
          ) : (
            // Работа без денег не показывает «0 ₽» (`BR-BUDGET-12`).
            proposal.budget != null && (
              <span className="badge">{formatMoney(proposal.budget)} потолок</span>
            )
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
