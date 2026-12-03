import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { ApiError } from '../../shared/api/client';
import { makeRecognitionSupply, makeReportEntry, makeSubtask, makeSubtaskReport } from '../../test/fakes';
import { SubtaskScreen } from './SubtaskScreen';

/**
 * Страница подзадачи (`BR-WEB-3`, `BR-SUB-4`, `BR-SUB-5`, `BR-SUB-6`,
 * `BR-SUB-9`): отчёты с метками и файлами, кнопка исполнителя, кнопки стадии
 * — только те, что разрешил сервер, и режим чтения в закрытой задаче.
 */
function renderSubtask({
  subtask = makeSubtask(),
  report = makeSubtaskReport(),
  api = {},
}: {
  subtask?: Parameters<typeof makeSubtask>[0];
  report?: Parameters<typeof makeSubtaskReport>[0];
  api?: Record<string, unknown>;
} = {}) {
  return renderScreen(<SubtaskScreen />, {
    route: '/tasks/t1/subtasks/s1',
    path: '/tasks/:taskId/subtasks/:subtaskId',
    api: {
      subtask: vi.fn().mockResolvedValue(makeSubtask({ id: 's1', taskId: 't1', ...subtask })),
      subtaskReport: vi
        .fn()
        .mockResolvedValue(makeSubtaskReport({ subtaskId: 's1', taskId: 't1', ...report })),
      members: vi.fn().mockResolvedValue([]),
      recognition: vi.fn().mockResolvedValue(makeRecognitionSupply()),
      ...api,
    },
  });
}

