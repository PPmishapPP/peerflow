import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Alert, Button, ErrorState, Skeleton } from '../../shared/ui/components';
import { formatDateTime, formatMoney, formatSize } from '../../shared/format';
import { ApiError } from '../../shared/api/client';

/**
 * Отчёт лидера (`BR-LIFE-7`, `BR-BUDGET-4`, `BR-BUDGET-5`, `BR-WEB-7`).
 *
 * <p>Текст отчёта — обычное сообщение в обсуждении, поэтому здесь только
 * файлы и журнал трат, как ответил сервер. Остаток бюджета клиент не считает:
 * он приходит готовым числом.
 */
export function LeaderReportScreen() {
  const { api, realtime } = useSession();
  const { proposalId = '' } = useParams();
  const queryClient = useQueryClient();
  const [text, setText] = useState('');
  const [file, setFile] = useState<File | null>(null);
  const [amount, setAmount] = useState('');
  const [note, setNote] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [downloading, setDownloading] = useState<string | null>(null);

  const report = useQuery({
    queryKey: ['report', proposalId],
    queryFn: () => api.report(proposalId),
    enabled: Boolean(proposalId),
  });

  const proposal = useQuery({
    queryKey: ['proposal', proposalId],
    queryFn: () => api.proposal(proposalId),
    enabled: Boolean(proposalId),
  });

  useLiveRefresh(realtime, ['report']);

  const invalidate = () => {
    queryClient.invalidateQueries({ queryKey: ['report', proposalId] });
    queryClient.invalidateQueries({ queryKey: ['thread', proposalId] });
  };

  const publish = useMutation({
    mutationFn: async () => {
      const form = new FormData();
      if (text.trim()) {
        form.append('text', text.trim());
      }
      if (file) {
        form.append('file', file, file.name);
      }
      return api.publishReport(proposalId, form);
    },
    onSuccess: () => {
      setText('');
      setFile(null);
      setError(null);
      // Текст отчёта уходит в обсуждение, поэтому здесь меняются только
      // файлы и траты — без подтверждения экран выглядел бы «не сработавшим».
      setNotice('Отчёт опубликован: текст появился в обсуждении под задачей.');
      invalidate();
    },
    onError: (caught) => {
      setNotice(null);
      setError(caught instanceof ApiError ? caught.message : 'Отчёт не опубликован.');
    },
  });

  const spend = useMutation({
    mutationFn: () => api.spend(proposalId, Math.round(Number(amount)), note.trim() || null),
    onSuccess: () => {
      setAmount('');
      setNote('');
      setError(null);
      setNotice('Трата записана.');
      invalidate();
    },
    onError: (caught) => {
      setNotice(null);
      setError(caught instanceof ApiError ? caught.message : 'Трата не записана.');
    },
  });

  /**
   * Скачивание с токеном (`BR-WEB-7`).
   *
   * <p>Обычная ссылка не подходит: браузер не приложит заголовок
   * `Authorization`, и сервер закроет файл как чужой (`BR-PRIV-1`). Поэтому
   * берём файл тем же клиентом и отдаём браузеру готовым.
   */
  async function download(id: string, fileName: string) {
    setDownloading(id);
    setError(null);
    setNotice(null);
    try {
      const file = await api.attachment(id);
      const url = URL.createObjectURL(file);
      const link = document.createElement('a');
      link.href = url;
      link.download = fileName;
      link.click();
      // Ссылку на объект надо освободить, иначе файл висит в памяти вкладки.
      URL.revokeObjectURL(url);
    } catch (caught) {
      setError(caught instanceof ApiError ? caught.message : 'Файл не скачался.');
    } finally {
      setDownloading(null);
    }
  }

  if (report.isLoading) {
    return <Skeleton count={3} />;
  }

  if (report.isError) {
    return (
      <ErrorState message="Не удалось открыть отчёт." onRetry={() => void report.refetch()} />
    );
  }

  const data = report.data;
  if (!data) {
    return <ErrorState message="Отчёт не найден." />;
  }

  return (
    <div className="screen">
      <header className="screen-header">
        <Link to={`/proposals/${proposalId}`} className="small">
          ← К задаче
        </Link>
        <h1>Отчёт по задаче</h1>
      </header>

      {proposal.data && <p className="muted">{proposal.data.title}</p>}

      {error && <Alert tone="error">{error}</Alert>}
      {!error && notice && <Alert>{notice}</Alert>}

      <div className="card stack">
        <div className="row">
          <span className="badge">бюджет задачи {formatMoney(data.budget)}</span>
          <span className="badge">потрачено {formatMoney(data.spent)}</span>
          <span className="badge badge-accent">остаток {formatMoney(data.remaining)}</span>
        </div>
        <div
          className="scale"
          role="img"
          aria-label={`Потрачено ${data.spent} из ${data.budget}`}
        >
          <div
            className="scale-fill"
            style={{
              width: `${data.budget > 0 ? Math.min(100, (data.spent / data.budget) * 100) : 0}%`,
            }}
          />
        </div>
      </div>

      <form
        className="card stack"
        onSubmit={(event) => {
          event.preventDefault();
          if (!text.trim() && !file) {
            setError('Добавьте текст отчёта или файл');
            return;
          }
          publish.mutate();
        }}
        noValidate
      >
        <h2>Опубликовать отчёт</h2>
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
          <span className="field-hint">До 10 МБ. Текст отчёта виден в обсуждении.</span>
        </div>
        <div>
          <Button type="submit" variant="primary" disabled={publish.isPending}>
            {publish.isPending ? 'Публикуем…' : 'Опубликовать'}
          </Button>
        </div>
      </form>

      <form
        className="card stack"
        onSubmit={(event) => {
          event.preventDefault();
          const value = Number(amount);
          if (!Number.isFinite(value) || value <= 0) {
            setError('Сумма траты должна быть больше нуля');
            return;
          }
          if (value > data.remaining) {
            setError('Трата не может превысить остаток бюджета');
            return;
          }
          spend.mutate();
        }}
        noValidate
      >
        <h2>Записать трату</h2>
        <div className="row" style={{ alignItems: 'flex-end' }}>
          <div className="field" style={{ flex: '1 1 160px' }}>
            <label className="field-label" htmlFor="expense-amount">
              Сумма, ₽
            </label>
            <input
              id="expense-amount"
              className="input"
              type="number"
              inputMode="numeric"
              min={1}
              step={1}
              value={amount}
              onChange={(event) => setAmount(event.target.value)}
            />
          </div>
          <div className="field" style={{ flex: '2 1 240px' }}>
            <label className="field-label" htmlFor="expense-note">
              На что
            </label>
            <input
              id="expense-note"
              className="input"
              value={note}
              onChange={(event) => setNote(event.target.value)}
            />
          </div>
          <Button type="submit" variant="ghost" disabled={spend.isPending}>
            Записать
          </Button>
        </div>
        <span className="field-hint">
          Бюджет виртуальный: запись — учётная строка, перевода денег нет.
        </span>
      </form>

      <section className="card stack" aria-labelledby="files-title">
        <h2 id="files-title">Файлы</h2>
        {data.files.length === 0 ? (
          <p className="muted">Файлов пока нет.</p>
        ) : (
          <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
            {data.files.map((attachment) => (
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
                  {attachment.authorName} · {formatDateTime(attachment.createdAt)} ·{' '}
                  {formatSize(attachment.sizeBytes)}
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="card stack" aria-labelledby="expenses-title">
        <h2 id="expenses-title">Траты</h2>
        {data.expenses.length === 0 ? (
          <p className="muted">Трат пока нет.</p>
        ) : (
          <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
            {data.expenses.map((expense) => (
              <li className="row" key={expense.id}>
                <strong>{formatMoney(expense.amount)}</strong>
                <span>{expense.note ?? '—'}</span>
                <span className="small muted">
                  {expense.memberName} · {formatDateTime(expense.createdAt)}
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );
}
