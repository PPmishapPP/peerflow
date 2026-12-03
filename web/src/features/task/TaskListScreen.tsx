import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Button, Chip, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import { formatDateTime, formatMoney, plural } from '../../shared/format';
import type { Task, TaskSort, WorkKind } from '../../shared/api/types';
import { SubtaskList } from '../subtask/SubtaskList';

const taskSortOptions: Array<{ value: TaskSort; label: string }> = [
  { value: 'price', label: 'По цене' },
  { value: 'new', label: 'Новые' },
];

/**
 * Вид работы внутри раздела (`BR-WEB-8`).
 *
 * <p>Вкладки, а не шестой пункт навигации: в нижней панели пять пунктов — это
 * предел при 360px, и шестой дал бы горизонтальную прокрутку (`BR-WEB-2`).
 * Вид работы — свойство списка задач, а не отдельный раздел сообщества.
 */
const kindTabs: Array<{ value: WorkKind; label: string }> = [
  { value: 'ONE_OFF', label: 'Разовые' },
  { value: 'STANDING', label: 'Постоянные' },
];

/**
 * Раздел «Задачи» — отдельная страница со своей сортировкой (`BR-RANK-5`,
 * `BR-WEB-8`, `BR-SUB-8`).
 *
 * <p>Состав и порядок приходят с сервера (`BR-WEB-5`): клиент рисует
 * присланное и не пересортировывает. Выбор порядка хранится здесь, в разделе,
 * и не сбрасывает сортировку предложений: у разделов разные адреса и
 * независимое состояние (`BR-WEB-8`).
 *
 * <p>Работа разделена вкладками по типу (`BR-WEB-8`): разовая и постоянная
 * измеряются по-разному, и смешивать их в одном списке значило бы сравнивать
 * потолок бюджета со ставкой. Порядок внутри вкладки по-прежнему задаёт
 * сервер — клиент только отбирает строки по присланному `kind`.
 *
 * <p>Прогресс ветки — два числа от сервера (`BR-SUB-8`). Клиент их не считает:
 * список задач не тянет подзадачи, и посчитанное по загруженному разъехалось бы
 * с задачей, открытой по прямой ссылке.
 */
export function TaskListScreen() {
  const { api, realtime } = useSession();
  const [sort, setSort] = useState<TaskSort>('price');
  const [kind, setKind] = useState<WorkKind>('ONE_OFF');

  const tasks = useQuery({
    queryKey: ['tasks', sort],
    queryFn: () => api.tasks(sort),
  });

  useLiveRefresh(realtime, ['tasks', 'task']);

  const rows = (tasks.data ?? []).filter((task) => task.kind === kind);

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Задачи</h1>
        <div className="chips" role="group" aria-label="Вид работы">
          {kindTabs.map((tab) => (
            <Chip
              key={tab.value}
              active={kind === tab.value}
              onClick={() => setKind(tab.value)}
            >
              {tab.label}
            </Chip>
          ))}
        </div>
        <div className="row">
          <div className="chips" role="group" aria-label="Сортировка задач">
            {taskSortOptions.map((option) => (
              <Chip
                key={option.value}
                active={sort === option.value}
                onClick={() => setSort(option.value)}
              >
                {option.label}
              </Chip>
            ))}
          </div>
        </div>
      </header>

      {tasks.isLoading && <Skeleton count={4} />}

      {tasks.isError && (
        <ErrorState
          message="Не удалось загрузить задачи."
          onRetry={() => void tasks.refetch()}
        />
      )}

      {tasks.data &&
        (rows.length === 0 ? (
          <EmptyState>
            {kind === 'STANDING'
              ? 'Постоянной работы пока нет.'
              : 'Разовых задач в работе пока нет.'}
          </EmptyState>
        ) : (
          <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
            {rows.map((task) => (
              <li key={task.id}>
                <TaskRow task={task} />
              </li>
            ))}
          </ul>
        ))}
    </div>
  );
}

