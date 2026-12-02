import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDateTime, formatSize } from '../../shared/format';
import { ApiError } from '../../shared/api/client';
import type { QueryKey } from '@tanstack/react-query';
import type { ReportComment, ReportEntry } from '../../shared/api/types';

/**
 * Один отчёт: текст, файлы, метки и комментарии (`BR-REPORT-1`,
 * `BR-REPORT-2`, `BR-DISC-8`, `BR-SUB-4`).
 *
 * <p>Механика отчёта под задачей и под подзадачей одна и та же
 * (`BR-SUB-4`), поэтому и код один: отличается только адрес, по которому надо
 * перечитать данные. Две копии разошлись бы в мелочах — например, в том, можно
 * ли оценивать свой отчёт.
 *
 * <p>Метки отчёта — только счётчики: место отчёта не меняется
 * (`BR-REL-4`). Комментарии приходят уже отсортированными по значимости.
 *
 * <p>`authorRole` — снимок «кем был автор в момент публикации»
 * (`BR-SUB-4`): клиент показывает его как прислано и не выводит из текущего
 * мандата, который к моменту чтения мог смениться.
 */
export function ReportBlock({
  entry,
  readOnly,
  refreshKey,
  leadBadge = 'лидер',
}: {
  entry: ReportEntry;
  readOnly: boolean;
  refreshKey: QueryKey;
  /**
   * Как подписать ответ ведущего (`BR-DISC-8`).
   *
   * <p>Под отчётом задачи ведущий — её лидер, и подпись должна называть его
   * лидером. Под отчётом подзадачи ведущим может быть исполнитель, поэтому
   * слово «лидер» там было бы неправдой. Правило одно — «кто ответил»; разница
   * только в подписи, и она приходит из места показа.
   */
  leadBadge?: string;
}) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [downloading, setDownloading] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const refresh = () => queryClient.invalidateQueries({ queryKey: refreshKey });

  const mark = useMutation({
    mutationFn: (kind: 'UP' | 'DOWN') => api.markReport(entry.id, kind),
    onSuccess: refresh,
  });

  const comment = useMutation({
    mutationFn: (body: string) => api.commentReport(entry.id, body),
    onSuccess: refresh,
  });

  /**
   * Скачивание с токеном (`BR-WEB-7`): ссылка не приложит `Authorization`, и
   * сервер закроет файл как чужой (`BR-PRIV-1`).
   */
  async function download(id: string, fileName: string) {
    setDownloading(id);
    setError(null);
    try {
      const blob = await api.attachment(id);
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = fileName;
      link.click();
      URL.revokeObjectURL(url);
    } catch (caught) {
      setError(caught instanceof ApiError ? caught.message : 'Файл не скачался.');
    } finally {
      setDownloading(null);
    }
  }

  return (
    <article className="card stack" style={{ boxShadow: 'none' }}>
      <div className="row">
        <PersonAvatar
          userId={entry.authorId}
          name={entry.authorName}
          hasAvatar={entry.authorHasAvatar}
        />
        <strong>
          <PersonName userId={entry.authorId} name={entry.authorName} />
        </strong>
        {entry.authorRole === 'EXECUTOR' && <span className="badge">исполнитель</span>}
        <span className="small muted">{formatDateTime(entry.createdAt)}</span>
        <span className="spacer" />
        <span className="mark-group">
          <button
            type="button"
            className="mark-btn"
            data-kind="UP"
            aria-pressed={entry.myMark === 'UP'}
            aria-label={`Отчёт по делу: ${entry.up}`}
            disabled={readOnly || !entry.canMark || mark.isPending}
            onClick={() => mark.mutate('UP')}
            title={entry.canMark && !readOnly ? 'По делу' : 'Оценивать нельзя'}
          >
            ↑ {entry.up}
          </button>
          <button
            type="button"
            className="mark-btn"
            data-kind="DOWN"
            aria-pressed={entry.myMark === 'DOWN'}
            aria-label={`Отчёт не по делу: ${entry.down}`}
            disabled={readOnly || !entry.canMark || mark.isPending}
            onClick={() => mark.mutate('DOWN')}
            title={entry.canMark && !readOnly ? 'Не по делу' : 'Оценивать нельзя'}
          >
            ↓ {entry.down}
          </button>
        </span>
      </div>

      {entry.body && <p className="message-text">{entry.body}</p>}

      {error && <Alert tone="error">{error}</Alert>}

      {entry.files.length > 0 && (
        <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
          {entry.files.map((attachment) => (
            <li className="row" key={attachment.id}>
              <Button
                variant="ghost"
                small
                onClick={() => void download(attachment.id, attachment.fileName)}
                disabled={downloading === attachment.id}
              >
                {attachment.fileName}
              </Button>
              <span className="small muted">
                {formatSize(attachment.sizeBytes)} · {formatDateTime(attachment.createdAt)}
              </span>
            </li>
          ))}
        </ul>
      )}

      {entry.comments.length > 0 && (
        <div className="stack" style={{ gap: 10, paddingLeft: 16 }}>
          {entry.comments.map((item) => (
            <CommentBlock
              key={item.id}
              reportId={entry.id}
              comment={item}
              readOnly={readOnly}
              refreshKey={refreshKey}
              leadBadge={leadBadge}
            />
          ))}
        </div>
      )}

      {!readOnly && (
        <CommentForm
          label={`Комментировать отчёт ${entry.authorName}`}
          onSubmit={(body) => comment.mutate(body)}
          pending={comment.isPending}
        />
      )}
    </article>
  );
}

