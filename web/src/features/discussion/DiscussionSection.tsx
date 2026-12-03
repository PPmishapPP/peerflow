import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Button, Chip, EmptyState, ErrorState, Skeleton, TextArea } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDateTime } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import type { Message, MessageSort } from '../../shared/api/types';

/**
 * Дискуссия под предложением (`BR-DISC-1`–`BR-DISC-3`, `BR-DISC-7`).
 *
 * <p>Дерево и порядок приходят с сервера: клиент показывает вложенность как
 * есть и не пересортировывает ветки. Метка «вниз» опускает сообщение, но
 * ничего не скрывает — поэтому счётчика «сколько скрыто» здесь нет.
 *
 * <p>`readOnly` — для решённого предложения (`BR-LIFE-2`): обсуждение
 * остаётся читаемым архивом, а форма сообщения, ответ и метки скрываются.
 * Признак приходит из стадии предложения, поэтому сервер и клиент не
 * расходятся в том, что «решено».
 */
export function DiscussionSection({
  proposalId,
  readOnly = false,
}: {
  proposalId: string;
  readOnly?: boolean;
}) {
  const { api, realtime } = useSession();
  const queryClient = useQueryClient();
  const [sort, setSort] = useState<MessageSort>('relevant');
  const [body, setBody] = useState('');
  const [replyTo, setReplyTo] = useState<Message | null>(null);
  const [error, setError] = useState<string | null>(null);

  const thread = useQuery({
    queryKey: ['thread', proposalId, sort],
    queryFn: () => api.thread(proposalId, sort),
  });

  useLiveRefresh(realtime, ['thread']);

  const post = useMutation({
    mutationFn: () => api.postMessage(proposalId, body.trim(), replyTo?.id ?? null),
    onSuccess: () => {
      setBody('');
      setReplyTo(null);
      setError(null);
      queryClient.invalidateQueries({ queryKey: ['thread', proposalId] });
      queryClient.invalidateQueries({ queryKey: ['proposal', proposalId] });
    },
    onError: (caught) => {
      setError(caught instanceof ApiError ? caught.message : 'Сообщение не отправилось.');
    },
  });

  return (
    <section className="card stack" aria-labelledby="discussion-title">
      <div className="row">
        <h2 id="discussion-title">Обсуждение</h2>
        <span className="spacer" />
        <div className="chips" role="group" aria-label="Сортировка обсуждения">
          <Chip active={sort === 'relevant'} onClick={() => setSort('relevant')}>
            По делу
          </Chip>
          <Chip active={sort === 'new'} onClick={() => setSort('new')}>
            Новые
          </Chip>
        </div>
      </div>

      {/* Решённое предложение только читается (`BR-LIFE-2`): формы нет, а не
          спрятанный `hidden` — у `.stack` свой `display`, и атрибут молча
          перебивался бы. */}
      {!readOnly && (
        <form
          className="stack"
          onSubmit={(event) => {
            event.preventDefault();
            setError(null);
            if (!body.trim()) {
              setError('Сообщение не может быть пустым');
              return;
            }
            post.mutate();
          }}
          noValidate
        >
          {error && <Alert tone="error">{error}</Alert>}
          {replyTo && (
            <div className="row small muted">
              Ответ на сообщение
              <PersonName userId={replyTo.authorId} name={replyTo.authorName} />
              <Button variant="ghost" small onClick={() => setReplyTo(null)}>
                Отменить ответ
              </Button>
            </div>
          )}
          <label className="visually-hidden" htmlFor="message-body">
            Сообщение
          </label>
          <TextArea
            id="message-body"
            name="body"
            placeholder={replyTo ? 'Ответ в ветку…' : 'Ваш аргумент…'}
            value={body}
            onChange={(event) => setBody(event.target.value)}
          />
          <div>
            <Button type="submit" variant="primary" disabled={post.isPending}>
              {post.isPending ? 'Отправляем…' : replyTo ? 'Ответить' : 'Написать'}
            </Button>
          </div>
        </form>
      )}

      {readOnly && (
        <p className="small muted">
          Предложение решено: обсуждение открыто только для чтения.
        </p>
      )}

      {thread.isLoading && <Skeleton count={2} />}

      {thread.isError && (
        <ErrorState
          message="Не удалось загрузить обсуждение."
          onRetry={() => void thread.refetch()}
        />
      )}

      {thread.data && thread.data.messages.length === 0 && (
        <EmptyState>Аргументов пока нет — начните обсуждение.</EmptyState>
      )}

      {thread.data && thread.data.messages.length > 0 && (
        <div className="stack" style={{ gap: 20 }}>
          {thread.data.messages.map((message) => (
            <MessageNode
              key={message.id}
              message={message}
              proposalId={proposalId}
              onReply={setReplyTo}
              readOnly={readOnly}
            />
          ))}
        </div>
      )}
    </section>
  );
}

function MessageNode({
  message,
  proposalId,
  onReply,
  readOnly,
}: {
  message: Message;
  proposalId: string;
  onReply: (message: Message) => void;
  readOnly: boolean;
}) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const mark = useMutation({
    mutationFn: (kind: 'UP' | 'DOWN') => api.markMessage(message.id, kind),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['thread', proposalId] }),
  });

  return (
    <article className="message">
      <PersonAvatar
        userId={message.authorId}
        name={message.authorName}
        hasAvatar={message.authorHasAvatar}
      />
      <div className="message-body stack" style={{ gap: 6 }}>
        <div className="message-meta">
          {/* Имя ведёт в профиль автора (`BR-WEB-13`). */}
          <PersonName userId={message.authorId} name={message.authorName} />
          <span>{formatDateTime(message.createdAt)}</span>
          {message.waitingForReview && <span className="badge badge-warning">Ждёт оценки</span>}
        </div>
        <p className="message-text">{message.body}</p>
        <div className="row">
          <span className="mark-group">
            <button
              type="button"
              className="mark-btn"
              data-kind="UP"
              aria-pressed={message.myMark === 'UP'}
              aria-label={`По делу: ${message.up}`}
              disabled={readOnly || !message.canMark || mark.isPending}
              onClick={() => mark.mutate('UP')}
              title={
                readOnly
                  ? 'Обсуждение решённого предложения закрыто'
                  : message.canMark
                    ? 'По делу'
                    : 'Своё сообщение оценивать нельзя'
              }
            >
              ↑ {message.up}
            </button>
            <button
              type="button"
              className="mark-btn"
              data-kind="DOWN"
              aria-pressed={message.myMark === 'DOWN'}
              aria-label={`Не по делу: ${message.down}`}
              disabled={readOnly || !message.canMark || mark.isPending}
              onClick={() => mark.mutate('DOWN')}
              title={
                readOnly
                  ? 'Обсуждение решённого предложения закрыто'
                  : message.canMark
                    ? 'Не по делу'
                    : 'Своё сообщение оценивать нельзя'
              }
            >
              ↓ {message.down}
            </button>
          </span>
          {!readOnly && (
            <Button variant="ghost" small onClick={() => onReply(message)}>
              Ответить
            </Button>
          )}
        </div>

        {message.replies.length > 0 && (
          <div className="replies">
            {message.replies.map((reply) => (
              <MessageNode
                key={reply.id}
                message={reply}
                proposalId={proposalId}
                onReply={onReply}
                readOnly={readOnly}
              />
            ))}
          </div>
        )}
      </div>
    </article>
  );
}
