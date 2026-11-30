import { useEffect } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import type { RealtimeClient } from './realtime';

/**
 * Обновление экрана по событиям сервера (`BR-WEB-6`).
 *
 * <p>Событие не несёт данных — оно говорит «что-то изменилось». Экран
 * перезапрашивает свои запросы, поэтому получает согласованное состояние,
 * которое посчитал сервер. Текущий выбор сортировки при этом не сбрасывается:
 * ключ запроса остаётся тем же.
 */
export function useLiveRefresh(realtime: RealtimeClient, queryKeys: string[]): void {
  const queryClient = useQueryClient();
  const keySignature = queryKeys.join('|');

  useEffect(() => {
    const keys = keySignature.split('|');
    return realtime.subscribe(() => {
      for (const key of keys) {
        void queryClient.invalidateQueries({ queryKey: [key] });
      }
    });
  }, [realtime, queryClient, keySignature]);
}
