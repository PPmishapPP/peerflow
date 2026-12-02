import { Link } from 'react-router-dom';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDateTime } from '../../shared/format';
import type { Subtask } from '../../shared/api/types';

/**
 * Дерево подзадач плоским списком (`BR-SUB-8`).
 *
 * <p>Сервер присылает подзадачи в порядке обхода и с готовой глубиной; клиент
 * только рисует отступ и не собирает дерево сам (`BR-WEB-5`). Поэтому здесь нет
 * рекурсии: `depth` — единственное, что отличает уровень строки.
 *
 * <p>Закрытые подзадачи остаются в списке с пометкой стадии: история работы не
 * пропадает (`BR-SUB-8`). Стадии — подписи сервера (`BR-WEB-5`).
 */
export function SubtaskList({
  taskId,
  subtasks,
}: {
  taskId: string;
  subtasks: Subtask[];
}) {
  if (subtasks.length === 0) {
    return <p className="muted">Подзадач нет — работа не разбита.</p>;
  }

  return (
    <ul className="subtask-tree" aria-label="Подзадачи">
      {subtasks.map((subtask) => (
        <li
          key={subtask.id}
          className="subtask-row"
          data-depth={subtask.depth}
          style={{ paddingLeft: 8 + subtask.depth * 20 }}
        >
          <Link to={`/tasks/${taskId}/subtasks/${subtask.id}`} className="card-link stack">
            <span className="row">
              <span className="card-title">{subtask.title}</span>
              <span className="spacer" />
              <span
                className={
                  subtask.stage === 'CLOSED'
                    ? 'badge badge-success'
                    : subtask.stage === 'ON_REVIEW'
                      ? 'badge badge-warning'
                      : 'badge'
                }
              >
                {subtask.stageLabel}
              </span>
            </span>
            {subtask.executorName ? (
              <span className="row small muted">
                <PersonAvatar
                  userId={subtask.executorId}
                  name={subtask.executorName}
                  hasAvatar={subtask.executorHasAvatar}
                  size="sm"
                />
                <span>
                  исполняет <PersonName userId={subtask.executorId} name={subtask.executorName} />
                  {subtask.executorAssigned ? '' : ' (лидер задачи)'}
                </span>
              </span>
            ) : (
              <span className="small muted">исполнителя нет — лидера у задачи тоже нет</span>
            )}
            {subtask.stage === 'ON_REVIEW' && subtask.claimedAt && (
              <span className="small muted">
                заявлена {formatDateTime(subtask.claimedAt)}
              </span>
            )}
          </Link>
        </li>
      ))}
    </ul>
  );
}

/**
 * Прогресс ветки — «закрыто N из M» (`BR-SUB-8`).
 *
 * <p>Оба числа приходят с сервера. Считать их на клиенте по загруженному дереву
 * нельзя: список задач не тянет подзадачи, и числа разъехались бы с задачей,
 * открытой по прямой ссылке.
 */
export function SubtaskProgress({
  open,
  closed,
}: {
  open: number;
  closed: number;
}) {
  const total = open + closed;
  if (total === 0) {
    return <span className="small muted">подзадач нет</span>;
  }
  return (
    <span className="small muted">
      подзадачи: закрыто {closed} из {total}
    </span>
  );
}
