import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button } from '../../shared/ui/components';import { ApiError } from '../../shared/api/client';
import type { RecognitionSubjectKind, RecognitionSupply } from '../../shared/api/types';

/**
 * Благодарность за работу (`BR-RECOG-3`).
 *
 * <p>Форма показывает остаток и норму с сервера (`BR-RECOG-2`) и не считает
 * «хватит / не хватит» сама: запас возобновляется по суткам, и клиентское число
 * устарело бы на границе. Клиент лишь не даёт отправить пустое или
 * отрицательное число — это проверка ввода, а не правило сообщества.
 *
 * <p>Получателя в запросе нет: его выводит сервер по работе
 * (`design.md`, решение 4). Поэтому форма спрашивает только «сколько единиц»,
 * и подпись объясняет, кому уйдёт признание.
 *
 * <p>После успеха остаток берётся из ответа сервера: жест возвращает уже
 * уменьшенное число, и второй запрос не нужен.
 */
export function RecognitionForm({
  kind,
  subjectId,
  toWhom,
}: {
  kind: RecognitionSubjectKind;
  subjectId: string;
  /** Кому уйдёт признание словами — это знает сервер, не клиент. */
  toWhom: string;
}) {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const [points, setPoints] = useState('5');
  const [error, setError] = useState<string | null>(null);
  const [thanks, setThanks] = useState(false);

  const supply = useQuery({
    queryKey: ['recognition'],
    queryFn: () => api.recognition(),
  });

  const give = useMutation({
    mutationFn: (value: number) =>
      api.giveRecognition({ subjectKind: kind, subjectId, points: value }),
    onSuccess: (next: RecognitionSupply) => {
      setError(null);
      setThanks(true);
      // Остаток — ответ на жест, а не догадка клиента (`BR-WEB-5`).
      queryClient.setQueryData(['recognition'], next);
      void queryClient.invalidateQueries({ queryKey: ['members'] });
      void queryClient.invalidateQueries({ queryKey: ['me'] });
    },
    onError: (caught) => {
      setThanks(false);
      setError(
        caught instanceof ApiError ? caught.message : 'Признание не передано.',
      );
    },
  });

  const data = supply.data;

  const submit = () => {
    setThanks(false);
    const value = Number(points);
    if (!Number.isFinite(value) || !Number.isInteger(value) || value <= 0) {
      setError('Признание передаётся целым числом больше нуля');
      return;
    }
    setError(null);
    give.mutate(value);
  };

  return (
    <section className="card stack" aria-labelledby="recognition-title">
      <h2 id="recognition-title">Поблагодарить</h2>
      <p className="small muted">
        Признание — личная благодарность за работу. Оно не даёт власти и не
        заменяет голос, зато растёт у того, кого признают.
      </p>

      {supply.isError && (
        // Не `alert`: остаток не загрузился — это не отказ жеста, и жест
        // ещё не пытались передать.
        <span className="field-hint">Не удалось узнать остаток признания.</span>
      )}

      {error && <Alert tone="error">{error}</Alert>}
      {thanks && <Alert tone="info">Спасибо передано: {toWhom}.</Alert>}

      {data && (
        <span className="small muted">
          {/* Остаток и норма — числа сервера (`BR-RECOG-2`). */}
          остаток {data.balance} из {data.cap}, за сутки возвращается{' '}
          {data.dailyNorm}
        </span>
      )}

      <div className="row" style={{ alignItems: 'flex-end' }}>
        <div className="field" style={{ flex: '0 1 140px' }}>
          <label className="field-label" htmlFor="recognition-points">
            Сколько единиц
          </label>
          <input
            id="recognition-points"
            className="input"
            type="number"
            inputMode="numeric"
            min={1}
            step={1}
            value={points}
            onChange={(event) => setPoints(event.target.value)}
          />
        </div>
        <Button
          variant="primary"
          disabled={give.isPending || supply.isLoading}
          onClick={submit}
        >
          {give.isPending ? 'Передаём…' : 'Поблагодарить'}
        </Button>
      </div>
      <span className="field-hint">Признание уйдёт: {toWhom}.</span>
    </section>
  );
}
