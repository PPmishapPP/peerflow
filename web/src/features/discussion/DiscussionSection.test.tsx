import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeMessage, makeThread } from '../../test/fakes';
import { DiscussionSection } from './DiscussionSection';

/**
 * Дискуссия (`BR-DISC-1`–`BR-DISC-3`, `BR-DISC-7`, `BR-WEB-5`): дерево и
 * порядок — из ответа сервера, ответ уходит с `parentId`.
 */
describe('обсуждение', () => {
  it('рисует вложенные ответы в своей ветке', async () => {
    renderScreen(<DiscussionSection proposalId="p1" />, {
      api: {
        thread: vi.fn().mockResolvedValue(
          makeThread([
            makeMessage({
              id: 'm1',
              body: 'Корневое сообщение',
              replies: [makeMessage({ id: 'r1', body: 'Ответ в ветке', authorName: 'Вера' })],
            }),
          ]),
        ),
      },
    });

    expect(await screen.findByText('Корневое сообщение')).toBeInTheDocument();
    expect(screen.getByText('Ответ в ветке')).toBeInTheDocument();
  });

  it('порядок сообщений берётся из ответа, а не сортируется клиентом', async () => {
    renderScreen(<DiscussionSection proposalId="p1" />, {
      api: {
        thread: vi.fn().mockResolvedValue(
          makeThread([
            makeMessage({ id: 'm2', body: 'Второе по счёту', relevance: 1 }),
            makeMessage({ id: 'm1', body: 'Первое по счёту', relevance: 9 }),
          ]),
        ),
      },
    });

    await screen.findByText('Второе по счёту');
    const bodies = screen.getAllByText(/по счёту/).map((node) => node.textContent);
    expect(bodies).toEqual(['Второе по счёту', 'Первое по счёту']);
  });

  it('переключатель «Новые» запрашивает сервер с новым порядком', async () => {
    const thread = vi.fn().mockResolvedValue(makeThread());
    renderScreen(<DiscussionSection proposalId="p1" />, { api: { thread } });

    await screen.findByText('Аргументов пока нет — начните обсуждение.');
    await userEvent.click(screen.getByRole('button', { name: 'Новые' }));

    await waitFor(() => expect(thread).toHaveBeenCalledWith('p1', 'new'));
  });

  it('ответ уходит с идентификатором родителя', async () => {
    const postMessage = vi.fn().mockResolvedValue({});
    renderScreen(<DiscussionSection proposalId="p1" />, {
      api: {
        thread: vi.fn().mockResolvedValue(makeThread([makeMessage({ id: 'm1' })])),
        postMessage,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Ответить' }));
    await userEvent.type(screen.getByLabelText('Сообщение'), 'Согласен');
    // Кнопка «Ответить» есть и у сообщения, и у формы — отправляет та, что в форме.
    const form = screen.getByLabelText('Сообщение').closest('form')!;
    await userEvent.click(within(form).getByRole('button', { name: 'Ответить' }));

    await waitFor(() => expect(postMessage).toHaveBeenCalledWith('p1', 'Согласен', 'm1'));
  });

  it('пустое сообщение не отправляется', async () => {
    const postMessage = vi.fn();
    renderScreen(<DiscussionSection proposalId="p1" />, {
      api: { thread: vi.fn().mockResolvedValue(makeThread()), postMessage },
    });

    await screen.findByText('Аргументов пока нет — начните обсуждение.');
    await userEvent.click(screen.getByRole('button', { name: 'Написать' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('не может быть пустым');
    expect(postMessage).not.toHaveBeenCalled();
  });

  it('на своём сообщении стрелки недоступны, на чужом — работают', async () => {
    renderScreen(<DiscussionSection proposalId="p1" />, {
      api: {
        thread: vi.fn().mockResolvedValue(
          makeThread([
            makeMessage({ id: 'mine', body: 'Моё', canMark: false, up: 1 }),
            makeMessage({ id: 'other', body: 'Чужое', up: 5 }),
          ]),
        ),
      },
    });

    expect(await screen.findByRole('button', { name: 'По делу: 1' })).toBeDisabled();
    expect(screen.getAllByRole('button', { name: 'По делу: 5' })[0]).toBeEnabled();
  });

  it('в архиве решённого предложения формы сообщения нет (BR-LIFE-2)', async () => {
    renderScreen(<DiscussionSection proposalId="p1" readOnly />, {
      api: { thread: vi.fn().mockResolvedValue(makeThread([makeMessage({ id: 'm1' })])) },
    });

    await screen.findByText('Предложение решено: обсуждение открыто только для чтения.');
    expect(screen.queryByLabelText('Сообщение')).not.toBeInTheDocument();
    // Атрибут `hidden` не годится: у `.stack` свой `display`, и он молча
    // перебивается стилем — поэтому формы именно нет в разметке.
    expect(document.querySelector('form')).toBeNull();
  });

  it('имя автора — ссылка в его профиль (BR-WEB-13)', async () => {
    renderScreen(<DiscussionSection proposalId="p1" />, {
      api: {
        thread: vi.fn().mockResolvedValue(
          makeThread([
            makeMessage({ id: 'm1', body: 'Аргумент', authorId: 'u2', authorName: 'Борис' }),
          ]),
        ),
      },
    });

    const link = await screen.findByRole('link', { name: 'Борис' });
    expect(link).toHaveAttribute('href', '/members/u2');
  });

  it('фото автора показывается, и два его сообщения дают один запрос (BR-WEB-12)', async () => {    const avatar = vi.fn().mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const { container } = renderScreen(<DiscussionSection proposalId="p1" />, {
      api: {
        thread: vi.fn().mockResolvedValue(
          makeThread([
            makeMessage({ id: 'm1', body: 'Первое', authorHasAvatar: true }),
            makeMessage({ id: 'm2', body: 'Второе', authorHasAvatar: true }),
          ]),
        ),
        avatar,
      },
    });

    await screen.findByText('Первое');
    await waitFor(() => expect(container.querySelectorAll('img.avatar-image')).toHaveLength(2));
    // Склад ссылок общий: ветка не запрашивает один и тот же файл на каждую карточку.
    expect(avatar).toHaveBeenCalledOnce();
  });
});
