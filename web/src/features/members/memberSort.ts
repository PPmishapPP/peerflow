import type { MemberSort, MemberSummary } from '../../shared/api/types';

/**
 * Порядок списка членов (`BR-WEB-14`).
 *
 * <p>Единственное место, где веб-клиент сортирует сам (`BR-WEB-5`): список
 * мал, и переключение порядка не должно стоить запроса к серверу. Сортируются
 * только присланные значения — репутацию и дату вступления по-прежнему
 * считает сервер, клиент их не выводит.
 *
 * <p>Выбор запоминается между заходами в раздел, поэтому живёт в
 * `localStorage`. Хранилище может быть недоступно (приватный режим) — тогда
 * порядок просто не запомнится, а экран продолжит работать.
 */

const STORAGE_KEY = 'peerflow.members.sort';

export const memberSortOptions: Array<{ value: MemberSort; label: string }> = [
  { value: 'name', label: 'По имени' },
  { value: 'joined', label: 'По дате' },
  { value: 'reputation', label: 'По репутации' },
];

const DEFAULT_SORT: MemberSort = 'name';

function isMemberSort(value: string | null): value is MemberSort {
  return value === 'name' || value === 'joined' || value === 'reputation';
}

/** Прошлый выбор порядка; по умолчанию — по имени. */
export function readMemberSort(): MemberSort {
  try {
    const stored = window.localStorage.getItem(STORAGE_KEY);
    return isMemberSort(stored) ? stored : DEFAULT_SORT;
  } catch {
    return DEFAULT_SORT;
  }
}

/** Запоминает выбор порядка; неудача не ломает экран. */
export function writeMemberSort(sort: MemberSort): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, sort);
  } catch {
    // Запомнить не удалось — следующий заход начнётся с порядка по имени.
  }
}

/**
 * Упорядочивает присланные карточки (`BR-WEB-14`).
 *
 * <p>Порядок по дате — от раньше вступивших к позже, по репутации — от
 * большей к меньшей. При равенстве порядок добивается по имени, иначе строки
 * «прыгали» бы между перерисовками.
 *
 * <p>Исходный массив не меняется: серверный порядок остаётся доступен как
 * основа, если понадобится показать «как прислали».
 */
export function sortMembers(
  members: MemberSummary[],
  sort: MemberSort,
): MemberSummary[] {
  const byName = (left: MemberSummary, right: MemberSummary) =>
    left.displayName.localeCompare(right.displayName, 'ru');

  const sorted = [...members];
  switch (sort) {
    case 'name':
      return sorted.sort(byName);
    case 'joined':
      return sorted.sort((left, right) => {
        const difference =
          new Date(left.joinedAt).getTime() - new Date(right.joinedAt).getTime();
        return difference !== 0 ? difference : byName(left, right);
      });
    case 'reputation':
      return sorted.sort((left, right) => {
        const difference = right.reputation - left.reputation;
        return difference !== 0 ? difference : byName(left, right);
      });
  }
}
