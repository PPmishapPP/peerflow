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
 * Дискуссия под предложением (`BR-DISC-1`–`BR-DISC-9`, `BR-WEB-5`,
 * `BR-WEB-15`, `BR-WEB-16`).
 *
 * <p>Дерево и порядок приходят с сервера: клиент показывает вложенность как
 * есть и не пересортировывает ветки. Метка «вниз» опускает сообщение, но
 * ничего не скрывает — поэтому счётчика «сколько скрыто» здесь нет.
 *
 * <p>Глубина ограничена тремя уровнями (`BR-DISC-9`), и право ответить на
 * втором уровне есть только у автора корня. Признак приходит с сервером
 * (`canReply`), клиент его не выводит сам: иначе правило разошлось бы между
 * экранами (`BR-WEB-5`).
 *
 * <p>Ответы свёрнуты, пока их не раскроют (`BR-WEB-16`): под комментарием
 * стоит кнопка с числом всего скрытого поддерева. Это способ показа того же
 * дерева, а не сокрытие данных — всё пришедшее остаётся доступным.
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
  // Ключ — id корня ветки. Хранить раскрытость между деревьями нельзя: при
  // смене сортировки ветка пересобирается, и показать раскрытой чужую было бы
  // неожиданно (`BR-WEB-16`).
  const [expanded, setExpanded] = useState<ReadonlySet<string>>(new Set());

  const thread = useQuery({
    queryKey: ['thread', proposalId, sort],
    queryFn: () => api.thread(proposalId, sort),
  });

  useLiveRefresh(realtime, ['thread']);

  const post = useMutation({
    mutationFn: () => api.postMessage(proposalId, body.trim(), replyTo?.id ?? null),
    onSuccess: () => {
      // Ответ уже ушёл: родитель записан до сброса, иначе ветку не раскрыть.
      const answered = replyTo;
      setBody('');
      setReplyTo(null);
      setError(null);
      // Свой ответ виден сразу: иначе человек решит, что сообщение пропало
      // (`BR-WEB-16`).
      if (answered) {
        const root = rootIdOf(thread.data?.messages, answered.id);
        if (root) {
          setExpanded((current) => new Set(current).add(root));
        }
      }
      queryClient.invalidateQueries({ queryKey: ['thread', proposalId] });
      queryClient.invalidateQueries({ queryKey: ['proposal', proposalId] });
    },
    onError: (caught) => {
      setError(caught instanceof ApiError ? caught.message : 'Сообщение не отправилось.');
    },
  });

  const changeSort = (next: MessageSort) => {
    setSort(next);
    // Дерево пересобирается сервером: раскрытые id устарели бы (`BR-WEB-16`).
    setExpanded(new Set());
  };

  const toggle = (rootId: string) => {
    setExpanded((current) => {
      const next = new Set(current);
      if (next.has(rootId)) {
        next.delete(rootId);
      } else {
        next.add(rootId);
      }
      return next;
    });
  };

  return (
    <section className="card stack" aria-labelledby="discussion-title">
      <div className="row">
        <h2 id="discussion-title">Обсуждение</h2>
        <span className="spacer" />
        <div className="chips" role="group" aria-label="Сортировка обсуждения">
          <Chip active={sort === 'relevant'} onClick={() => changeSort('relevant')}>
            По делу
          </Chip>
          <Chip active={sort === 'new'} onClick={() => changeSort('new')}>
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
              expanded={expanded.has(message.id)}
              onToggle={() => toggle(message.id)}
              nested={false}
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
  expanded,
  onToggle,
  nested,
}: {
  message: Message;
  proposalId: string;
  onReply: (message: Message) => void;
  readOnly: boolean;
  expanded: boolean;
  onToggle: () => void;
  nested: boolean;
}) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const mark = useMutation({
    mutationFn: (kind: 'UP' | 'DOWN') => api.markMessage(message.id, kind),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['thread', proposalId] }),
  });
  const hidden = hiddenCount(message);

  return (
    <article className="message">
      <PersonAvatar
        userId={message.authorId}
        name={message.authorName}
        hasAvatar={message.authorHasAvatar}
        size={nested ? 'sm' : 'md'}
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
          {/* `canReply` приходит с сервера (`BR-DISC-9`, `BR-WEB-15`): на
              третьем уровне отвечает только автор корня, остальным кнопка не
              показывается вовсе. */}
          {!readOnly && message.canReply && (
            <Button variant="ghost" small onClick={() => onReply(message)}>
              Ответить
            </Button>
          )}
        </div>

        {/* Ответы свёрнуты, пока их не раскроют (`BR-WEB-16`). Число — всё
            скрытое поддерево, а не только прямые ответы. Переключатель есть
            только у корня ветки: внутри раскрытой ветки сворачивать нечего. */}
        {!nested && hidden > 0 && !expanded && (
          <Button variant="ghost" small onClick={onToggle} aria-expanded={false}>
            + {hidden}
          </Button>
        )}

        {message.replies.length > 0 && (nested || expanded) && (
          <div className="stack" style={{ gap: 12 }}>
            <div className="replies">
              {message.replies.map((reply) => (
                <MessageNode
                  key={reply.id}
                  message={reply}
                  proposalId={proposalId}
                  onReply={onReply}
                  readOnly={readOnly}
                  expanded={expanded}
                  onToggle={onToggle}
                  nested
                />
              ))}
            </div>
            {!nested && (
              <div>
                <Button variant="ghost" small onClick={onToggle} aria-expanded>
                  Свернуть
                </Button>
              </div>
            )}
          </div>
        )}
      </div>
    </article>
  );
}

/**
 * Сколько сообщений скрыто под этим — всё поддерево (`BR-WEB-16`).
 *
 * <p>Считается по присланному дереву, а не по новому запросу: сервер уже
 * отдал всё, и цифра на кнопке должна совпадать с тем, что она откроет.
 */
function hiddenCount(message: Message): number {
  return message.replies.reduce((total, reply) => total + 1 + hiddenCount(reply), 0);
}

/**
 * Корень ветки, в которой находится сообщение, по присланному дереву
 * (`BR-WEB-16`).
 *
 * <p>Родитель в ответе не приходит, подниматься вверх не по чему — поэтому
 * ищем вниз от корней. Нужен, чтобы после своего ответа раскрыть именно ту
 * ветку, куда писали.
 *
 * @param messages корневые сообщения ветки
 * @param targetId сообщение, на которое отвечали
 * @return id корня или {@code null}, если сообщение ещё не пришло
 */
function rootIdOf(messages: Message[] | undefined, targetId: string): string | null {
  for (const message of messages ?? []) {
    if (message.id === targetId || containsMessage(message, targetId)) {
      return message.id;
    }
  }
  return null;
}

function containsMessage(message: Message, targetId: string): boolean {
  return message.replies.some(
    (reply) => reply.id === targetId || containsMessage(reply, targetId),
  );
}
