import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeMemberSummary } from '../../test/fakes';
import { formatDate } from '../../shared/format';
import { MembersScreen } from './MembersScreen';

/**
 * Раздел «Члены» (`BR-JOIN-8`, `BR-JOIN-9`, `BR-WEB-13`, `BR-WEB-14`).
 *
 * <p>Проверяется то, что видит человек: строка с фото, именем, описанием, датой
 * вступления со стажем и репутацией, порядок из выбора, сохранение выбора и
 * понятное объяснение пустого списка. Значения (репутация, дата вступления)
 * приходят с сервера по `BR-WEB-5`; тест проверяет, что клиент их не
 * пересчитывает, а только упорядочивает.
 */
describe('раздел «Члены»', () => {
  const anna = makeMemberSummary({
    id: 'u1',
    displayName: 'Анна',
    about: null,
    joinedAt: '2026-11-01T10:00:00Z',
    reputation: 2,
  });
  const boris = makeMemberSummary({
    id: 'u2',
    displayName: 'Борис',
    about: 'Делаю мебель',
    joinedAt: '2026-10-01T10:00:00Z',
    reputation: 9,
  });
  const vera = makeMemberSummary({
    id: 'u3',
    displayName: 'Вера',
    about: 'Учу детей',
    joinedAt: '2026-11-15T10:00:00Z',
    reputation: 5,
  });

  it('показывает строку с фото, именем, описанием и репутацией', async () => {
    renderScreen(<MembersScreen />, {
      api: { members: vi.fn().mockResolvedValue([boris]) },
    });

    const link = await screen.findByRole('link', { name: /Борис/ });
    expect(within(link).getByText('Борис')).toBeInTheDocument();
    expect(within(link).getByText('Делаю мебель')).toBeInTheDocument();
    // Репутация — значение сервера (`BR-WEB-5`).
    expect(within(link).getByTitle('репутация')).toHaveTextContent('9');
    expect(link).toHaveAttribute('href', '/members/u2');
  });

  it('показывает дату вступления и стаж — то, по чему идёт порядок по дате', async () => {
    renderScreen(<MembersScreen />, {
      api: { members: vi.fn().mockResolvedValue([boris]) },
    });

    const link = await screen.findByRole('link', { name: /Борис/ });
    const facts = link.querySelector('.member-row-joined');
    expect(facts).not.toBeNull();
    // Дата — та же, что прислал сервер, без пересчёта (`BR-WEB-5`). Ожидаемое
    // значение берётся из общего формата: сам формат проверен отдельно, а здесь
    // важно, что строка показывает именно дату вступления.
    expect(facts).toHaveTextContent(formatDate(boris.joinedAt));
    // Стаж — подпись к той же дате (`BR-JOIN-8`), а не пустое место.
    expect(facts?.textContent).toMatch(/в сообществе с .*·/);
  });

  it('только что вступивший видит стаж, а не пустое место', async () => {
    const fresh = makeMemberSummary({
      id: 'u4',
      displayName: 'Глеб',
      joinedAt: new Date().toISOString(),
    });

    renderScreen(<MembersScreen />, {
      api: { members: vi.fn().mockResolvedValue([fresh]) },
    });

    expect(await screen.findByText(/меньше дня/)).toBeInTheDocument();
  });

  it('пустое описание не оставляет строку с заглушкой', async () => {
    renderScreen(<MembersScreen />, {
      api: { members: vi.fn().mockResolvedValue([anna]) },
    });

    const link = await screen.findByRole('link', { name: /Анна/ });
    expect(within(link).getByText('Анна')).toBeInTheDocument();
    expect(link).not.toHaveTextContent('Рассказ о себе не заполнен.');
  });

  it('пустой список объясняется текстом, а не пустым экраном', async () => {
    renderScreen(<MembersScreen />, {
      api: { members: vi.fn().mockResolvedValue([]) },
    });

    expect(
      await screen.findByText(/В сообществе пока нет действующих членов/),
    ).toBeInTheDocument();
    expect(screen.queryByRole('list')).not.toBeInTheDocument();
  });

  it('ошибка загрузки объясняется и повторяется кнопкой', async () => {
    const members = vi.fn().mockRejectedValue(new Error('нет связи'));
    renderScreen(<MembersScreen />, { api: { members } });

    expect(
      await screen.findByText('Не удалось загрузить список членов.'),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Повторить' }));
    expect(members).toHaveBeenCalledTimes(2);
  });

  it('по умолчанию порядок по имени', async () => {
    renderScreen(<MembersScreen />, {
      api: { members: vi.fn().mockResolvedValue([vera, boris, anna]) },
    });

    await screen.findByRole('link', { name: /Анна/ });
    expect(names()).toEqual(['Анна', 'Борис', 'Вера']);
  });

  it('порядок по репутации — от большей к меньшей, значения сервера не меняются', async () => {
    renderScreen(<MembersScreen />, {
      api: { members: vi.fn().mockResolvedValue([anna, vera, boris]) },
    });

    await screen.findByRole('link', { name: /Анна/ });
    await userEvent.click(screen.getByRole('button', { name: 'По репутации' }));

    expect(names()).toEqual(['Борис', 'Вера', 'Анна']);
    const badges = screen.getAllByTitle('репутация').map((node) => node.textContent);
    expect(badges).toEqual(['9', '5', '2']);
  });

  it('порядок по дате — от раньше вступивших к позже, и даты видны', async () => {
    renderScreen(<MembersScreen />, {
      api: { members: vi.fn().mockResolvedValue([vera, anna, boris]) },
    });

    await screen.findByRole('link', { name: /Анна/ });
    await userEvent.click(screen.getByRole('button', { name: 'По дате' }));

    expect(names()).toEqual(['Борис', 'Анна', 'Вера']);
    // Выбранный порядок проверяем по экрану: сортировать по дате, которой
    // человек не видит, было бы нечем проверить (`BR-WEB-14`).
    expect(joinedDates()).toEqual(
      [boris, anna, vera].map((member) => formatDate(member.joinedAt)),
    );
  });

  it('выбранный порядок сохраняется между заходами', async () => {
    const api = { members: vi.fn().mockResolvedValue([anna, vera, boris]) };

    const first = renderScreen(<MembersScreen />, { api });
    await screen.findByRole('link', { name: /Анна/ });
    await userEvent.click(screen.getByRole('button', { name: 'По репутации' }));
    first.unmount();

    renderScreen(<MembersScreen />, { api });
    await screen.findByRole('link', { name: /Анна/ });

    expect(screen.getByRole('button', { name: 'По репутации' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    expect(names()).toEqual(['Борис', 'Вера', 'Анна']);
  });

  it('строки доступны с клавиатуры: каждая — ссылка с видимым фокусом', async () => {
    renderScreen(<MembersScreen />, {
      api: { members: vi.fn().mockResolvedValue([anna, boris]) },
    });

    await screen.findByRole('link', { name: /Анна/ });

    // Порядок обхода: сначала переключатели порядка, за ними строки. Строка —
    // обычная ссылка, поэтому Tab доводит до неё, а `:focus-visible` даёт
    // видимую рамку без отдельного оформления.
    const links = screen.getAllByRole('link', { name: /Анна|Борис/ });
    for (let step = 0; step < 8; step += 1) {
      if (links.includes(document.activeElement as HTMLElement)) {
        break;
      }
      await userEvent.tab();
    }

    expect(links[0]).toHaveFocus();
    await userEvent.tab();
    expect(links[1]).toHaveFocus();
  });

  function names(): string[] {
    return screen
      .getAllByRole('listitem')
      .map((item) => item.querySelector('.card-title')?.textContent ?? '');
  }

  /** Даты вступления в том порядке, в каком они стоят на экране. */
  function joinedDates(): string[] {
    return screen
      .getAllByRole('listitem')
      .map(
        (item) =>
          item.querySelector('.member-row-joined')?.textContent?.match(/\d{2}\.\d{2}\.\d{4}/)?.[0] ??
          '',
      );
  }
});
