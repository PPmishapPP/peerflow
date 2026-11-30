import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useSession } from '../../shared/session/SessionProvider';
import { ApiError } from '../../shared/api/client';
import type { Proposal } from '../../shared/api/types';

/**
 * Стрелки «по делу» на предложении (`BR-REL-1`, `BR-RANK-6`).
 *
 * <p>Своё предложение оценивать нельзя — это решает сервер (`canMark`), и
 * клиент лишь показывает стрелки недоступными. Повторное нажатие меняет
 * метку, а не добавляет вторую; ответ сервера заменяет карточку целиком.
 */
export function ProposalMarks({ proposal }: { proposal: Proposal }) {
  const { api } = useSession();
  const queryClient = useQueryClient();

  const mark = useMutation({
    mutationFn: (kind: 'UP' | 'DOWN') => api.markProposal(proposal.id, kind),
    onSuccess: (updated) => {
      queryClient.setQueryData(['proposal', updated.id], updated);
      queryClient.invalidateQueries({ queryKey: ['proposals'] });
    },
  });

  const disabled = !proposal.canMark || mark.isPending;

  return (
    <span className="mark-group">
      <button
        type="button"
        className="mark-btn"
        data-kind="UP"
        aria-pressed={proposal.myMark === 'UP'}
        aria-label={`По делу: ${proposal.up}`}
        disabled={disabled}
        onClick={() => mark.mutate('UP')}
        title={proposal.canMark ? 'По делу' : 'Своё предложение оценивать нельзя'}
      >
        ↑ {proposal.up}
      </button>
      <button
        type="button"
        className="mark-btn"
        data-kind="DOWN"
        aria-pressed={proposal.myMark === 'DOWN'}
        aria-label={`Не по делу: ${proposal.down}`}
        disabled={disabled}
        onClick={() => mark.mutate('DOWN')}
        title={proposal.canMark ? 'Не по делу' : 'Своё предложение оценивать нельзя'}
      >
        ↓ {proposal.down}
      </button>
      {mark.isError && (
        <span className="small" role="alert">
          {mark.error instanceof ApiError ? mark.error.message : 'Метка не сохранилась'}
        </span>
      )}
    </span>
  );
}

/** Голосование по этому предложению уже завершено (сервер посчитал итог). */
export function voteIsClosed(proposal: Proposal): boolean {
  return proposal.votingClosed || proposal.stage !== 'DISCUSSION';
}