/**
 * Строка задачи (`BR-TASK-2`, `BR-TASK-4`, `BR-RANK-5`, `BR-SUB-8`).
 *
 * <p>Меток «по делу» у задачи нет: её место задаёт цена лидера, а метки
 * предложения на порядок не переносятся (`BR-RANK-6`).
 *
 * <p>У постоянной работы нет ни потолка, ни цены лидера (`BR-BUDGET-11`), зато
 * есть ставка и недобор. Показываем присланные сервером числа
 * (`BR-WEB-5`) и не подменяем ставкой потолок: это разные величины.
 *
 * <p>«Раскрыть» подгружает дерево этой задачи и показывает его под строкой
 * (`BR-WEB-8`). Дерево не приходит вместе со списком: список задач тянет
 * прогресс двумя числами, а полное дерево каждой задачи — это десятки лишних
 * запросов на тот случай, когда раскроют одну.
 */
function TaskRow({ task }: { task: Task }) {
  const total = task.openSubtasks + task.closedSubtasks;
  const [expanded, setExpanded] = useState(false);
  const standing = task.standing;

  return (
    <article className="card stack">
      <Link to={`/tasks/${task.id}`} className="card-link stack">
        <span className="card-title">{task.title}</span>
        <span className="muted small">принято {formatDateTime(task.createdAt)}</span>
        <span className="row small">
          {standing ? (
            <>
              <span className="badge badge-accent">
                {formatMoney(standing.rate)} в сутки
              </span>
              <span className="badge">
                {standing.subscribers}{' '}
                {plural(standing.subscribers, 'подписчик', 'подписчика', 'подписчиков')}
              </span>
              {standing.shortfall > 0 ? (
                <span className="badge badge-warning">
                  недобор {formatMoney(standing.shortfall)}
                </span>
              ) : (
                <span className="badge badge-success">ставка покрыта</span>
              )}
              {/* Деньги постоянной работы — отдельно от ставки и только
                  если они есть (`BR-BUDGET-13`, `BR-WEB-15`). */}
              {standing.monthlyBudget != null && (
                <span className="badge">
                  {formatMoney(standing.monthlyBudget)} в месяц
                </span>
              )}
            </>
          ) : (
            <>
              {/* Работа без денег не показывает ни потолка, ни нуля
                  (`BR-BUDGET-12`). */}
              {task.ceiling != null && (
                <span className="badge">{formatMoney(task.ceiling)} потолок</span>
              )}
              {task.taskBudget != null ? (
                <span className="badge badge-accent">
                  {formatMoney(task.taskBudget)} цена лидера
                </span>
              ) : (
                <span className="badge">лидера нет</span>
              )}
            </>
          )}
          {/* Прогресс — два числа сервера (`BR-SUB-8`), а не пересчёт дерева. */}
          {total > 0 ? (
            <span className="badge badge-success">
              подзадачи: закрыто {task.closedSubtasks} из {total}
            </span>
          ) : (
            <span className="badge">без разбивки</span>
          )}
        </span>
      </Link>
      <div className="row">
        {task.leaderName && (
          <PersonAvatar
            userId={task.leaderId}
            name={task.leaderName}
            hasAvatar={task.leaderHasAvatar}
          />
        )}
        <span className="small muted">
          {task.leaderName ? (
            <>
              лидер <PersonName userId={task.leaderId} name={task.leaderName} />
            </>
          ) : (
            'ждёт поддержанного кандидата'
          )}
        </span>
        {task.closureOpen && <span className="badge badge-warning">идёт закрытие</span>}
        <span className="spacer" />
        {total > 0 && (
          <Button
            variant="ghost"
            small
            aria-expanded={expanded}
            onClick={() => setExpanded((open) => !open)}
          >
            {expanded ? 'Свернуть' : 'Раскрыть'}
          </Button>
        )}
      </div>
      {expanded && <TaskSubtasks taskId={task.id} />}
    </article>
  );
}

/**
 * Дерево подзадач под строкой задачи (`BR-WEB-8`).
 *
 * <p>Показываются и закрытые подзадачи — с пометкой стадии: история работы не
 * пропадает. Отступ и порядок задаёт `depth` из ответа сервера
 * (`BR-WEB-5`); клиент не собирает дерево сам.
 */
function TaskSubtasks({ taskId }: { taskId: string }) {
  const { api } = useSession();

  const tree = useQuery({
    queryKey: ['subtasks', taskId],
    queryFn: () => api.subtasks(taskId),
  });

  if (tree.isLoading) {
    return <Skeleton count={2} />;
  }

  if (tree.isError) {
    return (
      <ErrorState message="Не удалось открыть подзадачи." onRetry={() => void tree.refetch()} />
    );
  }

  return <SubtaskList taskId={taskId} subtasks={tree.data?.subtasks ?? []} />;
}
