import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatMoney, plural } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import type { LegitimacyBoard, Proposal, Task } from '../../shared/api/types';

/**
 * Чему принадлежит легитимность: обсуждению или уже созданной задаче
 * (`BR-LEGIT-2`).
 *
 * <p>Пока идёт обсуждение, доверие передаётся кандидату по предложению; после
 * решения — по задаче. Это один и тот же экран, потому что правила одни, а
 * адрес разный: сервер сам решает, что читать.
 */
export type LegitimacySubject =
  | { kind: 'proposal'; proposal: Proposal }
  | { kind: 'task'; task: Task };

/**
 * Легитимность и лидер (`BR-LEGIT-2`, `BR-LEGIT-5`, `BR-LEADER-3`,
 * `BR-LEADER-9`, `BR-LEADER-10`).
 *
 * <p>Числа поддержки приходят готовыми: клиент рисует шкалу по ним и не считает
 * проценты порога сам. Порога удержания больше нет — мандат кончается обгоном
 * или концом поддержки, и это правило сервера.
 *
 * <p>Передать доверие можно только кандидату; возврат — отдельное действие.
 * Пока лидера нет, задача ждёт поддержанного кандидата и остаётся в работе
 * (`BR-TASK-4`).
 *
 * <p>У закрытой задачи и у решённого предложения блока нет вовсе: действия там
 * невозможны, и рисовать их значило бы обещать отказ (`BR-WEB-15`). Возвращать
 * `null`, а не атрибут `hidden`: у `.stack` свой `display`, и атрибут молча
 * перебивался бы стилем.
 */
