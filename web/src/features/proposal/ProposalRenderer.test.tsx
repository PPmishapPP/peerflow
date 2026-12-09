import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import { SessionProvider } from '../../shared/session/SessionProvider';
import { createMemoryTokenStore } from '../../shared/api/tokenStore';
import type { Api } from '../../shared/api/api';
import { createMemoryRealtime, makePoll, makeProposalImage, testProfile } from '../../test/fakes';
import { ProposalRenderer } from './ProposalRenderer';

/**
 * Рендер описания (`BR-FORMAT-1`, `BR-FORMAT-3`, `BR-FORMAT-4`,
 * `BR-POLL-2`).
 *
 * <p>Проверяется то, из-за чего рендер ломается в быту: таблица и список
 * должны читаться, а скрипт и `javascript:`-ссылка — не исполняться. Якоря
 * заменяются компонентами по месту, а не списком в конце.
 */
function renderDescription(
  props: Parameters<typeof ProposalRenderer>[0],
  api: Partial<Api> = {},
) {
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
  return render(<ProposalRenderer {...props} />, { wrapper: Wrapper });
}

describe('рендер описания', () => {
  it('таблица и список рисуются разметкой, а не строками (BR-FORMAT-1)', () => {
    renderDescription({
      description: '## Состав\n\n- машина\n- холодильник\n\n| Что | Цена |\n| --- | --- |\n| Машина | 34500 |',
    });

    expect(screen.getByRole('heading', { name: 'Состав' })).toBeInTheDocument();
    expect(screen.getAllByRole('listitem')).toHaveLength(2);
    expect(screen.getByRole('table')).toBeInTheDocument();
    expect(screen.getByRole('cell', { name: 'Машина' })).toBeInTheDocument();
  });

  it('сырой HTML показывается текстом, а не исполняется (BR-FORMAT-1)', () => {
    const { container } = renderDescription({
      description: 'До <script>alert(1)</script> после',
    });

    expect(container.querySelector('script')).toBeNull();
    expect(container.textContent).toContain('script');
  });

  it('ссылка javascript: не превращается в ссылку (BR-FORMAT-1)', () => {
    const { container } = renderDescription({
      description: '[нажми](javascript:alert(1))',
    });

    const link = container.querySelector('a');
    expect(link?.getAttribute('href') ?? '').not.toContain('javascript:');
  });

  it('внешняя картинка не загружается, виден адрес (BR-FORMAT-3)', () => {
    const { container } = renderDescription({
      description: '![схема](https://example.com/scheme.png)',
    });

    expect(container.querySelector('img')).toBeNull();
    expect(container.textContent).toContain('https://example.com/scheme.png');
  });

  it('новая строка старого описания не склеивается (design.md, решение 9)', () => {
    renderDescription({ description: 'Первая строка\nВторая строка' });

    expect(screen.getByText(/Первая строка/).textContent).toContain('Вторая строка');
    expect(screen.getByText(/Первая строка/).querySelector('br')).not.toBeNull();
  });

  it('в описании с разметкой перенос исходника не рвёт абзац (design.md, решение 9)', () => {
    // Так выглядит текст, набранный в редакторе с жёсткими переносами: рендер
    // обязан собрать его в абзац, а не рассыпать на строки по ширине окна.
    const { container } = renderDescription({
      description: [
        '## Раздел',
        '',
        'Первая часть фразы',
        'и её продолжение',
        'через две строки.',
      ].join('\n'),
    });

    const paragraph = container.querySelector('p');
    // Перенос как элемент не вставлен: браузер схлопнет символ в тексте.
    expect(paragraph?.querySelector('br')).toBeNull();
    expect(paragraph?.textContent?.replace(/\s+/g, ' ')).toBe(
      'Первая часть фразы и её продолжение через две строки.',
    );
  });

  it('опрос стоит на своём месте в тексте (BR-POLL-2)', () => {
    renderDescription(
      {
        description: 'До опроса\n\n[[poll:coffee]]\n\nПосле опроса',
        polls: [makePoll()],
        proposalId: 'p1',
      },
      { answerPoll: vi.fn() },
    );

    const poll = screen.getByRole('region', { name: /Опрос: Какую кофемашину/ });
    expect(poll).toBeInTheDocument();
    expect(poll.textContent).toContain('Ответили: 3');
    expect(screen.getByText(/После опроса/)).toBeInTheDocument();
  });

  it('якорь без опроса остаётся видимым текстом (design.md, решение 2)', () => {
    renderDescription({ description: '[[poll:gone]]', polls: [] });

    expect(screen.getByText('[[poll:gone]]')).toBeInTheDocument();
  });

  it('картинка описания запрашивается с токеном и показывается (BR-FORMAT-3)', async () => {
    const image = makeProposalImage();
    const proposalImage = vi
      .fn()
      .mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));
    renderDescription(
      {
        description: `Оплата:\n\n[[image:${image.id}]]`,
        images: [image],
      },
      { proposalImage },
    );

    expect(await screen.findByRole('img', { name: 'Иллюстрация описания' })).toBeInTheDocument();
    expect(proposalImage).toHaveBeenCalledWith(image.id);
  });

  it('одинаковое описание в предложении и задаче даёт одинаковый вывод (BR-FORMAT-4)', () => {
    const description = '## Отчёт\n\n- пункт\n\n| Что | Цена |\n| --- | --- |\n| Машина | 34500 |';

    const first = renderDescription({ description, proposalId: 'p1' });
    const proposalText = first.container.textContent;
    first.unmount();

    const second = renderDescription({ description });
    expect(second.container.textContent).toBe(proposalText);
  });
});
