import { useEffect, useSyncExternalStore } from 'react';
import { useSession } from '../session/SessionProvider';
import {
  ensureMedia,
  mediaFailed,
  mediaUrl,
  proposalImageKey,
  subscribeMedia,
} from './mediaCache';

/**
 * Ссылка на картинку описания (`BR-FORMAT-3`, `BR-PRIV-1`).
 *
 * <p>`GET /api/proposals/images/{id}` закрыт токеном, поэтому браузер сам
 * картинку не загрузит: `src` не передаёт заголовок `Authorization`. Клиент
 * качает файл и подставляет временную ссылку — тем же складом, что и фото
 * людей (`design.md`, решение 7).
 *
 * <p>Возвращает три состояния, потому что картинке в тексте есть место, даже
 * когда файл не загрузился: `ready` — ссылка, `loading` — ждём, `failed` —
 * якорь остаётся видимым текстом, а не пустотой (`design.md`, решение 2).
 */
export type MediaState =
  | { status: 'loading'; url: null }
  | { status: 'ready'; url: string }
  | { status: 'failed'; url: null };

export function useProposalImage(imageId: string | null | undefined): MediaState {
  const { api } = useSession();
  const key = imageId ? proposalImageKey(imageId) : null;

  useEffect(() => {
    if (key && imageId) {
      ensureMedia(key, () => api.proposalImage(imageId));
    }
  }, [api, key, imageId]);

  const url = useSyncExternalStore(
    (listener) => (key ? subscribeMedia(key, listener) : () => {}),
    () => (key ? mediaUrl(key) : null),
    () => null,
  );

  if (!key) {
    return { status: 'failed', url: null };
  }
  if (url) {
    return { status: 'ready', url };
  }
  // Ошибку отличаем от «ещё грузится»: на ошибке показываем текст якоря, а не
  // вертушку, иначе потерянная картинка выглядела бы вечной загрузкой.
  return mediaFailed(key) ? { status: 'failed', url: null } : { status: 'loading', url: null };
}