export function LegitimacySection({ subject }: { subject: LegitimacySubject }) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [price, setPrice] = useState('');
  const [error, setError] = useState<string | null>(null);

  const subjectId = subject.kind === 'proposal' ? subject.proposal.id : subject.task.id;
  // У постоянной работы цены кандидата нет вовсе (`BR-LEADER-1`,
  // `BR-BUDGET-11`): стоимость — ставка в сутки, и торг о ней не идёт.
  const standing =
    subject.kind === 'proposal'
      ? subject.proposal.kind === 'STANDING'
      : subject.task.kind === 'STANDING';
  const ceiling = standing
    ? null
    : subject.kind === 'proposal'
      ? subject.proposal.budget
      : subject.task.ceiling;

  // Решённое предложение и закрытая задача только читаются (`BR-LIFE-2`,
  // `BR-TASK-5`): новых кандидатов и передач доверия там быть не может.
  const closed =
    subject.kind === 'proposal'
      ? subject.proposal.stage !== 'DISCUSSION'
      : subject.task.stage === 'CLOSED';

  const board = useQuery({
    queryKey: ['legitimacy', subject.kind, subjectId],
    queryFn: () =>
      subject.kind === 'proposal'
        ? api.legitimacy(subjectId)
        : api.taskLegitimacy(subjectId),
    enabled: !closed,
  });

  const refresh = (updated: LegitimacyBoard) => {
    queryClient.setQueryData(['legitimacy', subject.kind, subjectId], updated);
    queryClient.invalidateQueries({ queryKey: [subject.kind, subjectId] });
    queryClient.invalidateQueries({ queryKey: ['proposals'] });
    setError(null);
  };

  const fail = (caught: unknown) =>
    setError(caught instanceof ApiError ? caught.message : 'Действие не сохранилось.');

  const delegate = useMutation({
    mutationFn: (candidateId: string) =>
      subject.kind === 'proposal'
        ? api.delegate(subjectId, candidateId)
        : api.delegateToTask(subjectId, candidateId),
    onSuccess: refresh,
    onError: fail,
  });

  const revoke = useMutation({
    mutationFn: () =>
      subject.kind === 'proposal'
        ? api.revokeLegitimacy(subjectId)
        : api.revokeTaskLegitimacy(subjectId),
    onSuccess: refresh,
    onError: fail,
  });

  const nominate = useMutation({
    mutationFn: (amount: number | null) =>
      subject.kind === 'proposal'
        ? api.nominate(subjectId, amount)
        : api.nominateForTask(subjectId, amount),
    onSuccess: (updated) => {
      setPrice('');
      refresh(updated);
    },
    onError: fail,
  });

  if (closed) {
    // Закрытый предмет легитимности не показывает: там нечего решать и
    // некого поддерживать, а старые кандидаты — уже история задачи.
    return null;
  }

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
      <h2 id="legitimacy-title">Легитимность</h2>

      {error && <Alert tone="error">{error}</Alert>}

      {leader && (
        <div className="stack">
          <div className="row">
            <PersonAvatar
              userId={leader.memberId}
              name={leader.displayName}
              hasAvatar={leader.hasAvatar}
            />
            <strong>
              <PersonName userId={leader.memberId} name={leader.displayName} />
            </strong>
            <span className="badge badge-accent">лидер</span>
            <span className="spacer" />
            {leader.taskBudget != null && (
              <span className="small muted">{formatMoney(leader.taskBudget)}</span>
            )}
          </div>
          <div
            className="scale"
            role="img"
            aria-label={`Поддержка лидера ${leader.support} из ${leader.initialSupport}`}
          >
            <div className="scale-fill" style={{ width: `${leaderShare}%` }} />
          </div>
          <p className="small muted">
            Поддержка {leader.support} из {leader.initialSupport}. Мандат кончается, когда
            лидера обошёл более поддержанный кандидат или поддержка кончилась совсем; задача
            при этом остаётся в работе.
          </p>
        </div>
      )}

      {!leader && (
        <p className="muted small">
          Лидер ещё не выбран: кандидаты копят переданное доверие. Задача остаётся в работе и
          ждёт поддержанного кандидата.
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
              <PersonAvatar
                userId={candidate.memberId}
                name={candidate.displayName}
                hasAvatar={candidate.hasAvatar}
              />
              <strong>
                <PersonName userId={candidate.memberId} name={candidate.displayName} />
              </strong>
              {candidate.me && <span className="badge">это вы</span>}
              <span className="spacer" />
              {/* `BR-BUDGET-9`, `BR-BUDGET-12`: пустая цена и ноль видны
                  по-разному — иначе «согласен с потолком» и «бесплатно»
                  слились бы в одно. */}
              <span className="small muted">
                {candidate.price == null
                  ? 'цена не названа'
                  : candidate.price === 0
                    ? 'бесплатно'
                    : formatMoney(candidate.price)}
              </span>
            </div>
            <div className="row small muted">
              <span>поддержка {candidate.support}</span>
              <span className="spacer" />
              {data.myDelegation === candidate.memberId ? (
                <Button
                  variant="ghost"
                  small
                  onClick={() => revoke.mutate()}
                  disabled={revoke.isPending}
                >
                  Вернуть доверие
                </Button>
              ) : candidate.me ? (
                // Себе доверие передать нельзя (`BR-LEGIT-5`): это текущее
                // состояние, а не действие. Поэтому кнопки нет, а не «недоступна».
                <span className="small">ваша поддержка у вас</span>
              ) : (
                <Button
                  variant="primary"
                  small
                  onClick={() => delegate.mutate(candidate.memberId)}
                  disabled={delegate.isPending}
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
            if (standing) {
              nominate.mutate(null);
              return;
            }
            // `BR-BUDGET-12`: пусто — «согласен с потолком», ноль — «бесплатно».
            // Оба состояния допустимы, поэтому форма не требует числа.
            const trimmed = price.trim();
            if (!trimmed) {
              nominate.mutate(null);
              return;
            }
            const amount = Number(trimmed);
            if (!Number.isFinite(amount) || amount < 0) {
              setError('Цена не бывает отрицательной');
              return;
            }
            if (ceiling != null && amount > ceiling) {
              setError(`Цена не может превышать потолок ${formatMoney(ceiling)}`);
              return;
            }
            nominate.mutate(Math.round(amount));
          }}
        >
          {standing ? (
            <div className="row">
              <Button type="submit" variant="ghost" disabled={nominate.isPending}>
                Выдвинуться
              </Button>
              <span className="field-hint">
                У постоянной работы цены нет: стоимость — ставка в сутки.
              </span>
            </div>
          ) : (
            <>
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
                    min={0}
                    step={1}
                    placeholder="Пусто — согласен с потолком"
                    value={price}
                    onChange={(event) => setPrice(event.target.value)}
                  />
                </div>
                <Button type="submit" variant="ghost" disabled={nominate.isPending}>
                  Выдвинуться
                </Button>
              </div>
              <span className="field-hint">
                Пусто — согласен с потолком
                {ceiling == null ? '' : ` ${formatMoney(ceiling)}`}; ноль — работаю
                бесплатно. Цена не может превышать потолок.
              </span>
            </>
          )}
        </form>
      )}
    </section>
  );
}