/** Комментарий к отчёту с ответом ведущего ровно одним уровнем (`BR-DISC-8`). */
function CommentBlock({
  reportId,
  comment,
  readOnly,
  refreshKey,
  leadBadge,
}: {
  reportId: string;
  comment: ReportComment;
  readOnly: boolean;
  refreshKey: QueryKey;
  leadBadge: string;
}) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [replying, setReplying] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const refresh = () => queryClient.invalidateQueries({ queryKey: refreshKey });

  const mark = useMutation({
    mutationFn: (kind: 'UP' | 'DOWN') => api.markReportComment(reportId, comment.id, kind),
    onSuccess: refresh,
  });

  const reply = useMutation({
    mutationFn: (body: string) => api.commentReport(reportId, body, comment.id),
    onSuccess: () => {
      setReplying(false);
      setError(null);
      refresh();
    },
    onError: (caught) => {
      // Отвечать может только ведущий отчёта (`BR-SUB-4`): отказ сервера
      // показывается текстом, а форма остаётся — человек не теряет введённое.
      setError(caught instanceof ApiError ? caught.message : 'Ответ не отправлен.');
    },
  });

  return (
    <div className="stack" style={{ gap: 4 }}>
      <div className="row">
        <PersonAvatar
          userId={comment.authorId}
          name={comment.authorName}
          hasAvatar={comment.authorHasAvatar}
        />
        <span>
          <PersonName userId={comment.authorId} name={comment.authorName} />
        </span>
        <span className="small muted">{formatDateTime(comment.createdAt)}</span>
      </div>
      <p className="message-text">{comment.body}</p>
      <div className="row">
        <span className="mark-group">
          <button
            type="button"
            className="mark-btn"
            data-kind="UP"
            aria-pressed={comment.myMark === 'UP'}
            aria-label={`Комментарий по делу: ${comment.up}`}
            disabled={readOnly || !comment.canMark || mark.isPending}
            onClick={() => mark.mutate('UP')}
          >
            ↑ {comment.up}
          </button>
          <button
            type="button"
            className="mark-btn"
            data-kind="DOWN"
            aria-pressed={comment.myMark === 'DOWN'}
            aria-label={`Комментарий не по делу: ${comment.down}`}
            disabled={readOnly || !comment.canMark || mark.isPending}
            onClick={() => mark.mutate('DOWN')}
          >
            ↓ {comment.down}
          </button>
        </span>
        {!readOnly && !comment.reply && (
          <Button variant="ghost" small onClick={() => setReplying((open) => !open)}>
            Ответить
          </Button>
        )}
      </div>

      {error && <Alert tone="error">{error}</Alert>}

      {comment.reply && (
        <div className="replies" style={{ paddingLeft: 16 }}>
          <div className="row">
            <PersonAvatar
              userId={comment.reply.authorId}
              name={comment.reply.authorName}
              hasAvatar={comment.reply.authorHasAvatar}
              size="sm"
            />
            <span>
              <PersonName userId={comment.reply.authorId} name={comment.reply.authorName} />
            </span>
            <span className="badge">{leadBadge}</span>
            <span className="small muted">{formatDateTime(comment.reply.createdAt)}</span>
          </div>
          <p className="message-text">{comment.reply.body}</p>
        </div>
      )}

      {replying && (
        <CommentForm
          label="Ответ на комментарий"
          onSubmit={(body) => reply.mutate(body)}
          pending={reply.isPending}
        />
      )}
    </div>
  );
}

