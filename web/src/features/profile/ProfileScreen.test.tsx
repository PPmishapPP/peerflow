import { act, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import {
  makeDelegation,
  makeMyExecutingSubtask,
  makeMyLeaderTask,
  makeMyOpenVote,
  makeMyOverview,
  makeReputationEntry,
  testProfile,
} from '../../test/fakes';
import { ApiError } from '../../shared/api/client';
import { ProfileScreen } from './ProfileScreen';

/**
 * Профиль (`BR-REP-2`, `BR-LEGIT-3`, `BR-WEB-10`, `BR-WEB-11`, `BR-WEB-12`).
 *
 * <p>Экран читает один агрегат: профиль, репутация, передачи доверия, свои
 * голоса и задачи лидера приходят одним ответом. Поэтому тесты проверяют, что
 * блоки показывают присланные сервером стадии и сроки, а не считают их сами, —
 * и что правка профиля не превращает пустое состояние в ошибку.
 */
describe('профиль', () => {
  it('показывает имя, логин и репутацию', async () => {
    renderScreen(<ProfileScreen />, {
      api: { myOverview: vi.fn().mockResolvedValue(makeMyOverview({ reputation: 6 })) },
    });

    expect(await screen.findByText('6')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Анна' })).toBeInTheDocument();
    expect(screen.getByText('@anna')).toBeInTheDocument();
  });

  it('пустая передача доверия подписана, а не выглядит ошибкой', async () => {
    renderScreen(<ProfileScreen />, {
      api: { myOverview: vi.fn().mockResolvedValue(makeMyOverview({ delegations: [] })) },
    });

    expect(
      await screen.findByText(/доверие осталось у вас — вы голосуете своей долей сами/),
    ).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('передача доверия по задаче ведёт в задачу и называет её стадию', async () => {
    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(
          makeMyOverview({
            delegations: [makeDelegation({ taskId: 't7', title: 'Аренда зала', closureOpen: true })],
          }),
        ),
      },
    });

    const link = await screen.findByRole('link', { name: 'Аренда зала' });
    expect(link).toHaveAttribute('href', '/tasks/t7');
    // Стадия — ответ сервера (`BR-WEB-5`), а не вывод из дат.
    expect(screen.getByText('В работе')).toBeInTheDocument();
    expect(screen.getByText(/передано:/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Борис' })).toHaveAttribute(
      'href',
      '/members/u2',
    );
    expect(screen.getByText(/идёт голосование о закрытии/)).toBeInTheDocument();
    expect(screen.queryByText(/доверие осталось у вас/)).not.toBeInTheDocument();
  });

  it('передача доверия по предложению на обсуждении ведёт в предложение', async () => {
    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(
          makeMyOverview({
            delegations: [
              makeDelegation({
                taskId: null,
                proposalId: 'p7',
                title: 'Аренда зала',
                recipientId: null,
                recipientName: null,
                stage: 'Обсуждение',
              }),
            ],
          }),
        ),
      },
    });

    const link = await screen.findByRole('link', { name: 'Аренда зала' });
    expect(link).toHaveAttribute('href', '/proposals/p7');
    expect(screen.getByText('доверие у себя')).toBeInTheDocument();
  });

  it('ошибка сводки не стирает карточку профиля', async () => {
    renderScreen(<ProfileScreen />, {
      api: { myOverview: vi.fn().mockRejectedValue(new Error('сеть')) },
    });

    expect(await screen.findByText(/Не удалось загрузить сводку профиля/)).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Анна' })).toBeInTheDocument();
  });

  it('правка имени и описания уходит на сервер обрезанной', async () => {
    const user = userEvent.setup();
    const updateProfile = vi
      .fn()
      .mockResolvedValue({ ...testProfile, displayName: 'Анна Петрова' });

    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(makeMyOverview()),
        updateProfile,
      },
    });

    await user.click(
      await screen.findByRole('button', { name: 'Изменить имя и описание' }),
    );

    const name = screen.getByLabelText('Имя');
    await user.clear(name);
    await user.type(name, '  Анна Петрова  ');
    await user.type(screen.getByLabelText(/О себе/), 'Пишу о сообществе');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));

    await waitFor(() =>
      expect(updateProfile).toHaveBeenCalledWith({
        displayName: 'Анна Петрова',
        about: 'Пишу о сообществе',
      }),
    );
  });

  it('пустое имя не отправляется, а объясняет причину', async () => {
    const user = userEvent.setup();
    const updateProfile = vi.fn();

    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(makeMyOverview()),
        updateProfile,
      },
    });

    await user.click(
      await screen.findByRole('button', { name: 'Изменить имя и описание' }),
    );
    await user.clear(screen.getByLabelText('Имя'));
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));

    expect(
      await screen.findByText('Укажите имя — его видят другие члены сообщества.'),
    ).toBeInTheDocument();
    expect(updateProfile).not.toHaveBeenCalled();
  });

  it('отказ сервера называет причину и не стирает введённое', async () => {
    const user = userEvent.setup();
    const updateProfile = vi.fn().mockRejectedValue(new ApiError(409, 'Имя уже занято'));

    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(makeMyOverview()),
        updateProfile,
      },
    });

    await user.click(
      await screen.findByRole('button', { name: 'Изменить имя и описание' }),
    );
    const name = screen.getByLabelText('Имя');
    await user.clear(name);
    await user.type(name, 'Борис');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Имя уже занято');
    // Человек не должен набирать заново из-за одной неудачной попытки.
    expect(screen.getByLabelText('Имя')).toHaveValue('Борис');
  });

  it('новое фото уходит готовым кадром', async () => {
    const user = userEvent.setup();
    const uploadAvatar = vi
      .fn()
      .mockResolvedValue({ ...testProfile, hasAvatar: true, avatarPath: '/api/avatars/u1/r2.png' });

    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(makeMyOverview()),
        uploadAvatar,
      },
    });

    await user.click(await screen.findByRole('button', { name: 'Добавить фото' }));
    await user.upload(
      screen.getByLabelText('Новое фото'),
      new File(['photo'], 'me.png', { type: 'image/png' }),
    );

    const save = screen.getByRole('button', { name: 'Сохранить фото' });
    await waitFor(() => expect(save).toBeEnabled());
    await user.click(save);

    await waitFor(() => expect(uploadAvatar).toHaveBeenCalledTimes(1));
    const [file, fileName] = uploadAvatar.mock.calls[0] as [File, string];
    expect(file).toBeInstanceOf(File);
    expect(file.type).toBe('image/png');
    expect(fileName).toBe('avatar.png');
  });

  it('фото можно убрать из профиля', async () => {
    const user = userEvent.setup();
    const deleteAvatar = vi.fn().mockResolvedValue(testProfile);

    renderScreen(<ProfileScreen />, {
      profile: { ...testProfile, hasAvatar: true, avatarPath: '/api/avatars/u1/r1.png' },
      api: {
        myOverview: vi.fn().mockResolvedValue(makeMyOverview()),
        avatar: vi.fn().mockResolvedValue(new Blob(['face'], { type: 'image/png' })),
        deleteAvatar,
      },
    });

    await user.click(await screen.findByRole('button', { name: 'Сменить фото' }));
    await user.click(screen.getByRole('button', { name: 'Убрать фото' }));

    await waitFor(() => expect(deleteAvatar).toHaveBeenCalledTimes(1));
  });

  it('своё фото в шапке профиля показывается крупно', async () => {
    const { container } = renderScreen(<ProfileScreen />, {
      profile: { ...testProfile, hasAvatar: true, avatarPath: '/api/avatars/u1/r1.png' },
      api: {
        myOverview: vi.fn().mockResolvedValue(makeMyOverview()),
        avatar: vi.fn().mockResolvedValue(new Blob(['face'], { type: 'image/png' })),
      },
    });

    await screen.findByRole('heading', { name: 'Анна' });

    // `BR-WEB-12`: в шапке своего профиля лицо — главный объект, а не подпись.
    const big = container.querySelector('.avatar.avatar-lg');
    expect(big).not.toBeNull();
    expect(big?.querySelector('.avatar-image')).not.toBeNull();
  });

  it('свои голоса показывают выбор, счёт и срок решения', async () => {
    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(
          makeMyOverview({
            openVotes: [makeMyOpenVote({ proposalId: 'p3', title: 'Новый проектор' })],
          }),
        ),
      },
    });

    const link = await screen.findByRole('link', { name: 'Новый проектор' });
    expect(link).toHaveAttribute('href', '/proposals/p3');
    expect(screen.getByText(/ваш голос: за/)).toBeInTheDocument();
    expect(screen.getByText(/за 2, против 1/)).toBeInTheDocument();
    // Состояние и остаток срока пришли с сервера (`BR-WEB-5`).
    expect(screen.getByText(/Идёт обсуждение · через 2 д/)).toBeInTheDocument();
  });

  it('задачи лидера показывают легитимность и цену', async () => {
    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(
          makeMyOverview({
            leaderTasks: [
              makeMyLeaderTask({ taskId: 't4', title: 'Ремонт крыши', support: 5, taskBudget: 12000 }),
            ],
          }),
        ),
      },
    });

    const link = await screen.findByRole('link', { name: 'Ремонт крыши' });
    expect(link).toHaveAttribute('href', '/tasks/t4');
    expect(screen.getByText(/легитимность: 5/)).toBeInTheDocument();
    expect(screen.getByText(/12 000/)).toBeInTheDocument();
  });

  it('событие сервера заставляет перечитать сводку', async () => {
    const myOverview = vi
      .fn()
      .mockResolvedValueOnce(makeMyOverview({ reputation: 1 }))
      .mockResolvedValue(makeMyOverview({ reputation: 9 }));

    const { realtime } = renderScreen(<ProfileScreen />, { api: { myOverview } });

    expect(await screen.findByText('1')).toBeInTheDocument();

    // Событие не несёт данных: экран перезапрашивает своё и берёт расчёт сервера.
    act(() => realtime.emit({ type: 'VOTE_CHANGED', taskId: null, proposalId: 'p1', at: '' }));

    expect(await screen.findByText('9')).toBeInTheDocument();
  });

  it('пустые голоса и мандат подписаны, а не выглядят поломкой', async () => {
    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(
          makeMyOverview({ openVotes: [], leaderTasks: [], executingSubtasks: [] }),
        ),
      },
    });

    expect(
      await screen.findByText('Вы ещё не голосовали по предложениям, которые обсуждаются.'),
    ).toBeInTheDocument();
    expect(
      screen.getByText('Сейчас у вас нет действующего мандата лидера.'),
    ).toBeInTheDocument();
    expect(
      screen.getByText('Сейчас вы не исполняете ни одной подзадачи.'),
    ).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('подзадачи, где человек исполнитель, ведут в подзадачу и задачу (BR-SUB-11)', async () => {    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(
          makeMyOverview({
            executingSubtasks: [
              makeMyExecutingSubtask({ subtaskId: 's1', taskId: 't1', stage: 'На проверке' }),
              makeMyExecutingSubtask({
                subtaskId: 's2',
                taskId: 't2',
                title: 'Помочь с репетицией',
                taskTitle: 'Вторая задача',
                stage: 'В работе',
              }),
            ],
          }),
        ),
      },
    });

    // `stage` — подпись сервера, а не вычисленная дата (`BR-WEB-5`).
    expect(
      await screen.findByRole('heading', { name: 'Подзадачи, где я исполнитель' }),
    ).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Купить петли' })).toHaveAttribute(
      'href',
      '/tasks/t1/subtasks/s1',
    );
    expect(screen.getByRole('link', { name: 'Вторая задача' })).toHaveAttribute(
      'href',
      '/tasks/t2',
    );
    expect(screen.getByText('На проверке')).toBeInTheDocument();
  });

  it('витрина показывает записи, из которых сложилась репутация (BR-RECOG-4)', async () => {
    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(
          makeMyOverview({
            reputation: 5,
            reputationEntries: [
              makeReputationEntry({ id: 'rep1', points: 5, fromName: 'Борис' }),
            ],
          }),
        ),
      },
    });

    // Сумма — сводка записей, а запись называет работу и дающего.
    const work = await screen.findByRole('link', {
      name: 'Аренда помещения для лекции',
    });
    expect(work).toHaveAttribute('href', '/tasks/t1');
    expect(screen.getByText('+5')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Борис' })).toHaveAttribute(
      'href',
      '/members/u2',
    );
    expect(screen.getByText(/признание/)).toBeInTheDocument();
  });

  it('пустая витрина объясняется словами, а не выглядит ошибкой (BR-WEB-13)', async () => {
    renderScreen(<ProfileScreen />, {
      api: { myOverview: vi.fn().mockResolvedValue(makeMyOverview({ reputationEntries: [] })) },
    });

    expect(
      await screen.findByText(/Записей пока нет: репутация появляется/),
    ).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('запись о подзадаче ведёт в подзадачу через её задачу (BR-WEB-8)', async () => {
    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(
          makeMyOverview({
            reputationEntries: [
              makeReputationEntry({
                subject: {
                  kind: 'SUBTASK',
                  id: 's1',
                  title: 'Купить петли',
                  taskId: 't9',
                },
              }),
            ],
          }),
        ),
      },
    });

    expect(await screen.findByRole('link', { name: 'Купить петли' })).toHaveAttribute(
      'href',
      '/tasks/t9/subtasks/s1',
    );
  });

  it('остаток признания и норма приходят с сервера (BR-RECOG-2)', async () => {
    renderScreen(<ProfileScreen />, {
      api: {
        myOverview: vi.fn().mockResolvedValue(
          makeMyOverview({ recognition: { balance: 40, dailyNorm: 25, cap: 500 } }),
        ),
      },
    });

    expect(await screen.findByRole('heading', { name: 'Признание' })).toBeInTheDocument();
    expect(screen.getByText('40')).toBeInTheDocument();
    expect(screen.getByText(/за сутки возвращается 25, потолок 500/)).toBeInTheDocument();
  });
});