describe('страница подзадачи', () => {
  it('показывает заголовок, стадию и переход к задаче', async () => {
    renderSubtask({ subtask: { title: 'Купить петли', stageLabel: 'На проверке' } });

    expect(await screen.findByRole('heading', { name: 'Купить петли' })).toBeInTheDocument();
    expect(screen.getByText('На проверке')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /К задаче/ })).toHaveAttribute('href', '/tasks/t1');
  });

  it('у подзадачи нет своего бюджета — траты живут на странице задачи (BR-SUB-6)', async () => {
    renderSubtask();

    expect(await screen.findByRole('heading', { name: 'Бюджет' })).toBeInTheDocument();
    expect(
      screen.getByText(/У подзадачи нет своего бюджета/),
    ).toBeInTheDocument();
    // Формы траты на странице подзадачи нет вовсе.
    expect(screen.queryByLabelText(/Сумма, ₽/)).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Бюджет и закрытие задачи/ })).toHaveAttribute(
      'href',
      '/tasks/t1',
    );
  });

  it('исполнитель видит заявление готовности, а не подтверждение (BR-SUB-5)', async () => {
    renderSubtask({ subtask: { canClaim: true, stage: 'IN_WORK' } });

    expect(
      await screen.findByRole('button', { name: 'Заявить готовность' }),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Подтвердить закрытие' })).not.toBeInTheDocument();
  });

  it('лидер видит подтверждение закрытия и возврат в работу', async () => {
    renderSubtask({ subtask: { canConfirm: true, canReturn: true, stage: 'ON_REVIEW' } });

    expect(
      await screen.findByRole('button', { name: 'Подтвердить закрытие' }),
    ).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Вернуть в работу' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Заявить готовность' })).not.toBeInTheDocument();
  });

  it('кнопки стадии не показываются, когда сервер их не разрешил', async () => {
    renderSubtask({
      subtask: { canClaim: false, canConfirm: false, canReturn: false, stage: 'CLOSED' },
    });

    await screen.findByRole('heading', { name: 'Купить петли' });
    expect(screen.queryByRole('button', { name: 'Заявить готовность' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Подтвердить закрытие' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Вернуть в работу' })).not.toBeInTheDocument();
  });

  it('заявка уходит на сервер и обновляет карточку', async () => {
    const claimSubtask = vi
      .fn()
      .mockResolvedValue(makeSubtask({ id: 's1', stage: 'ON_REVIEW', canConfirm: true }));
    renderSubtask({
      subtask: { canClaim: true, stage: 'IN_WORK' },
      api: { claimSubtask },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Заявить готовность' }));

    await waitFor(() => expect(claimSubtask).toHaveBeenCalledWith('t1', 's1'));
  });

  it('отказ сервера на действие показывается текстом', async () => {
    const claimSubtask = vi
      .fn()
      .mockRejectedValue(
        new ApiError(409, 'заявить готовность можно только у подзадачи в работе'),
      );
    renderSubtask({
      subtask: { canClaim: true, stage: 'IN_WORK' },
      api: { claimSubtask },
    });

    await userEvent.click(await screen.findByRole('button', { name: 'Заявить готовность' }));

    expect(
      await screen.findByText('заявить готовность можно только у подзадачи в работе'),
    ).toBeInTheDocument();
  });

  it('лидер назначает исполнителя из членов сообщества (BR-SUB-2)', async () => {
    const assignSubtaskExecutor = vi.fn().mockResolvedValue(makeSubtask({ id: 's1' }));
    renderSubtask({
      subtask: {
        canAssignExecutor: true,
        executorId: 'u2',
        executorName: 'Борис',
        executorAssigned: true,
      },
      api: {
        assignSubtaskExecutor,
        members: vi.fn().mockResolvedValue([
          {
            id: 'u2',
            displayName: 'Борис',
            about: null,
            avatarPath: null,
            hasAvatar: false,
            joinedAt: '2026-01-01T00:00:00Z',
            reputation: 2,
          },
          {
            id: 'u3',
            displayName: 'Вера',
            about: null,
            avatarPath: null,
            hasAvatar: false,
            joinedAt: '2026-01-01T00:00:00Z',
            reputation: 1,
          },
        ]),
      },
    });

    const select = await screen.findByLabelText('Кто исполняет');
    // Пустое назначение подписано словами: это «исполняет лидер», а не «никто»
    // (`BR-SUB-3`).
    expect(
      within(select).getByRole('option', { name: /Без назначения — исполняет лидер задачи/ }),
    ).toBeInTheDocument();
    // Состав сообщества приходит отдельным запросом — ждём его.
    await within(select).findByRole('option', { name: 'Вера' });

    await userEvent.selectOptions(select, 'u3');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => expect(assignSubtaskExecutor).toHaveBeenCalledWith('t1', 's1', 'u3'));
  });

  it('не лидер не видит формы назначения исполнителя', async () => {
    renderSubtask({ subtask: { canAssignExecutor: false } });

    await screen.findByRole('heading', { name: 'Купить петли' });
    expect(screen.queryByLabelText('Кто исполняет')).not.toBeInTheDocument();
  });

  it('пустое назначение снимает исполнителя и означает «исполняет лидер»', async () => {
    const assignSubtaskExecutor = vi.fn().mockResolvedValue(makeSubtask({ id: 's1' }));
    renderSubtask({
      subtask: {
        canAssignExecutor: true,
        executorId: 'u3',
        executorName: 'Вера',
        executorAssigned: true,
      },
      api: {
        assignSubtaskExecutor,
        members: vi.fn().mockResolvedValue([
          {
            id: 'u3',
            displayName: 'Вера',
            about: null,
            avatarPath: null,
            hasAvatar: false,
            joinedAt: '2026-01-01T00:00:00Z',
            reputation: 1,
          },
        ]),
      },
    });

    await userEvent.selectOptions(await screen.findByLabelText('Кто исполняет'), '');
    await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => expect(assignSubtaskExecutor).toHaveBeenCalledWith('t1', 's1', null));
  });

  it('отчёты показываются в присланном порядке и с метками', async () => {
    renderSubtask({
      report: {
        reports: [
          makeReportEntry({ id: 'r2', body: 'Второй отчёт', authorRole: 'EXECUTOR' }),
          makeReportEntry({ id: 'r1', body: 'Первый отчёт', authorRole: 'LEADER' }),
        ],
      },
    });

    await screen.findByText('Второй отчёт');
    const bodies = screen.getAllByText(/отчёт$/).map((node) => node.textContent);
    expect(bodies).toEqual(['Второй отчёт', 'Первый отчёт']);
    // Отчёт исполнителя отличим от отчёта лидера без пересчёта мандата
    // (`BR-SUB-4`).
    expect(screen.getByText('исполнитель')).toBeInTheDocument();
  });

  it('исполнитель публикует отчёт по признаку сервера (BR-SUB-4)', async () => {
    const publishSubtaskReport = vi.fn().mockResolvedValue({});
    renderSubtask({
      report: { canReport: true },
      api: { publishSubtaskReport },
    });

    await userEvent.type(await screen.findByLabelText('Что сделано'), 'Петли куплены');
    await userEvent.click(screen.getByRole('button', { name: 'Опубликовать' }));

    await waitFor(() =>
      expect(publishSubtaskReport).toHaveBeenCalledWith('t1', 's1', expect.any(FormData)),
    );
    expect(await screen.findByText('Отчёт опубликован.')).toBeInTheDocument();
  });

  it('посторонний не видит формы отчёта', async () => {
    renderSubtask({ report: { canReport: false } });

    await screen.findByRole('heading', { name: 'Купить петли' });
    expect(screen.queryByRole('heading', { name: 'Опубликовать отчёт' })).not.toBeInTheDocument();
  });

  it('в замороженной ветке отчёты только читаются (BR-SUB-9)', async () => {
    renderSubtask({
      report: {
        frozen: true,
        canReport: false,
        reports: [makeReportEntry({ id: 'r1', body: 'Итог', canMark: false })],
      },
    });

    expect(await screen.findByText('Итог')).toBeInTheDocument();
    expect(screen.getByText(/ветка только для чтения/)).toBeInTheDocument();
    // Метки и комментарии в замороженной ветке недоступны.
    for (const mark of screen.getAllByRole('button', { name: /по делу/i })) {
      expect(mark).toBeDisabled();
    }
    expect(screen.queryByLabelText(/Комментировать отчёт/)).not.toBeInTheDocument();
  });

  it('ответ ведущего подписан словом «ведущий», а не «лидер» (BR-DISC-8)', async () => {
    renderSubtask({
      report: {
        reports: [
          makeReportEntry({
            id: 'r1',
            comments: [
              {
                id: 'c1',
                authorId: 'u4',
                authorName: 'Глеб',
                authorHasAvatar: false,
                body: 'А где чек?',
                createdAt: '2026-11-05T10:00:00Z',
                up: 0,
                down: 0,
                relevance: 0,
                waitingForReview: false,
                myMark: null,
                canMark: true,
                reply: {
                  id: 'c1-reply',
                  authorId: 'u2',
                  authorName: 'Борис',
                  authorHasAvatar: false,
                  body: 'Чек во вложении',
                  createdAt: '2026-11-05T11:00:00Z',
                  up: 0,
                  down: 0,
                  relevance: 0,
                  waitingForReview: false,
                  myMark: null,
                  canMark: true,
                  reply: null,
                },
              },
            ],
          }),
        ],
      },
    });

    expect(await screen.findByText('А где чек?')).toBeInTheDocument();
    expect(screen.getByText('ведущий', { selector: '.badge' })).toBeInTheDocument();
  });

  it('ошибка загрузки не оставляет пустой экран', async () => {
    renderScreen(<SubtaskScreen />, {
      route: '/tasks/t1/subtasks/s1',
      path: '/tasks/:taskId/subtasks/:subtaskId',
      api: { subtask: vi.fn().mockRejectedValue(new Error('сеть')) },
    });

    expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось открыть подзадачу');
  });

  it('благодарность за подзадачу уходит без получателя в теле (BR-RECOG-3)', async () => {
    const user = userEvent.setup();
    const giveRecognition = vi
      .fn()
      .mockResolvedValue(makeRecognitionSupply({ balance: 95 }));

    renderSubtask({
      subtask: { stage: 'CLOSED', stageLabel: 'Закрыта', executorName: 'Борис' },
      api: { giveRecognition },
    });

    await screen.findByRole('heading', { name: 'Поблагодарить' });
    // Остаток и норма — числа сервера (`BR-RECOG-2`).
    expect(await screen.findByText(/остаток 1000 из 1000/)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Поблагодарить' }));

    await waitFor(() =>
      expect(giveRecognition).toHaveBeenCalledWith({
        subjectKind: 'SUBTASK',
        subjectId: 's1',
        points: 5,
      }),
    );
    expect(await screen.findByText(/Спасибо передано/)).toBeInTheDocument();
    // Новый остаток — ответ сервера, а не вычитание на клиенте.
    expect(await screen.findByText(/остаток 95 из 1000/)).toBeInTheDocument();
  });

  it('нехватка признания показывается человеку причиной сервера (BR-RECOG-3)', async () => {
    const user = userEvent.setup();
    const giveRecognition = vi
      .fn()
      .mockRejectedValue(new ApiError(409, 'не хватает признания: остаток 3, нужно 5'));

    renderSubtask({ api: { giveRecognition } });

    await screen.findByRole('heading', { name: 'Поблагодарить' });
    await user.click(screen.getByRole('button', { name: 'Поблагодарить' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('не хватает признания');
  });

  it('пустое число не уходит на сервер', async () => {
    const user = userEvent.setup();
    const giveRecognition = vi.fn();

    renderSubtask({ api: { giveRecognition } });

    await screen.findByRole('heading', { name: 'Поблагодарить' });
    await user.clear(screen.getByLabelText('Сколько единиц'));
    await user.click(screen.getByRole('button', { name: 'Поблагодарить' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'целым числом больше нуля',
    );
    expect(giveRecognition).not.toHaveBeenCalled();
  });
});
