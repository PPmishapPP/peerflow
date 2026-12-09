import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../test/render';
import { Root } from './App';
import { makeMemberProfile, makeMyOverview, makeProposal, makeSubtask, makeTask } from '../test/fakes';
import type { Profile } from '../shared/api/types';

/**
 * Переходы по состоянию сессии и адреса разделов (`BR-WEB-1`, `BR-WEB-4`,
 * `BR-WEB-8`): что видно до входа, до приёма и после него; что прямой адрес
 * раздела открывается, а `/` ведёт в «Задачи».
 */
describe('маршруты по состоянию сессии', () => {
  it('без токена любой внутренний адрес ведёт на вход', async () => {
    renderScreen(<Root />, { api: {}, token: null, route: '/proposals/42' });

    expect(await screen.findByLabelText('Логин')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: /Предложения/ })).not.toBeInTheDocument();
  });

  it('с действующим токеном корень ведёт в раздел «Задачи»', async () => {
    renderScreen(<Root />, {
      api: {
        tasks: vi.fn().mockResolvedValue([makeTask()]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
      },
    });

    expect(await screen.findByRole('heading', { name: 'Задачи' })).toBeInTheDocument();
    expect(screen.queryByLabelText('Логин')).not.toBeInTheDocument();
  });

  it('прямой адрес «Предложения» открывает свой раздел, а не «Задачи»', async () => {
    renderScreen(<Root />, {
      route: '/proposals',
      api: {
        tasks: vi.fn().mockResolvedValue([makeTask()]),
        proposals: vi.fn().mockResolvedValue([makeProposal()]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
      },
    });

    expect(await screen.findByRole('heading', { name: 'Предложения' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Задачи' })).not.toBeInTheDocument();
  });

  it('выход очищает токен и возвращает на вход', async () => {
    const { tokenStore } = renderScreen(<Root />, {
      api: {
        tasks: vi.fn().mockResolvedValue([]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
      },
    });

    await screen.findByRole('heading', { name: 'Задачи' });
    await userEvent.click(screen.getByRole('button', { name: 'Выйти' }));

    expect(tokenStore.read()).toBeNull();
    expect(await screen.findByLabelText('Логин')).toBeInTheDocument();
  });

  it('непринятого ведёт на заявку, а не в сообщество', async () => {
    const applicant: Profile = {
      id: 'u9',
      login: 'guest',
      displayName: 'Гость',
      about: null,
      avatarPath: null,
      hasAvatar: false,
      member: false,
      communityId: 'c1',
    };

    renderScreen(<Root />, {
      profile: applicant,
      api: { myJoinRequest: vi.fn().mockResolvedValue(null) },
    });

    expect(await screen.findByRole('heading', { name: 'Заявка в сообщество' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Задачи' })).not.toBeInTheDocument();
  });

  it('истёкший токен (профиль не читается) уводит на вход', async () => {
    renderScreen(<Root />, { api: {}, profile: null });

    expect(await screen.findByLabelText('Логин')).toBeInTheDocument();
  });

  it('нет связи: вход сохранён, есть повтор и выход (BR-WEB-4)', async () => {
    const { tokenStore } = renderScreen(<Root />, {
      api: { me: vi.fn().mockRejectedValue(new TypeError('Failed to fetch')) },
    });

    expect(await screen.findByText(/Нет связи с сервером/)).toBeInTheDocument();
    expect(tokenStore.read()).toBe('token');
    expect(screen.getByRole('button', { name: 'Повторить' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Выйти' }));

    expect(await screen.findByLabelText('Логин')).toBeInTheDocument();
    expect(tokenStore.read()).toBeNull();
  });

  it('прямой адрес чужого профиля открывает профиль, а не «не найдено»', async () => {
    renderScreen(<Root />, {
      api: {
        tasks: vi.fn().mockResolvedValue([]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
        memberOverview: vi.fn().mockResolvedValue(makeMemberProfile()),
      },
      route: '/members/u2',
    });

    expect(await screen.findByRole('heading', { name: 'Профиль члена' })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: 'Борис' })).toBeInTheDocument();
  });

  it('перезагрузка на адресе подзадачи открывает подзадачу (BR-WEB-8)', async () => {
    renderScreen(<Root />, {
      route: '/tasks/t1/subtasks/s1',
      api: {
        tasks: vi.fn().mockResolvedValue([]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
        subtask: vi.fn().mockResolvedValue({
          ...makeSubtask(),
          id: 's1',
          title: 'Купить петли',
        }),
        subtaskReport: vi.fn().mockResolvedValue({
          subtaskId: 's1',
          taskId: 't1',
          reports: [],
          canReport: false,
          frozen: false,
        }),
        members: vi.fn().mockResolvedValue([]),
      },
    });

    expect(await screen.findByRole('heading', { name: 'Купить петли' })).toBeInTheDocument();
    expect(screen.queryByText('Подзадача не найдена.')).not.toBeInTheDocument();
  });

  it('сводка профиля в шапке не мешает разделам', async () => {
    renderScreen(<Root />, {
      api: {
        tasks: vi.fn().mockResolvedValue([]),
        pendingJoinRequests: vi.fn().mockResolvedValue([]),
        myOverview: vi.fn().mockResolvedValue(makeMyOverview()),
      },
    });

    expect(await screen.findByRole('heading', { name: 'Задачи' })).toBeInTheDocument();
  });
});
