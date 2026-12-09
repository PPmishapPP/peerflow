import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import { SessionProvider } from '../../shared/session/SessionProvider';
import { createMemoryTokenStore } from '../../shared/api/tokenStore';
import type { Api } from '../../shared/api/api';
import { createMemoryRealtime, makePoll, testProfile } from '../../test/fakes';
import { PollWidget } from './PollWidget';

/**
 * Совещательный опрос (`BR-POLL-3` – `BR-POLL-6`, `BR-WEB-15`).
 *
 * <p>Проверяем то, из-за чего смысл опроса может подмениться: ответ уходит на
 * свой адрес, свой выбор отмечен, итог виден до ответа, а у решённого
 * предложения формы нет — истёкший опрос нельзя «проголосовать» повторно.
 */
function renderPoll({
  poll = makePoll(),
  pollKey = 'coffee',
  proposalId = 'p1' as string | null,
  api = {},
}: {
  poll?: ReturnType<typeof makePoll> | null;
  pollKey?: string;
  proposalId?: string | null;
  api?: Partial<Api>;
} = {}) {
  const fullApi = {
    me: vi.fn().mockResolvedValue(testProfile),
    ...api,
  } as unknown as Api;
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  function Wrapper({ children }: { children: ReactNode }) {
    return (
      <QueryClientProvider client={queryClient}>
        <SessionProvider
          tokenStore={createMemoryTokenStore('token')}
          apiOverride={fullApi}
          realtime={createMemoryRealtime()}
        >
          {children}
        </SessionProvider>
      </QueryClientProvider>
    );
  }
  return render(
    <PollWidget poll={poll} pollKey={pollKey} proposalId={proposalId} />,
    { wrapper: Wrapper },
  );
}

describe('виджет опроса', () => {
  it('итог виден до ответа, а подпись говорит о совещательном характере (BR-POLL-4, BR-POLL-6)', () => {
    renderPoll();

    expect(screen.getByText(/Какую кофемашину/)).toBeInTheDocument();
    expect(screen.getByText('2 · 67%')).toBeInTheDocument();
    expect(screen.getByText(/Ответили: 3/)).toBeInTheDocument();
    expect(screen.getByText(/совещательный опрос/)).toBeInTheDocument();
    expect(screen.queryByText(/победил/)).not.toBeInTheDocument();
  });

  it('ответ уходит на адрес опроса, а не голосования (BR-POLL-3)', async () => {
    const answerPoll = vi.fn().mockResolvedValue(
      makePoll({ myOptionId: 'o2', options: [
        { id: 'o1', label: 'Weissgauff', votes: 2 },
        { id: 'o2', label: 'Другая', votes: 2 },
      ], answers: 4 }),
    );
    renderPoll({ api: { answerPoll } });

    await userEvent.click(screen.getByRole('button', { name: /Другая/ }));

    await waitFor(() => expect(answerPoll).toHaveBeenCalledWith('p1', 'coffee', 'o2'));
    expect(await screen.findByText(/Ответили: 4/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Другая/ })).toHaveAttribute(
      'data-chosen',
      'true',
    );
  });

  it('свой прежний выбор отмечен (BR-POLL-4)', () => {
    renderPoll({ poll: makePoll({ myOptionId: 'o1' }) });

    expect(screen.getByRole('button', { name: /Weissgauff/ })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    expect(screen.getByRole('button', { name: /Другая/ })).toHaveAttribute(
      'aria-pressed',
      'false',
    );
  });

  it('у решённого предложения формы ответа нет (BR-POLL-5, BR-WEB-15)', () => {
    renderPoll({ poll: makePoll({ canAnswer: false }) });

    expect(screen.getByRole('button', { name: /Weissgauff/ })).toBeDisabled();
    expect(screen.getByText(/только читается/)).toBeInTheDocument();
    expect(screen.getByText(/Ответили: 3/)).toBeInTheDocument();
  });

  it('в предпросмотре формы ответить некуда (BR-FORMAT-5)', () => {
    renderPoll({ proposalId: null });

    expect(screen.getByRole('button', { name: /Weissgauff/ })).toBeDisabled();
  });

  it('якорь без опроса виден текстом, а не пустотой', () => {
    renderPoll({ poll: null, pollKey: 'gone' });

    expect(screen.getByText('[[poll:gone]]')).toBeInTheDocument();
  });
});
