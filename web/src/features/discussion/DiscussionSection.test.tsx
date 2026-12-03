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
  it('рисует вложенные ответы в своей ветке после раскрытия', async () => {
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
    await userEvent.click(screen.getByRole('button', { name: '+ 1' }));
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
    // Ответ отправлен в корень — ветка раскрывается (`BR-WEB-16`).
    expect(screen.queryByRole('button', { name: /^\+/ })).not.toBeInTheDocument();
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

  describe('глубина ветки (BR-DISC-9)', () => {
    it('на третьем уровне отвечает только автор корня: кнопки нет по присланному признаку', async () => {
      renderScreen(<DiscussionSection proposalId="p1" />, {
        api: {
          thread: vi.fn().mockResolvedValue(
            makeThread([
              makeMessage({
                id: 'm1',
                body: 'Он итак красивый',
                canReply: false,
                replies: [
                  makeMessage({
                    id: 'r1',
                    body: 'Нет, не красивый',
                    depth: 2,
                    canReply: false,
                    replies: [
                      makeMessage({ id: 'r2', body: 'А я говорю — красивый', depth: 3 }),
                    ],
                  }),
                ],
              }),
            ]),
          ),
        },
      });

      await screen.findByText('Он итак красивый');
      expect(screen.queryByRole('button', { name: 'Ответить' })).not.toBeInTheDocument();
    });

    it('на втором уровне кнопка ответа есть, если сервер разрешил', async () => {
      renderScreen(<DiscussionSection proposalId="p1" />, {
        api: {
          thread: vi.fn().mockResolvedValue(
            makeThread([
              makeMessage({
                id: 'm1',
                body: 'Корень',
                canReply: false,
                replies: [makeMessage({ id: 'r1', body: 'Ответ', depth: 2, canReply: true })],
              }),
            ]),
          ),
        },
      });

      await screen.findByText('Корень');
      await userEvent.click(screen.getByRole('button', { name: '+ 1' }));
      expect(screen.getByRole('button', { name: 'Ответить' })).toBeInTheDocument();
    });
  });

  describe('свёрнутые ответы (BR-WEB-16)', () => {
    it('по умолчанию ответов не видно, а кнопка считает всё поддерево', async () => {
      renderScreen(<DiscussionSection proposalId="p1" />, {
        api: {
          thread: vi.fn().mockResolvedValue(
            makeThread([
              makeMessage({
                id: 'm1',
                body: 'Корень',
                replies: [
                  makeMessage({
                    id: 'r1',
                    body: 'Второй уровень',
                    depth: 2,
                    replies: [makeMessage({ id: 'r2', body: 'Третий уровень', depth: 3 })],
                  }),
                ],
              }),
            ]),
          ),
        },
      });

      await screen.findByText('Корень');
      expect(screen.queryByText('Второй уровень')).not.toBeInTheDocument();
      expect(screen.queryByText('Третий уровень')).not.toBeInTheDocument();
      // Число — всё скрытое поддерево, а не только прямые ответы.
      expect(screen.getByRole('button', { name: '+ 2' })).toBeInTheDocument();
    });

    it('раскрывает ветку целиком и сворачивает обратно', async () => {
      renderScreen(<DiscussionSection proposalId="p1" />, {
        api: {
          thread: vi.fn().mockResolvedValue(
            makeThread([
              makeMessage({
                id: 'm1',
                body: 'Корень',
                replies: [
                  makeMessage({
                    id: 'r1',
                    body: 'Второй уровень',
                    depth: 2,
                    replies: [makeMessage({ id: 'r2', body: 'Третий уровень', depth: 3 })],
                  }),
                ],
              }),
            ]),
          ),
        },
      });

      await screen.findByText('Корень');
      await userEvent.click(screen.getByRole('button', { name: '+ 2' }));

      expect(screen.getByText('Второй уровень')).toBeInTheDocument();
      expect(screen.getByText('Третий уровень')).toBeInTheDocument();

      await userEvent.click(screen.getByRole('button', { name: 'Свернуть' }));
      expect(screen.queryByText('Второй уровень')).not.toBeInTheDocument();
    });

    it('у ветки без ответов кнопки с числом нет', async () => {
      renderScreen(<DiscussionSection proposalId="p1" />, {
        api: {
          thread: vi.fn().mockResolvedValue(
            makeThread([makeMessage({ id: 'm1', body: 'Одинокое сообщение' })]),
          ),
        },
      });

      await screen.findByText('Одинокое сообщение');
      expect(screen.queryByRole('button', { name: /^\+/ })).not.toBeInTheDocument();
    });

    it('после своего ответа ветка раскрыта, чтобы ответ был виден', async () => {
      const postMessage = vi.fn().mockResolvedValue({});
      renderScreen(<DiscussionSection proposalId="p1" />, {
        api: {
          thread: vi.fn().mockResolvedValue(
            makeThread([
              makeMessage({
                id: 'm1',
                body: 'Корень',
                replies: [makeMessage({ id: 'r1', body: 'Ответ', depth: 2 })],
              }),
            ]),
          ),
          postMessage,
        },
      });

      await screen.findByText('Корень');
      await userEvent.click(screen.getByRole('button', { name: '+ 1' }));
      // Две кнопки «Ответить»: у корня и у ответа. Отвечаем второй.
      await userEvent.click(screen.getAllByRole('button', { name: 'Ответить' })[1]!);
      await userEvent.type(screen.getByLabelText('Сообщение'), 'Мой ответ');
      const form = screen.getByLabelText('Сообщение').closest('form')!;
      await userEvent.click(within(form).getByRole('button', { name: 'Ответить' }));

      await waitFor(() => expect(postMessage).toHaveBeenCalledWith('p1', 'Мой ответ', 'r1'));
      // Ветка остаётся раскрытой: свой ответ не должен исчезнуть из виду.
      expect(screen.getByText('Ответ')).toBeInTheDocument();
    });

    it('при смене сортировки ветки снова свёрнуты', async () => {
      const thread = vi.fn().mockResolvedValue(
        makeThread([
          makeMessage({
            id: 'm1',
            body: 'Корень',
            replies: [makeMessage({ id: 'r1', body: 'Ответ', depth: 2 })],
          }),
        ]),
      );
      renderScreen(<DiscussionSection proposalId="p1" />, { api: { thread } });

      await screen.findByText('Корень');
      await userEvent.click(screen.getByRole('button', { name: '+ 1' }));
      expect(screen.getByText('Ответ')).toBeInTheDocument();

      await userEvent.click(screen.getByRole('button', { name: 'Новые' }));
      await waitFor(() => expect(thread).toHaveBeenCalledWith('p1', 'new'));
      expect(screen.queryByText('Ответ')).not.toBeInTheDocument();
    });
  });
});
