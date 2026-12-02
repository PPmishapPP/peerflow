import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, ErrorState, Skeleton } from '../../shared/ui/components';
import { ApiError } from '../../shared/api/client';
import type { Task } from '../../shared/api/types';
import { SubtaskList, SubtaskProgress } from './SubtaskList';

/**
 * Дерево подзадач на странице задачи (`BR-TASK-3`, `BR-SUB-8`, `BR-SUB-1`).
 *
 * <p>Дерево и признак «можно дробить» приходят одним ответом: число кнопок и
 * список подзадач относятся к одному моменту времени. Признак считает сервер
 * (`BR-WEB-5`), поэтому кнопки декомпозиции не бывает у того, кому сервер
 * откажет.
 *
 * <p>Дерево показывает и закрытые подзадачи: история работы не пропадает
 * (`BR-SUB-8`). Если задача закрыта, форма создания исчезает — ветка только
 * читается (`BR-SUB-9`).
 */
export function SubtaskTreeSection({
  task,
  parentId,
  heading = 'Подзадачи',
}: {
  task: Task;
  /** Родитель для новой подзадачи; не задан — верхний уровень дерева. */
  parentId?: string;
  heading?: string;
}) {
  const { api } = useSession();
  const treeKey = ['subtasks', task.id] as const;

  const tree = useQuery({
    queryKey: treeKey,
    queryFn: () => api.subtasks(task.id),
  });

  if (tree.isLoading) {
    return <Skeleton count={2} />;
  }

  if (tree.isError) {
    return (
      <ErrorState message="Не удалось открыть подзадачи." onRetry={() => void tree.refetch()} />
    );
  }

  const data = tree.data;
  if (!data) {
    return <ErrorState message="Подзадач нет." />;
  }

  const subtasks = parentId
    ? data.subtasks.filter((subtask) => subtask.parentId === parentId)
    : data.subtasks;

  return (
    <section className="card stack" aria-labelledby={`subtasks-${task.id}`}>
      <div className="row">
        <h2 id={`subtasks-${task.id}`}>{heading}</h2>
        <span className="spacer" />
        <SubtaskProgress open={task.openSubtasks} closed={task.closedSubtasks} />
      </div>

      <SubtaskList taskId={task.id} subtasks={subtasks} />

      {data.canDecompose && task.stage === 'IN_WORK' && (
        <DecomposeForm taskId={task.id} parentId={parentId} />
      )}
    </section>
  );
}

/**
 * Форма «декомпозировать» (`BR-SUB-1`, `BR-SUB-2`).
 *
 * <p>Исполнителя можно не выбирать: пустой выбор — «исполняет лидер задачи»
 * (`BR-SUB-3`), и это подписано словами, чтобы пустое поле не читалось как
 * «исполнителя нет».
 *
 * <p>Состав сообщества берётся отдельным запросом: форма нужна редко, а список
 * задач не должен тянуть членов на каждую строку.
 */
function DecomposeForm({ taskId, parentId }: { taskId: string; parentId?: string }) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [executorId, setExecutorId] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const members = useQuery({
    queryKey: ['members'],
    queryFn: () => api.members(),
  });

  const create = useMutation({
    mutationFn: () =>
      api.createSubtask(taskId, {
        parentId: parentId ?? null,
        title: title.trim(),
        description: description.trim(),
        executorId: executorId || null,
      }),
    onSuccess: () => {
      setTitle('');
      setDescription('');
      setExecutorId('');
      setError(null);
      setNotice('Подзадача создана.');
      void queryClient.invalidateQueries({ queryKey: ['subtasks', taskId] });
      void queryClient.invalidateQueries({ queryKey: ['task', taskId] });
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
    },
    onError: (caught) => {
      setNotice(null);
      // Отказ сервера — текстом: `detail` из `problem+json` уже говорит причину
      // (`BR-SUB-1`, `BR-WEB-5`).
      setError(caught instanceof ApiError ? caught.message : 'Подзадача не создана.');
    },
  });

  return (
    <form
      className="stack"
      onSubmit={(event) => {
        event.preventDefault();
        setNotice(null);
        if (!title.trim() || !description.trim()) {
          setError('Заголовок и описание обязательны.');
          return;
        }
        create.mutate();
      }}
      noValidate
    >
      <h3>{parentId ? 'Дробить дальше' : 'Разбить на подзадачу'}</h3>
      {error && <Alert tone="error">{error}</Alert>}
      {!error && notice && <Alert>{notice}</Alert>}
      <div className="field">
        <label className="field-label" htmlFor={`subtask-title-${parentId ?? taskId}`}>
          Заголовок
        </label>
        <input
          id={`subtask-title-${parentId ?? taskId}`}
          className="input"
          value={title}
          maxLength={200}
          onChange={(event) => setTitle(event.target.value)}
        />
      </div>
      <div className="field">
        <label className="field-label" htmlFor={`subtask-description-${parentId ?? taskId}`}>
          Что нужно сделать
        </label>
        <textarea
          id={`subtask-description-${parentId ?? taskId}`}
          className="textarea"
          value={description}
          onChange={(event) => setDescription(event.target.value)}
        />
      </div>
      <div className="field">
        <label className="field-label" htmlFor={`subtask-executor-${parentId ?? taskId}`}>
          Исполнитель
        </label>
        <select
          id={`subtask-executor-${parentId ?? taskId}`}
          className="select"
          value={executorId}
          onChange={(event) => setExecutorId(event.target.value)}
        >
          <option value="">Без исполнителя — исполняет лидер задачи</option>
          {(members.data ?? []).map((member) => (
            <option key={member.id} value={member.id}>
              {member.displayName}
            </option>
          ))}
        </select>
        <span className="field-hint">
          Пустое назначение значит «исполняет действующий лидер задачи».
        </span>
      </div>
      <div>
        <Button type="submit" variant="primary" disabled={create.isPending}>
          {create.isPending ? 'Создаём…' : 'Создать подзадачу'}
        </Button>
      </div>
    </form>
  );
}
