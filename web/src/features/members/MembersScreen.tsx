import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { useLiveRefresh } from '../../shared/realtime/useLiveRefresh';
import { Chip, EmptyState, ErrorState, Skeleton } from '../../shared/ui/components';
import { PersonAvatar } from '../../shared/ui/PersonAvatar';
import { formatDate, formatTenure } from '../../shared/format';
import type { MemberSort, MemberSummary } from '../../shared/api/types';
import { memberSortOptions, readMemberSort, sortMembers, writeMemberSort } from './memberSort';

/**
 * Раздел «Члены» (`BR-JOIN-8`, `BR-JOIN-9`, `BR-WEB-13`, `BR-WEB-14`).
 *
 * <p>Строка показывает то, по чему человек узнаётся: фото, имя, описание, дату
 * вступления со стажем и репутацию. Подробностей участия здесь нет — их даёт
 * профиль (`BR-JOIN-9`), поэтому переход в него приносит новое, а не повторяет
 * список.
 *
 * <p>Порядок выбирает человек (`BR-WEB-14`), и это единственный список, который
 * клиент сортирует сам (`BR-WEB-5`). Значения (репутация, дата вступления)
 * считает сервер: клиент их только упорядочивает. Поэтому обе величины видны в
 * строке — иначе выбор порядка было бы нечем проверить: список переставлялся
 * бы по числу, которого человек не видит.
 *
 * <p>Стаж — подпись к присланной дате, а не правило: от него ничего не зависит.
 * Его считает клиент, как и формат прочих дат.
 *
 * <p>Пустой список объясняется текстом: сообщество из одного человека всё равно
 * показывает себя (`BR-JOIN-8`), а пустота возможна только если сервер не
 * вернул ни одного члена, — и человек должен понимать, что это не поломка.
 */
export function MembersScreen() {
  const { api, realtime } = useSession();
  const [sort, setSort] = useState<MemberSort>(() => readMemberSort());

  const members = useQuery({
    queryKey: ['members'],
    queryFn: () => api.members(),
  });

  useLiveRefresh(realtime, ['members']);

  const chooseSort = (next: MemberSort) => {
    setSort(next);
    writeMemberSort(next);
  };

  const ordered = sortMembers(members.data ?? [], sort);

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Члены</h1>
      </header>

      <div className="chips" role="group" aria-label="Порядок списка членов">
        {memberSortOptions.map((option) => (
          <Chip
            key={option.value}
            active={sort === option.value}
            onClick={() => chooseSort(option.value)}
          >
            {option.label}
          </Chip>
        ))}
      </div>

      {members.isLoading && <Skeleton count={4} />}

      {members.isError && (
        <ErrorState
          message="Не удалось загрузить список членов."
          onRetry={() => void members.refetch()}
        />
      )}

      {members.data && ordered.length === 0 && (
        <EmptyState>
          В сообществе пока нет действующих членов — список появится, когда
          сообщество кого-нибудь примет.
        </EmptyState>
      )}

      {ordered.length > 0 && (
        <ul className="list member-list">
          {ordered.map((member) => (
            <li key={member.id}>
              <Link to={`/members/${member.id}`} className="card member-row">
                <PersonAvatar
                  userId={member.id}
                  name={member.displayName}
                  hasAvatar={member.hasAvatar}
                  revision={member.avatarPath}
                  size="lg"
                />
                <span className="member-row-text">
                  <span className="card-title">{member.displayName}</span>
                  {member.about && (
                    <span className="small muted member-row-about">{member.about}</span>
                  )}
                </span>
                <span className="member-row-facts">
                  {/* Дата вступления и стаж — из одного присланного значения (`BR-JOIN-8`). */}
                  <span className="small muted member-row-joined">{joinedLabel(member)}</span>
                  {/* Репутация — значение сервера (`BR-WEB-5`). */}
                  <span className="badge badge-accent" title="репутация">
                    {member.reputation}
                  </span>
                </span>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

/** «в сообществе с 01.10.2026 · 2 месяца» — дата как пришла, стаж от неё. */
function joinedLabel(member: MemberSummary): string {
  const joined = formatDate(member.joinedAt);
  if (!joined) {
    return '';
  }
  const tenure = formatTenure(member.joinedAt);
  return tenure ? `в сообществе с ${joined} · ${tenure}` : `в сообществе с ${joined}`;
}
