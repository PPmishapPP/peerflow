import { Link } from 'react-router-dom';
import { formatDateTime } from '../../shared/format';
import { PersonAvatar, PersonName } from '../../shared/ui/PersonAvatar';
import type { ReputationEntry } from '../../shared/api/types';

/**
 * Витрина репутации: записи, из которых сложилась сумма (`BR-RECOG-4`,
 * `BR-REP-2`).
 *
 * <p>Сумма без происхождения — надпись, которую нечем проверить. Поэтому рядом
 * с числом показывается каждая запись: кто признал, за какую работу и сколько.
 * Клиент ничего не складывает и не досчитывает (`BR-WEB-5`): очки, имя дающего
 * и заголовок работы пришли с сервера.
 *
 * <p>Пустая витрина — не ошибка загрузки, а «работу ещё никто не признал»; так
 * и подписано (`BR-WEB-13`).
 *
 * <p>Запись ведёт к работе: у задачи адрес один, у подзадачи он начинается с
 * задачи (`BR-WEB-8`). `taskId` у записи о задаче пуст — там родитель не нужен.
 */
export function ReputationShowcase({ entries }: { entries: ReputationEntry[] }) {
  if (entries.length === 0) {
    return (
      <p className="muted">
        Записей пока нет: репутация появляется, когда члены сообщества признают
        выполненную работу.
      </p>
    );
  }

  return (
    <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
      {entries.map((entry) => (
        <li className="stack" key={entry.id} style={{ gap: 4 }}>
          <div className="row">
            {/* Работа — ссылка: от записи видно, за что именно признали. */}
            {entry.subject ? (
              <Link to={subjectPath(entry)}>{entry.subject.title}</Link>
            ) : (
              <span>работа недоступна</span>
            )}
            <span className="spacer" />
            <strong>+{entry.points}</strong>
          </div>
          <span className="row small muted">
            {entry.fromName && (
              <PersonAvatar
                userId={entry.fromId}
                name={entry.fromName}
                hasAvatar={entry.fromHasAvatar}
                size="sm"
              />
            )}
            <span>
              {entry.fromName ? (
                <>
                  признал{' '}
                  <PersonName userId={entry.fromId} name={entry.fromName} />
                </>
              ) : (
                // Исторические записи прежней модели: дающего в них нет.
                'без автора'
              )}
            </span>
            <span className="spacer" />
            {/* Основание и дата — ответ сервера, а не вывод из полей. */}
            <span>
              {entry.reason} · {formatDateTime(entry.createdAt)}
            </span>
          </span>
        </li>
      ))}
    </ul>
  );
}

/** Адрес работы: подзадача живёт внутри задачи (`BR-WEB-8`). */
function subjectPath(entry: ReputationEntry): string {
  const subject = entry.subject;
  if (!subject) {
    return '/members';
  }
  if (subject.kind === 'SUBTASK' && subject.taskId) {
    return `/tasks/${subject.taskId}/subtasks/${subject.id}`;
  }
  return `/tasks/${subject.id}`;
}
