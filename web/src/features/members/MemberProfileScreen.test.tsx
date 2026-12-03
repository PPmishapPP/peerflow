import { screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeDelegation, makeMemberProfile, makeMemberSummary, makeMemberVote, makeReputationEntry } from '../../test/fakes';
import { MemberProfileScreen } from './MemberProfileScreen';

/**
 * Чужой профиль (`BR-JOIN-9`, `BR-VOTE-16`, `BR-LEGIT-8`, `BR-WEB-13`).
 *
 * <p>Проверяется, что блоки рисуются по присланным значениям: стадии, состояние
 * голосования и признак закрытия — подписи сервера, и клиент не выводит их из
 * дат (`BR-WEB-5`). Пустые блоки объясняются словами, а не пустотой.
 */
describe('профиль члена', () => {
  it('показывает карточку, репутацию, голоса и доверие из одного ответа', async () => {
    const api = {
      memberOverview: vi.fn().mockResolvedValue(
        makeMemberProfile({
          member: {
            id: 'u2',
            displayName: 'Борис',
            about: 'Делаю мебель',
            avatarPath: null,
            hasAvatar: false,
            joinedAt: '2026-10-01T10:00:00Z',
            reputation: 7,
          },
          reputation: 7,
          votes: [
            makeMemberVote({
              proposalId: 'p1',
              title: 'Аренда помещения',
              stage: 'Принято',
              inFavor: true,
              votesFor: 3,
              votesAgainst: 0,
              votingStatus: 'сообщество решило: делаем',
              taskId: 't1',
            }),
          ],
          delegations: [
            makeDelegation({
              taskId: null,
              proposalId: 'p1',
              title: 'Аренда помещения',
              recipientId: 'u1',
              recipientName: 'Анна',
              stage: 'На обсуждении',
            }),
          ],
        }),
      ),
    };

    renderScreen(<MemberProfileScreen />, {
      api,
      route: '/members/u2',
      path: '/members/:userId',
    });

    expect(await screen.findByRole('heading', { name: 'Борис' })).toBeInTheDocument();
    expect(screen.getByText('Делаю мебель')).toBeInTheDocument();
    expect(screen.getByText('7')).toBeInTheDocument();

    // Стадия и состояние голосования показаны как присланы (`BR-WEB-5`).
    expect(screen.getByText('Принято')).toBeInTheDocument();
    expect(screen.getByText(/сообщество решило: делаем/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Открыть задачу' })).toHaveAttribute(
      'href',
      '/tasks/t1',
    );

    expect(screen.getByText('На обсуждении')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Анна' })).toHaveAttribute(
      'href',
      '/members/u1',
    );
    expect(api.memberOverview).toHaveBeenCalledWith('u2');
  });

  it('показывает дату регистрации отдельно от даты вступления (BR-JOIN-9)', async () => {
    renderScreen(<MemberProfileScreen />, {
      api: {
        memberOverview: vi.fn().mockResolvedValue(
          makeMemberProfile({
            // Время без `Z` — местное: подпись даты не должна зависеть от
            // часового пояса машины, на которой гоняют тесты.
            member: makeMemberSummary({
              joinedAt: '2026-10-01T10:00:00',
            }),
            // Регистрация раньше вступления: даты не должны путаться.
            registeredAt: '2026-09-12T10:00:00',
          }),
        ),
      },
      route: '/members/u2',
      path: '/members/:userId',
    });

    expect(await screen.findByText(/В сообществе с 01\.10\.2026/)).toBeInTheDocument();
    expect(screen.getByText(/Аккаунт зарегистрирован 12\.09\.2026/)).toBeInTheDocument();
  });

  it('пустые блоки объясняются, а не выглядят поломкой', async () => {
    renderScreen(<MemberProfileScreen />, {
      api: { memberOverview: vi.fn().mockResolvedValue(makeMemberProfile()) },
      route: '/members/u2',
      path: '/members/:userId',
    });

    expect(
      await screen.findByText(/ещё не голосовал по предложениям сообщества/),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Нет активных предложений и задач/),
    ).toBeInTheDocument();
    // Репутация без начислений — ноль, а не пустое место.
    expect(screen.getAllByText('0').length).toBeGreaterThan(0);
  });

  it('доверие у себя подписано словами, а не пустым получателем', async () => {
    renderScreen(<MemberProfileScreen />, {
      api: {
        memberOverview: vi.fn().mockResolvedValue(
          makeMemberProfile({
            delegations: [
              makeDelegation({
                recipientId: null,
                recipientName: null,
                stage: 'В работе',
              }),
            ],
          }),
        ),
      },
      route: '/members/u2',
      path: '/members/:userId',
    });

    expect(await screen.findByText('доверие у себя')).toBeInTheDocument();
  });

  it('стадия не выводится из дат: чужая подпись сервера показывается как есть', async () => {
    renderScreen(<MemberProfileScreen />, {
      api: {
        memberOverview: vi.fn().mockResolvedValue(
          makeMemberProfile({
            delegations: [
              makeDelegation({
                stage: 'Необычная стадия',
                closureOpen: true,
              }),
            ],
          }),
        ),
      },
      route: '/members/u2',
      path: '/members/:userId',
    });

    expect(await screen.findByText('Необычная стадия')).toBeInTheDocument();
    expect(screen.getByText(/идёт голосование о закрытии/)).toBeInTheDocument();
  });

  it('ошибка профиля объясняется: человек мог выйти из сообщества', async () => {
    renderScreen(<MemberProfileScreen />, {
      api: { memberOverview: vi.fn().mockRejectedValue(new Error('404')) },
      route: '/members/u2',
      path: '/members/:userId',
    });

    expect(
      await screen.findByText(/Возможно, человек больше не в сообществе/),
    ).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'К списку' })).toHaveAttribute(
      'href',
      '/members',
    );
  });

  it('витрина чужого профиля называет дающего и работу (BR-RECOG-4)', async () => {
    renderScreen(<MemberProfileScreen />, {
      api: {
        memberOverview: vi.fn().mockResolvedValue(
          makeMemberProfile({
            reputation: 8,
            reputationEntries: [
              makeReputationEntry({
                id: 'rep2',
                fromName: 'Анна',
                fromId: 'u1',
                points: 8,
                reason: 'закрытие задачи',
                subject: { kind: 'TASK', id: 't3', title: 'Ремонт крыши', taskId: null },
              }),
            ],
          }),
        ),
      },
      route: '/members/u2',
      path: '/members/:userId',
    });

    expect(await screen.findByRole('link', { name: 'Ремонт крыши' })).toHaveAttribute(
      'href',
      '/tasks/t3',
    );
    expect(screen.getByText('+8')).toBeInTheDocument();
    // Основание — подпись сервера: историческую запись не выдаём за признание.
    expect(screen.getByText(/закрытие задачи/)).toBeInTheDocument();
  });
});
