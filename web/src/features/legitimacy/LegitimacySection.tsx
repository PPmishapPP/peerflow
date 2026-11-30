import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Avatar, Button, ErrorState, Skeleton } from '../../shared/ui/components';
import { formatMoney, plural } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import type { Proposal } from '../../shared/api/types';

/**
 * Легитимность и лидер задачи (`BR-LEGIT-2`, `BR-LEGIT-5`, `BR-LEADER-3`).
 *
 * <p>Шкала удержания приходит числами (`support`, `requiredSupport`): клиент
 * рисует по ним полоску и не считает проценты сам, иначе порог «ровно 70%»
 * разъехался бы между клиентами. Передать доверие можно только кандидату;
 * возврат — отдельное действие.
 */
export function LegitimacySection({ proposal }: { proposal: Proposal }) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [price, setPrice] = useState('');
  const [error, setError] = useState<string | null>(null);

  const board = useQuery({
    queryKey: ['legitimacy', proposal.id],
    queryFn: () => api.legitimacy(proposal.id),
  });

  const refresh = (updated: unknown) => {
    queryClient.setQueryData(['legitimacy', proposal.id], updated);
    queryClient.invalidateQueries({ queryKey: ['proposal', proposal.id] });
    queryClient.invalidateQueries({ queryKey: ['proposals'] });
    setError(null);
  };

  const fail = (caught: unknown) =>
    setError(caught instanceof ApiError ? caught.message : 'Действие не сохранилось.');

  const delegate = useMutation({
    mutationFn: (candidateId: string) => api.delegate(proposal.id, candidateId),
    onSuccess: refresh,
    onError: fail,
  });

  const revoke = useMutation({
    mutationFn: () => api.revokeLegitimacy(proposal.id),
    onSuccess: refresh,
    onError: fail,
  });

  const nominate = useMutation({
    mutationFn: (amount: number) => api.nominate(proposal.id, amount),
    onSuccess: (updated) => {
      setPrice('');
      refresh(updated);
    },
    onError: fail,
  });

  if (board.isLoading) {
    return <Skeleton count={1} />;
  }

  if (board.isError) {
    return (
      <ErrorState
        message="Не удалось загрузить легитимность."
        onRetry={() => void board.refetch()}
      />
    );
  }

  const data = board.data;
  if (!data) {
    return null;
  }

  const leader = data.leader;
  const amICandidate = data.candidates.some((candidate) => candidate.me);
  const leaderShare =
    leader && leader.initialSupport > 0
      ? Math.min(100, Math.round((leader.support / leader.initialSupport) * 100))
      : 0;

  return (
    <section className="card stack" aria-labelledby="legitimacy-title">
      <h2 id="legitimacy-title">Легитимность задачи</h2>

      {error && <Alert tone="error">{error}</Alert>}

      {leader && (
        <div className="stack">
          <div className="row">
            <Avatar name={leader.displayName} small />
            <strong>{leader.displayName}</strong>
            <span className="badge badge-accent">лидер</span>
            <span className="spacer" />
            <span className="small muted">{formatMoney(leader.taskBudget)}</span>
          </div>
          <div
            className="scale"
            role="img"
            aria-label={`Поддержка лидера ${leader.support} из ${leader.initialSupport}`}
          >
            <div
              className="scale-fill"
              data-low={leader.support < leader.requiredSupport ? 'true' : 'false'}
              style={{ width: `${leaderShare}%` }}
            />
          </div>
          <p className="small muted">
            Поддержка {leader.support} из {leader.initialSupport} · для удержания мандата нужно
            не меньше {leader.requiredSupport}. Ниже порога мандат утрачивается, а задача
            возвращается на обсуждение.
          </p>
        </div>
      )}

      {!leader && (
        <p className="muted small">
          Лидер ещё не выбран: кандидаты копят переданное доверие. Доверие по этой задаче
          можно вернуть себе в любой момент.
        </p>
      )}

      <p className="small muted">
        Передано доверия: {data.total} из {data.members}{' '}
        {plural(data.members, 'члена', 'членов', 'членов')}.
      </p>

      <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
        {data.candidates.map((candidate) => (
          <li className="card stack" key={candidate.memberId} style={{ boxShadow: 'none' }}>
            <div className="row">
              <Avatar name={candidate.displayName} small />
              <strong>{candidate.displayName}</strong>
              {candidate.me && <span className="badge">это вы</span>}
              <span className="spacer" />
              <span className="small muted">{formatMoney(candidate.price)}</span>
            </div>
            <div className="row small muted">
              <span>поддержка {candidate.support}</span>
              <span>· репутация {candidate.reputation}</span>
              <span className="spacer" />
              {data.myDelegation === candidate.memberId ? (
                <Button variant="ghost" small onClick={() => revoke.mutate()} disabled={revoke.isPending}>
                  Вернуть доверие
                </Button>
              ) : (
                <Button
                  variant="primary"
                  small
                  onClick={() => delegate.mutate(candidate.memberId)}
                  disabled={delegate.isPending || candidate.me}
                >
                  Передать доверие
                </Button>
              )}
            </div>
          </li>
        ))}
      </ul>

      {!amICandidate && (
        <form
          className="stack"
          onSubmit={(event) => {
            event.preventDefault();
            const amount = Number(price);
            if (!Number.isFinite(amount) || amount <= 0) {
              setError('Назовите цену: за сколько вы выполните задачу');
              return;
            }
            nominate.mutate(Math.round(amount));
          }}
        >
          <div className="row" style={{ alignItems: 'flex-end' }}>
            <div className="field" style={{ flex: '1 1 220px' }}>
              <label className="field-label" htmlFor="candidate-price">
                Выдвинуться с ценой, ₽
              </label>
              <input
                id="candidate-price"
                className="input"
                type="number"
                inputMode="numeric"
                min={1}
                step={1}
                value={price}
                onChange={(event) => setPrice(event.target.value)}
              />
            </div>
            <Button type="submit" variant="ghost" disabled={nominate.isPending}>
              Выдвинуться
            </Button>
          </div>
          <span className="field-hint">
            Цена не может превышать потолок {formatMoney(proposal.budget)}.
          </span>
        </form>
      )}
    </section>
  );
}
