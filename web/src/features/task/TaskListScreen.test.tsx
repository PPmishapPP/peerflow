import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeStandingState, makeStandingTask, makeSubtask, makeSubtaskTree, makeTask } from '../../test/fakes';
import { TaskListScreen } from './TaskListScreen';

/**
 * Раздел «Задачи» (`BR-RANK-4`, `BR-RANK-5`, `BR-SUB-8`, `BR-WEB-5`):
 * порядок и прогресс ветки считает сервер, у раздела своя сортировка, а
 * закрытая задача в список не попадает — это решает сервер.
 */
describe('раздел «Задачи»', () => {
  it('показывает задачи в присланном порядке', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          makeTask({ id: 't1', title: 'Дорогая', taskBudget: 9_000 }),
          makeTask({ id: 't2', title: 'Дешёвая', taskBudget: 3_000 }),
        ]),
      },
    });

    expect(await screen.findByRole('heading', { name: 'Задачи' })).toBeInTheDocument();
    const titles = screen.getAllByRole('link').map((link) => link.textContent ?? '');
    expect(titles.findIndex((text) => text.includes('Дорогая'))).toBeLessThan(
      titles.findIndex((text) => text.includes('Дешёвая')),
    );
  });

  it('выбранная сортировка уходит на сервер', async () => {
    const tasks = vi.fn().mockResolvedValue([]);
    renderScreen(<TaskListScreen />, { api: { tasks } });

    await screen.findByRole('heading', { name: 'Задачи' });
    expect(tasks).toHaveBeenLastCalledWith('price');

    await userEvent.click(screen.getByRole('button', { name: 'Новые' }));
    await waitFor(() => expect(tasks).toHaveBeenLastCalledWith('new'));
  });

  it('прогресс ветки — числа сервера, а не пересчёт на клиенте (BR-SUB-8)', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          // Сервер говорит «закрыто 1 из 3», и клиент обязан показать это,
          // даже если загрузил бы другое дерево.
          makeTask({ id: 't1', title: 'Дверь', openSubtasks: 2, closedSubtasks: 1 }),
        ]),
      },
    });

    expect(await screen.findByText('подзадачи: закрыто 1 из 3')).toBeInTheDocument();
  });

  it('задача без подзадач подписана «без разбивки», а не нулём', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          makeTask({ id: 't1', openSubtasks: 0, closedSubtasks: 0 }),
        ]),
      },
    });

    expect(await screen.findByText('без разбивки')).toBeInTheDocument();
  });

  it('задача без лидера подписана, а не выглядит ошибкой', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi
          .fn()
          .mockResolvedValue([
            makeTask({ id: 't1', taskBudget: null, leaderName: null, leaderId: null }),
          ]),
      },
    });

    expect(await screen.findByText('лидера нет')).toBeInTheDocument();
    expect(screen.getByText(/ждёт поддержанного кандидата/)).toBeInTheDocument();
  });

  it('работа без денег не показывает потолок и ноль (BR-BUDGET-12)', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          makeTask({ id: 't1', title: 'Субботник', ceiling: null, taskBudget: null }),
        ]),
      },
    });

    expect(await screen.findByText('Субботник')).toBeInTheDocument();
    expect(screen.queryByText(/потолок/)).not.toBeInTheDocument();
    expect(screen.queryByText(/0\s₽/)).not.toBeInTheDocument();
  });

  it('постоянная работа с месячным бюджетом показывает сумму месяца (BR-BUDGET-13)', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          makeStandingTask({
            id: 't2',
            title: 'Бухгалтерия',
            standing: makeStandingState({ monthlyBudget: 50_000 }),
          }),
        ]),
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Постоянные' }));

    expect(await screen.findByText(/50\s000.*в месяц/)).toBeInTheDocument();
  });

  it('идёт закрытие видно в строке', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([makeTask({ id: 't1', closureOpen: true })]),
      },
    });

    expect(await screen.findByText('идёт закрытие')).toBeInTheDocument();
  });

  it('пустой раздел объясняет, что работы нет', async () => {
    renderScreen(<TaskListScreen />, {
      api: { tasks: vi.fn().mockResolvedValue([]) },
    });

    expect(await screen.findByText('Разовых задач в работе пока нет.')).toBeInTheDocument();
  });

  it('ошибка загрузки не оставляет пустой экран', async () => {
    renderScreen(<TaskListScreen />, {
      api: { tasks: vi.fn().mockRejectedValue(new Error('сеть')) },
    });

    expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось загрузить задачи');
  });

  it('строка ведёт на страницу задачи', async () => {
    renderScreen(<TaskListScreen />, {
      api: { tasks: vi.fn().mockResolvedValue([makeTask({ id: 't7', title: 'Дверь' })]) },
    });

    expect(await screen.findByRole('link', { name: /Дверь/ })).toHaveAttribute(
      'href',
      '/tasks/t7',
    );
  });

  it('«раскрыть» разворачивает дерево со стадиями и закрытыми подзадачами (BR-WEB-8)', async () => {
    const subtasks = vi.fn().mockResolvedValue(
      makeSubtaskTree({
        taskId: 't1',
        subtasks: [
          makeSubtask({ id: 's1', title: 'Купить петли', depth: 0 }),
          makeSubtask({
            id: 's2',
            title: 'Прикрутить петли',
            depth: 1,
            parentId: 's1',
            stage: 'CLOSED',
            stageLabel: 'Закрыта',
          }),
        ],
      }),
    );

    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          makeTask({ id: 't1', openSubtasks: 1, closedSubtasks: 1 }),
        ]),
        subtasks,
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Раскрыть' }));

    // Дерево приходит с сервера плоским списком с `depth` (`BR-SUB-8`):
    // клиент рисует отступ, но не собирает дерево сам.
    expect(await screen.findByText('Купить петли')).toBeInTheDocument();
    expect(screen.getByText('Прикрутить петли')).toBeInTheDocument();
    expect(screen.getByText('Закрыта')).toBeInTheDocument();
    expect(subtasks).toHaveBeenCalledWith('t1');

    await userEvent.click(screen.getByRole('button', { name: 'Свернуть' }));
    expect(screen.queryByText('Купить петли')).not.toBeInTheDocument();
  });

  it('раскрытие не запрашивается, пока не нажали', async () => {
    const subtasks = vi.fn().mockResolvedValue(makeSubtaskTree());
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          makeTask({ id: 't1', openSubtasks: 2, closedSubtasks: 0 }),
        ]),
        subtasks,
      },
    });

    await screen.findByRole('button', { name: 'Раскрыть' });
    expect(subtasks).not.toHaveBeenCalled();
  });

  it('у задачи без подзадач кнопки раскрытия нет', async () => {
    renderScreen(<TaskListScreen />, {
      api: { tasks: vi.fn().mockResolvedValue([makeTask({ id: 't1' })]) },
    });

    await screen.findByRole('heading', { name: 'Задачи' });
    expect(screen.queryByRole('button', { name: 'Раскрыть' })).not.toBeInTheDocument();
  });

  /**
   * `BR-WEB-8`: работа разделена вкладками «Разовые / Постоянные» внутри
   * раздела, а не шестым пунктом навигации. Оба списка приходят одним ответом,
   * и клиент только отбирает строки по присланному `kind`.
   */
  it('вкладки «Разовые / Постоянные» показывают свой вид работы', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          makeTask({ id: 't1', title: 'Листовки' }),
          makeStandingTask({ id: 't2', title: 'Бухгалтерия' }),
        ]),
      },
    });

    expect(await screen.findByText('Листовки')).toBeInTheDocument();
    expect(screen.queryByText('Бухгалтерия')).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Постоянные' }));

    expect(await screen.findByText('Бухгалтерия')).toBeInTheDocument();
    expect(screen.queryByText('Листовки')).not.toBeInTheDocument();
  });

  it('постоянная работа показывает ставку и подписчиков, а не потолок', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          makeStandingTask({
            id: 't2',
            title: 'Бухгалтерия',
            standing: makeStandingState({
              rate: 100,
              subscribers: 2,
              covered: 100,
              shortfall: 0,
            }),
          }),
        ]),
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Постоянные' }));

    expect(await screen.findByText(/100.*в сутки/)).toBeInTheDocument();
    expect(screen.getByText(/2 подписчика/)).toBeInTheDocument();
    expect(screen.getByText('ставка покрыта')).toBeInTheDocument();
    expect(screen.queryByText(/потолок/)).not.toBeInTheDocument();
  });

  it('недобор постоянной работы виден в строке', async () => {
    renderScreen(<TaskListScreen />, {
      api: {
        tasks: vi.fn().mockResolvedValue([
          makeStandingTask({ standing: makeStandingState({ covered: 40, shortfall: 60 }) }),
        ]),
      },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Постоянные' }));

    expect(await screen.findByText(/недобор/)).toBeInTheDocument();
  });

  it('пустая вкладка постоянных работ объясняет, что их нет', async () => {
    renderScreen(<TaskListScreen />, {
      api: { tasks: vi.fn().mockResolvedValue([makeTask()]) },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Постоянные' }));

    expect(await screen.findByText('Постоянной работы пока нет.')).toBeInTheDocument();
  });

  it('переключение вкладок не меняет навигацию сообщества (BR-WEB-2)', async () => {
    renderScreen(<TaskListScreen />, {
      api: { tasks: vi.fn().mockResolvedValue([]) },
    });

    await screen.findByRole('heading', { name: 'Задачи' });
    // Вкладки — не ссылки и не разделы: их роль — кнопки внутри группы.
    const group = screen.getByRole('group', { name: 'Вид работы' });
    expect(within(group).getAllByRole('button')).toHaveLength(2);
    expect(within(group).queryAllByRole('link')).toHaveLength(0);
  });
});
