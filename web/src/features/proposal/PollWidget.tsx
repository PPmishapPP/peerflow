import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { useSession } from '../../shared/session/SessionProvider';
import { ApiError } from '../../shared/api/client';
import type { Poll } from '../../shared/api/types';

/**
 * Совещательный опрос внутри описания (`BR-POLL-1` – `BR-POLL-6`).
 *
 * <p>Это мнение, а не голос «делаем / не делаем» (`BR-POLL-1`): виджет не
 * пишет «победил», не показывает сроков и не связан с итогом обсуждения. Автор
 * и читатель видят подпись о совещательном характере (`BR-POLL-6`).
 *
 * <p>Итог виден до ответа и не скрывается (`BR-POLL-4`): числа приходят с
 * сервера, клиент их не выводит (`BR-WEB-5`). Свой выбор отмечен и меняется
 * повторным нажатием (`BR-POLL-3`).
 *
 * <p>После решения предложения сервер присылает `canAnswer: false`, и форма
 * ответа исчезает — итог и прежний выбор остаются читаемыми (`BR-POLL-5`,
 * `BR-WEB-15`).
 */
export function PollWidget({
  poll,
  pollKey,
  proposalId,
}: {
  /** Опрос из ответа сервера; `null` — якорь есть, а опроса нет. */
  poll: Poll | null;
  /** Ключ из якоря — для подписи, если опроса нет. */
  pollKey: string;
  /** Предложение, к которому относится опрос; `null` — предпросмотр. */
  proposalId: string | null;
}) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  // Свой выбор живёт локально до перезапроса карточки: ответ сервера — уже
  // пересчитанный итог, и клиент не складывает числа сам (`BR-WEB-5`).
  const [current, setCurrent] = useState<Poll | null>(poll);

  // Пришёл новый ответ сервера (перезапрос, живое обновление) — берём его.
  useEffect(() => setCurrent(poll), [poll]);

  const answer = useMutation({
    mutationFn: (optionId: string) =>
      proposalId
        ? api.answerPoll(proposalId, pollKey, optionId)
        : Promise.reject(new Error('предпросмотр: ответить некому')),
    onSuccess: (updated) => {
      setCurrent(updated);
      if (proposalId) {
        queryClient.invalidateQueries({ queryKey: ['proposal', proposalId] });
      }
    },
  });

  if (!current) {
    return <span className="markdown-anchor-missing">{`[[poll:${pollKey}]]`}</span>;
  }

  const total = current.answers;
  const canAnswer = current.canAnswer && proposalId != null;

  return (
    <section className="poll" aria-label={`Опрос: ${current.question}`}>
      <p className="poll-question">{current.question}</p>
      <ul className="poll-options">
        {current.options.map((option) => {
          const mine = current.myOptionId === option.id;
          const share = total > 0 ? Math.round((option.votes / total) * 100) : 0;
          return (
            <li key={option.id}>
              <button
                type="button"
                className="poll-option"
                data-chosen={mine ? 'true' : 'false'}
                aria-pressed={mine}
                disabled={!canAnswer || answer.isPending}
                onClick={() => answer.mutate(option.id)}
              >
                <span className="poll-option-label">{option.label}</span>
                <span className="poll-option-count">
                  {option.votes} · {share}%
                </span>
              </button>
            </li>
          );
        })}
      </ul>
      <p className="poll-summary small muted">
        Ответили: {total}. Это совещательный опрос: итог — ориентир для лидера, а
        решение принимает голосование сообщества.
      </p>
      {!current.canAnswer && (
        <p className="small muted">Предложение решено — опрос только читается.</p>
      )}
      {answer.isError && (
        <p className="small" role="alert">
          {answer.error instanceof ApiError
            ? answer.error.message
            : 'Ответ на опрос не сохранился.'}
        </p>
      )}
    </section>
  );
}
