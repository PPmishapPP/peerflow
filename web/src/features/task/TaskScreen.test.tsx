import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import {
  makeClosure,
  makeExpense,
  makeLegitimacyBoard,
  makeReport,
  makeReportComment,
  makeReportEntry,
  makeSubtaskTree,
  makeTask,
} from '../../test/fakes';
import { TaskScreen } from './TaskScreen';

/**
 * Страница задачи (`BR-TASK-2`, `BR-TASK-3`, `BR-TASK-5`, `BR-REPORT-1`,
 * `BR-WEB-3`, `BR-WEB-5`): отчёты в присланном порядке, комментарии с ответом
 * лидера, легитимность и закрытие — на одной странице; кнопки отчёта и
 * закрытия видит только действующий лидер.
 */
function renderTask({
  task = makeTask(),
  report = makeReport(),
  board = makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1' }),
  closure = makeClosure(),
  api = {},
}: {
  task?: Parameters<typeof makeTask>[0];
  report?: Parameters<typeof makeReport>[0];
  board?: Parameters<typeof makeLegitimacyBoard>[0];
  closure?: Parameters<typeof makeClosure>[0];
  api?: Record<string, unknown>;
} = {}) {
  return renderScreen(<TaskScreen />, {
    route: '/tasks/t1',
    path: '/tasks/:taskId',
    api: {
      task: vi.fn().mockResolvedValue(makeTask({ id: 't1', ...task })),
      report: vi.fn().mockResolvedValue(makeReport({ taskId: 't1', ...report })),
      taskLegitimacy: vi.fn().mockResolvedValue(board),
      closure: vi.fn().mockResolvedValue(makeClosure({ taskId: 't1', ...closure })),
      // Дерево подзадач — часть страницы задачи (`BR-TASK-3`): без него экран
      // показывал бы ошибку второго блока и тест проверял бы не то.
      subtasks: vi.fn().mockResolvedValue(makeSubtaskTree({ taskId: 't1' })),
      members: vi.fn().mockResolvedValue([]),
      ...api,
    },
  });
}

