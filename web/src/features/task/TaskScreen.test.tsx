import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import {
  makeClosure,
  makeExpense,
  makeLegitimacyBoard,
  makeRecognitionSupply,
  makeReport,
  makeReportComment,
  makeReportEntry,
  makeStandingState,
  makeStandingTask,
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
      recognition: vi.fn().mockResolvedValue(makeRecognitionSupply()),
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

  it('работа без денег не показывает денежный блок и нулей (BR-WEB-15)', async () => {
    renderTask({
      task: { ceiling: null, taskBudget: null },
      report: { budget: null, remaining: null, spent: 0 },
    });

    expect(await screen.findByRole('heading', { name: 'Отчёты' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Бюджет' })).not.toBeInTheDocument();
    expect(screen.queryByText(/потолок/, { selector: '.badge' })).not.toBeInTheDocument();
    expect(screen.queryByText(/бюджет задачи/, { selector: '.badge' })).not.toBeInTheDocument();
  });

  it('постоянная работа с месячным бюджетом показывает остаток месяца (BR-BUDGET-13)', async () => {
    renderTask({
      task: makeStandingTask({
        standing: makeStandingState({ monthlyBudget: 50_000, monthRemaining: 30_000 }),
      }),
      report: { budget: 50_000, remaining: 30_000 },
    });

    expect(await screen.findByText(/50\s000.*в месяц/)).toBeInTheDocument();
    expect(screen.getByText(/остаток месяца 30\s000/)).toBeInTheDocument();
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
    // Нелидеру нечего объяснять: абзаца «вы не лидер» больше нет — запуск
    // закрытия просто не его действие.
    expect(
      screen.queryByText(/запуск закрытия доступен только лидеру/),
    ).not.toBeInTheDocument();
    expect(
      await screen.findByText(/Процедуру закрытия запускает лидер задачи/),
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
      report: { canReport: true, canSpend: true, remaining: 1_000 },
      api: { spend },
    });

    await userEvent.type(await screen.findByLabelText(/Сумма, ₽/), '9000');
    await userEvent.click(screen.getByRole('button', { name: 'Записать' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('не может превысить остаток');
    expect(spend).not.toHaveBeenCalled();
  });

  it('благодарность за задачу списывает остаток ответом сервера (BR-RECOG-3)', async () => {
    const giveRecognition = vi
      .fn()
      .mockResolvedValue(makeRecognitionSupply({ balance: 970 }));

    renderTask({
      task: { leaderName: 'Борис' },
      api: { giveRecognition },
    });

    await screen.findByRole('heading', { name: 'Поблагодарить' });
    // Кому уйдёт признание — словами, но получателя выбирает сервер.
    expect(screen.getByText(/Признание уйдёт: лидеру задачи Борис/)).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Поблагодарить' }));

    await waitFor(() =>
      expect(giveRecognition).toHaveBeenCalledWith({
        subjectKind: 'TASK',
        subjectId: 't1',
        points: 5,
      }),
    );
    expect(await screen.findByText(/остаток 970 из 1000/)).toBeInTheDocument();
  });

  it('закрытая задача остаётся читаемой, но новых действий не принимает', async () => {
    renderTask({
      // Закрытие завершает мандат (`BR-LIFE-9`), поэтому `leaderName` в ответе
      // сервера уже `null`: шапка не называет лидера закрытой задачи.
      task: {
        stage: 'CLOSED',
        leaderId: null,
        leaderName: null,
        leader: true,
        decidedAt: '2026-11-10T10:00:00Z',
      },
      report: { canReport: false, reports: [makeReportEntry({ id: 'r1', body: 'Итог' })] },
      closure: { stage: 'CLOSED', open: false, status: 'Задача закрыта' },
    });

    expect(await screen.findByText('Итог')).toBeInTheDocument();
    expect(screen.getByText('Закрыта')).toBeInTheDocument();
    expect(screen.queryByLabelText(/Комментировать отчёт/)).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Опубликовать отчёт' })).not.toBeInTheDocument();
    expect(screen.queryByText(/репутацию/)).not.toBeInTheDocument();
    // Выдвижение и передача доверия — действия в работе, в закрытой задаче их
    // нет (`BR-TASK-5`).
    expect(screen.queryByRole('heading', { name: 'Легитимность' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Выдвинуться' })).not.toBeInTheDocument();
    // Бюджета у закрытой задачи уже нет: число читалось бы как действующее.
    expect(screen.queryByRole('heading', { name: 'Бюджет' })).not.toBeInTheDocument();
    // Шапка не приглашает ждать лидера: работа закончена (`BR-TASK-7`).
    expect(screen.getByText('работа закрыта')).toBeInTheDocument();
    expect(screen.queryByText(/ждём кандидата/)).not.toBeInTheDocument();
    // Поблагодарить за закрытую задачу можно — это и есть путь репутации
    // (`BR-RECOG-3`).
    expect(await screen.findByRole('heading', { name: 'Поблагодарить' })).toBeInTheDocument();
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

  it('имена шапки задачи, отчётов и комментариев ведут в профиль (BR-WEB-13)', async () => {    renderTask({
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

  /**
   * `BR-TASK-3`, `BR-WORK-2` – `BR-WORK-6`, `BR-VOTE-17`: у постоянной работы
   * вместо состояния закрытия — ставка, срок, подписчики, своя доля, недобор,
   * подтверждение и претензия. Кнопки закрытия у неё нет вовсе.
   */
  it('постоянная работа показывает ставку, срок и подписки вместо закрытия', async () => {
    renderTask({
      task: makeStandingTask({
        title: 'Бухгалтерия',
        standing: makeStandingState({
          rate: 100,
          termEnd: '2026-12-20T00:00:00Z',
          subscribers: 2,
          covered: 100,
          shortfall: 0,
          myShare: 50,
        }),
      }),
      report: { canReport: false },
    });

    expect(await screen.findByRole('heading', { name: 'Бухгалтерия' })).toBeInTheDocument();
    const section = (await screen.findByRole('heading', { name: 'Постоянная работа' }))
      .closest('section')!;
    expect(within(section).getByText(/100.*в сутки/)).toBeInTheDocument();
    expect(within(section).getByText(/до 20\.12\.2026/)).toBeInTheDocument();
    expect(within(section).getByText(/2 подписчика/)).toBeInTheDocument();
    expect(within(section).getByText(/моя доля/)).toBeInTheDocument();
    expect(within(section).getByText('ставка покрыта')).toBeInTheDocument();

    // Состояния закрытия у постоянной работы нет (`BR-WORK-7`).
    expect(screen.queryByRole('heading', { name: 'Закрытие задачи' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Запустить закрытие' })).not.toBeInTheDocument();
  });

  it('недобор постоянной работы объяснён, а не выглядит ошибкой', async () => {
    renderTask({
      task: makeStandingTask({
        standing: makeStandingState({ subscribers: 1, covered: 40, shortfall: 60 }),
      }),
    });

    expect(await screen.findByText(/недобор/)).toBeInTheDocument();
    expect(screen.getByText(/Работа от этого не останавливается/)).toBeInTheDocument();
  });

  it('держатель подтверждает продолжение и видит результат', async () => {
    const confirmStandingTask = vi
      .fn()
      .mockResolvedValue(makeStandingTask());

    renderTask({
      task: makeStandingTask({
        standing: makeStandingState({ holder: true, canConfirm: true, periodConfirmedAt: null }),
      }),
      api: { confirmStandingTask },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Подтвердить продолжение' }));

    await waitFor(() => expect(confirmStandingTask).toHaveBeenCalledWith('t1'));
  });

  it('не держатель не видит кнопки подтверждения', async () => {
    renderTask({
      task: makeStandingTask({
        standing: makeStandingState({ holder: false, canConfirm: false, periodConfirmedAt: null }),
      }),
    });

    await screen.findByRole('heading', { name: 'Постоянная работа' });
    expect(
      screen.queryByRole('button', { name: 'Подтвердить продолжение' }),
    ).not.toBeInTheDocument();
  });

  it('неподписанный член подписывается, а подписанный может отписаться (BR-WORK-3)', async () => {
    const subscribeToTask = vi.fn().mockResolvedValue(makeStandingTask());

    renderTask({
      task: makeStandingTask({
        standing: makeStandingState({
          subscribed: false,
          canSubscribe: true,
          myShare: null,
          subscribers: 1,
          covered: 50,
          shortfall: 50,
        }),
      }),
      api: { subscribeToTask },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Подписаться' }));
    await waitFor(() => expect(subscribeToTask).toHaveBeenCalledWith('t1'));
  });

  it('держателю подписка недоступна — на свою работу не подписываются', async () => {
    renderTask({
      task: makeStandingTask({
        standing: makeStandingState({
          holder: true,
          subscribed: false,
          canSubscribe: false,
          myShare: null,
        }),
      }),
    });

    await screen.findByRole('heading', { name: 'Постоянная работа' });
    expect(screen.queryByRole('button', { name: 'Подписаться' })).not.toBeInTheDocument();
    expect(screen.getByText(/на свою работу подписаться нельзя/)).toBeInTheDocument();
  });

  it('претензия открывает голосование «продолжать / прекратить» (BR-VOTE-17)', async () => {
    const voteOnComplaint = vi.fn().mockResolvedValue(makeStandingTask());

    renderTask({
      task: makeStandingTask({
        standing: makeStandingState({
          complaintOpen: true,
          complaintStatus: 'идёт разбор',
          complaintDeadline: '2026-11-07T10:00:00Z',
          canComplain: false,
        }),
      }),
      api: { voteOnComplaint },
    });

    expect(await screen.findByRole('heading', { name: 'Разбор претензии' })).toBeInTheDocument();
    expect(screen.getByText('идёт разбор')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Прекратить' }));
    await waitFor(() => expect(voteOnComplaint).toHaveBeenCalledWith('t1', true));

    await userEvent.click(screen.getByRole('button', { name: 'Продолжать' }));
    await waitFor(() => expect(voteOnComplaint).toHaveBeenCalledWith('t1', false));
  });

  it('член подаёт претензию к постоянной работе', async () => {
    const complainAboutTask = vi.fn().mockResolvedValue(makeStandingTask());

    renderTask({
      task: makeStandingTask({
        standing: makeStandingState({ complaintOpen: false, canComplain: true }),
      }),
      api: { complainAboutTask },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Подать претензию' }));
    await waitFor(() => expect(complainAboutTask).toHaveBeenCalledWith('t1'));
  });

  it('законченная постоянная работа показывает причину окончания (BR-TASK-7)', async () => {
    renderTask({
      task: makeStandingTask({ stage: 'CLOSED', endReason: 'TERM_EXPIRED' }),
      report: { canReport: false },
    });

    expect(await screen.findByText('срок истёк')).toBeInTheDocument();
    // Действий в законченной работе нет.
    expect(screen.queryByRole('button', { name: 'Подписаться' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Подать претензию' })).not.toBeInTheDocument();
  });
});