function CommentForm({
  label,
  onSubmit,
  pending,
}: {
  label: string;
  onSubmit: (body: string) => void;
  pending: boolean;
}) {
  const [body, setBody] = useState('');
  const [error, setError] = useState<string | null>(null);

  return (
    <form
      className="stack"
      onSubmit={(event) => {
        event.preventDefault();
        if (!body.trim()) {
          setError('Комментарий не может быть пустым');
          return;
        }
        setError(null);
        onSubmit(body.trim());
        setBody('');
      }}
      noValidate
    >
      {error && <Alert tone="error">{error}</Alert>}
      <label className="visually-hidden" htmlFor={`comment-${label}`}>
        {label}
      </label>
      <textarea
        id={`comment-${label}`}
        className="textarea"
        placeholder="Комментарий…"
        value={body}
        onChange={(event) => setBody(event.target.value)}
      />
      <div>
        <Button type="submit" variant="ghost" small disabled={pending}>
          Отправить
        </Button>
      </div>
    </form>
  );
}

/**
 * Публикация отчёта: текст, файл или оба одной отправкой (`BR-LIFE-7`).
 *
 * <p>`publish` — адрес, по которому отчёт уходит: под задачей и под подзадачей
 * он разный, а правило «пустой отчёт не создаётся» одно (`BR-SUB-4`).
 */
export function PublishReportForm({
  publish,
  refreshKey,
}: {
  publish: (form: FormData) => Promise<unknown>;
  refreshKey: QueryKey;
}) {
  const queryClient = useQueryClient();
  const [text, setText] = useState('');
  const [file, setFile] = useState<File | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const send = useMutation({
    mutationFn: async () => {
      const form = new FormData();
      if (text.trim()) {
        form.append('text', text.trim());
      }
      if (file) {
        form.append('file', file, file.name);
      }
      return publish(form);
    },
    onSuccess: () => {
      setText('');
      setFile(null);
      setError(null);
      setNotice('Отчёт опубликован.');
      void queryClient.invalidateQueries({ queryKey: refreshKey });
    },
    onError: (caught) => {
      setNotice(null);
      setError(caught instanceof ApiError ? caught.message : 'Отчёт не опубликован.');
    },
  });

  return (
    <form
      className="card stack"
      onSubmit={(event) => {
        event.preventDefault();
        setNotice(null);
        if (!text.trim() && !file) {
          setError('Добавьте текст отчёта или файл');
          return;
        }
        send.mutate();
      }}
      noValidate
    >
      <h2>Опубликовать отчёт</h2>
      {error && <Alert tone="error">{error}</Alert>}
      {!error && notice && <Alert>{notice}</Alert>}
      <div className="field">
        <label className="field-label" htmlFor="report-text">
          Что сделано
        </label>
        <textarea
          id="report-text"
          className="textarea"
          value={text}
          onChange={(event) => setText(event.target.value)}
        />
      </div>
      <div className="field">
        <label className="field-label" htmlFor="report-file">
          Файл
        </label>
        <input
          id="report-file"
          className="input"
          type="file"
          accept=".pdf,.txt,.md,.csv,.png,.jpg,.jpeg,.webp,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.odt,.ods,.odp"
          onChange={(event) => setFile(event.target.files?.[0] ?? null)}
        />
        <span className="field-hint">До 10 МБ.</span>
      </div>
      <div>
        <Button type="submit" variant="primary" disabled={send.isPending}>
          {send.isPending ? 'Публикуем…' : 'Опубликовать'}
        </Button>
      </div>
    </form>
  );
}