describe('страница задачи', () => {
  it('показывает задачу, отчёты и переход к предложению', async () => {
    renderTask({
      task: { title: 'Аренда зала' },
      report: { reports: [makeReportEntry({ id: 'r1', body: 'Зал забронирован' })] },
    });

    expect(await screen.findByRole('heading', { name: 'Аренда зала' })).toBeInTheDocument();
    expect(await screen.findByText('Зал забронирован')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'К предложению' })).toHaveAttribute(
      'href',
      '/proposals/p1',
    );
  });

  it('показывает остаток бюджета числом сервера и не считает его сам', async () => {
    // 10 000 − 2 500 = 7 500, но клиент обязан показать присланное.
    renderTask({ report: { budget: 10_000, spent: 2_500, remaining: 7_500 } });

    expect(await screen.findByText(/бюджет задачи 10\s000/)).toBeInTheDocument();
    expect(screen.getByText(/потрачено 2\s500/)).toBeInTheDocument();
    expect(screen.getByText(/остаток 7\s500/)).toBeInTheDocument();
  });

  it('порядок отчётов берётся из ответа, а не пересортировывается по меткам', async () => {
    renderTask({
      report: {
        reports: [
          makeReportEntry({ id: 'r2', body: 'Второй отчёт', up: 0, down: 9 }),
          makeReportEntry({ id: 'r1', body: 'Первый отчёт', up: 9, down: 0 }),
        ],
      },
    });

    await screen.findByText('Второй отчёт');
    const bodies = screen.getAllByText(/отчёт$/).map((node) => node.textContent);
    expect(bodies).toEqual(['Второй отчёт', 'Первый отчёт']);
  });

  it('комментарии показываются с ответом лидера одним уровнем', async () => {
    renderTask({
      report: {
        reports: [
          makeReportEntry({
            id: 'r1',
            comments: [
              makeReportComment({
                id: 'c1',
                body: 'А где фото?',
                reply: makeReportComment({
                  id: 'c1-reply',
                  authorName: 'Борис',
                  body: 'Фото в файле',
                  reply: null,
                }),
              }),
            ],
          }),
        ],
      },
    });

    expect(await screen.findByText('А где фото?')).toBeInTheDocument();
    expect(screen.getByText('Фото в файле')).toBeInTheDocument();
    // Метка лидера в ответе, а не слово «лидер» в шапке задачи.
    expect(screen.getByText('лидер', { selector: '.badge' })).toBeInTheDocument();
  });

  it('кнопки отчёта и закрытия видит только лидер', async () => {
    const { unmount } = renderTask({
      task: { leader: true, leaderId: 'u1', leaderName: 'Анна' },
      report: { canReport: true },
      closure: { leaderId: 'u1' },
    });

    expect(await screen.findByRole('heading', { name: 'Опубликовать отчёт' })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Запустить закрытие' })).toBeInTheDocument();
    unmount();

    renderTask({
      task: { leader: false, leaderId: 'u2', leaderName: 'Борис' },
      report: { canReport: false },
      closure: { leaderId: 'u2' },
    });

    expect(await screen.findByText(/лидер/, { selector: 'span > *' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Борис' })).toHaveAttribute(
      'href',
      '/members/u2',
    );
    expect(screen.queryByRole('heading', { name: 'Опубликовать отчёт' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Запустить закрытие' })).not.toBeInTheDocument();
    expect(
      await screen.findByText(/запуск закрытия доступен только лидеру/),
    ).toBeInTheDocument();
  });

  it('остальные члены комментируют отчёт, но не публикуют свой', async () => {
    const commentReport = vi.fn().mockResolvedValue([]);
    renderTask({
      report: { canReport: false, reports: [makeReportEntry({ id: 'r1' })] },
      api: { commentReport },
    });

    const form = (await screen.findByLabelText(/Комментировать отчёт/)).closest('form')!;
    await userEvent.type(within(form).getByPlaceholderText('Комментарий…'), 'Спасибо');
    await userEvent.click(within(form).getByRole('button', { name: 'Отправить' }));

    await waitFor(() => expect(commentReport).toHaveBeenCalledWith('r1', 'Спасибо'));
    expect(screen.queryByRole('heading', { name: 'Опубликовать отчёт' })).not.toBeInTheDocument();
  });

  it('пустой отчёт не отправляется', async () => {
    const publishReport = vi.fn();
    renderTask({
      task: { leader: true },
      report: { canReport: true },
      api: { publishReport },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Опубликовать' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Добавьте текст отчёта или файл');
    expect(publishReport).not.toHaveBeenCalled();
  });

  it('лидер публикует отчёт и видит подтверждение', async () => {
    const publishReport = vi.fn().mockResolvedValue({});
    renderTask({
      task: { leader: true },
      report: { canReport: true },
      api: { publishReport },
    });

    await userEvent.type(await screen.findByLabelText('Что сделано'), 'Купили материалы');
    await userEvent.click(screen.getByRole('button', { name: 'Опубликовать' }));

    await waitFor(() => expect(publishReport).toHaveBeenCalledWith('t1', expect.any(FormData)));
    expect(await screen.findByText('Отчёт опубликован.')).toBeInTheDocument();
  });

  it('трата больше остатка не уходит на сервер', async () => {
    const spend = vi.fn();
    renderTask({
      task: { leader: true },
      report: { canReport: true, remaining: 1_000 },
      api: { spend },
    });

    await userEvent.type(await screen.findByLabelText(/Сумма, ₽/), '9000');
    await userEvent.click(screen.getByRole('button', { name: 'Записать' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('не может превысить остаток');
    expect(spend).not.toHaveBeenCalled();
  });

  it('закрытая задача остаётся читаемой, но новых действий не принимает', async () => {
    renderTask({
      task: { stage: 'CLOSED', leader: true, decidedAt: '2026-11-10T10:00:00Z' },
      report: { canReport: false, reports: [makeReportEntry({ id: 'r1', body: 'Итог' })] },
      closure: { stage: 'CLOSED', open: false, status: 'Задача закрыта', reputationAwarded: 4 },
    });

    expect(await screen.findByText('Итог')).toBeInTheDocument();
    expect(screen.getByText('Закрыта')).toBeInTheDocument();
    expect(screen.queryByLabelText(/Комментировать отчёт/)).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Опубликовать отчёт' })).not.toBeInTheDocument();
    expect(await screen.findByText(/получил репутацию: 4/)).toBeInTheDocument();
  });

  it('задача без лидера ждёт кандидата и остаётся в работе', async () => {
    renderTask({
      task: { taskBudget: null, leaderId: null, leaderName: null },
      board: makeLegitimacyBoard({ proposalId: 'p1', taskId: 't1', leader: null }),
    });

    expect(await screen.findByText(/лидера нет — ждём кандидата/)).toBeInTheDocument();
    expect(screen.getByText(/В работе/)).toBeInTheDocument();
    expect(await screen.findByText(/Лидер ещё не выбран/)).toBeInTheDocument();
  });

  it('лидер в шапке и потративший в журнале показываются с фото (BR-WEB-12)', async () => {
    const avatar = vi.fn().mockResolvedValue(new Blob(['кадр'], { type: 'image/png' }));

    const { container } = renderTask({
      task: { leaderHasAvatar: true },
      report: { expenses: [makeExpense({ memberHasAvatar: true })] },
      api: { avatar },
    });

    // Лидер назван дважды: в шапке задачи и в журнале трат — оба раза с фото.
    await waitFor(() => expect(container.querySelectorAll('img.avatar-image')).toHaveLength(2));
    expect(avatar).toHaveBeenCalledOnce();
  });

  it('имена шапки задачи, отчётов и комментариев ведут в профиль (BR-WEB-13)', async () => {
    renderTask({
      task: { leaderId: 'u2', leaderName: 'Борис' },
      report: {
        reports: [
          makeReportEntry({
            id: 'r1',
            body: 'Зал забронирован',
            authorId: 'u3',
            authorName: 'Вера',
            comments: [
              makeReportComment({ id: 'c1', authorId: 'u4', authorName: 'Глеб' }),
            ],
          }),
        ],
      },
    });

    expect(await screen.findByRole('link', { name: 'Борис' })).toHaveAttribute(
      'href',
      '/members/u2',
    );
    expect(await screen.findByRole('link', { name: 'Вера' })).toHaveAttribute(
      'href',
      '/members/u3',
    );
    expect(await screen.findByRole('link', { name: 'Глеб' })).toHaveAttribute(
      'href',
      '/members/u4',
    );
  });
});
