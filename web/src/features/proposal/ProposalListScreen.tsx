import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Chip, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDateTime, formatDeadline, formatMoney, plural } from '../../shared/format';
import type { Proposal, ProposalSort, Task, TaskSort } from '../../shared/api/types';
import { ProposalMarks, voteIsClosed } from './ProposalParts';

const proposalSortOptions: Array<{ value: ProposalSort; label: string }> = [
  { value: 'relevant', label: 'По делу' },
  { value: 'budget', label: 'По бюджету' },
  { value: 'new', label: 'Новые' },
];

const taskSortOptions: Array<{ value: TaskSort; label: string }> = [
  { value: 'price', label: 'По цене' },
  { value: 'new', label: 'Новые' },
];

/**
 * Главный список двумя разделами (`BR-RANK-4`–`BR-RANK-6`, `BR-WEB-8`).
 *
 * <p>«Задачи» и «Предложения» — не секции одного списка, а два раздела с
 * разными шкалами (`BR-RANK-5`): у задачи место определяет цена лидера или
 * новизна, у предложения — значимость меток. Поэтому у каждого раздела свой
 * переключатель, и выбранный порядок в одном не сбрасывает другой
 * (`BR-WEB-8`).
 *
 * <p>Состав, порядок и разделы приходят с сервера (`BR-WEB-5`): клиент рисует
 * присланное и не пересортировывает. Флаг «ждёт оценки» — только повод
 * нарисовать заголовок блока; сам блок уже стоит первым (`BR-REL-3`).
 */
export function ProposalListScreen() {
  const { api, realtime } = useSession();
  const [sort, setSort] = useState<ProposalSort>('relevant');
  const [taskSort, setTaskSort] = useState<TaskSort>('price');

  const proposals = useQuery({
    queryKey: ['proposals', sort, taskSort],
    queryFn: () => api.proposals(sort, taskSort),
  });

  useLiveRefresh(realtime, ['proposals', 'task']);

  const tasks = proposals.data?.tasks ?? [];
  const discussing = proposals.data?.proposals ?? [];

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Сообщество</h1>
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
        <div className="stack" style={{ gap: 32 }}>
          <section className="stack" aria-labelledby="section-tasks">
            <div className="row">
              <h2 className="section-title" id="section-tasks">
                Задачи
                <span className="count-pill">{tasks.length}</span>
              </h2>
              <span className="spacer" />
              <div className="chips" role="group" aria-label="Сортировка задач">
                {taskSortOptions.map((option) => (
                  <Chip
                    key={option.value}
                    active={taskSort === option.value}
                    onClick={() => setTaskSort(option.value)}
                  >
                    {option.label}
                  </Chip>
                ))}
              </div>
            </div>

            {tasks.length === 0 ? (
              <EmptyState>Задач в работе пока нет.</EmptyState>
            ) : (
              <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
                {tasks.map((task) => (
                  <li key={task.id}>
                    <TaskCard task={task} />
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className="stack" aria-labelledby="section-proposals">
            <div className="row">
              <h2 className="section-title" id="section-proposals">
                Предложения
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
        </div>
      )}
    </div>
  );
}

/** Заголовок «Ждёт оценки» ставится один раз — перед первым неоценённым. */
function hasWaitingComparedBefore(items: Proposal[], index: number): boolean {
  return items.slice(0, index).some((item) => item.waitingForReview);
}

/**
 * Строка задачи (`BR-TASK-2`, `BR-TASK-4`).
 *
 * <p>Меток «по делу» у задачи нет: её место задаёт цена лидера, а метки
 * предложения на порядок не переносятся (`BR-RANK-6`).
 */
function TaskCard({ task }: { task: Task }) {
  return (
    <article className="card stack">
      <Link to={`/tasks/${task.id}`} className="card-link stack">
        <span className="card-title">{task.title}</span>
        <span className="muted small">принято {formatDateTime(task.createdAt)}</span>
        <span className="row small">
          <span className="badge">{formatMoney(task.ceiling)} потолок</span>
          {task.taskBudget != null ? (
            <span className="badge badge-accent">{formatMoney(task.taskBudget)} цена лидера</span>
          ) : (
            <span className="badge">лидера нет</span>
          )}
        </span>
      </Link>
      <div className="row">
        {task.leaderName && (
          <PersonAvatar
            userId={task.leaderId}
            name={task.leaderName}
            hasAvatar={task.leaderHasAvatar}
          />
        )}
        <span className="small muted">
          {task.leaderName ? (
            <>
              лидер <PersonName userId={task.leaderId} name={task.leaderName} />
            </>
          ) : (
            'ждёт поддержанного кандидата'
          )}
        </span>
        {task.closureOpen && <span className="badge badge-warning">идёт закрытие</span>}
      </div>
    </article>
  );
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
          <span className="badge">{formatMoney(proposal.budget)} потолок</span>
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
