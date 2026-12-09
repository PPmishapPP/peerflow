import { useEffect, useSyncExternalStore } from 'react';
import { useSession } from '../session/SessionProvider';
import {
  ensureMedia,
  joinRequestAvatarKey,
  mediaUrl,
  subscribeMedia,
  userAvatarKey,
} from './mediaCache';

/**
 * Ссылка на фото профиля (`BR-WEB-12`).
 *
 * <p>Аватар отдаётся только своим: `GET /api/avatars/{userId}` закрыт токеном
 * (`BR-PRIV-1`), а `src` картинки заголовки не передаёт. Поэтому файл берётся
 * клиентом API и превращается в ссылку на время показа.
 *
 * <p>Ссылками владеет общий склад медиа (`mediaCache`, `design.md`, решение 7):
 * двадцать сообщений одного автора дают один запрос, а не двадцать, и файл не
 * перезапрашивается при прокрутке. Склад освобождает ссылки при выходе из
 * сессии.
 *
 * <p>`revision` — путь файла из ответа сервера: он меняется при замене фото,
 * и без него экран показывал бы старое фото из памяти до перезагрузки.
 *
 * <p>Ошибка — это `null`, а не исключение: карточка показывает инициалы и не
 * ломается из-за одного фото.
 */
export function useAvatarUrl(
  userId: string | null | undefined,
  hasAvatar = true,
  revision?: string | null,
): string | null {
  const { api } = useSession();
  const key = userId && hasAvatar ? userAvatarKey(userId, revision) : null;

  useEffect(() => {
    if (key && userId) {
      ensureMedia(key, () => api.avatar(userId));
    }
  }, [api, key, userId]);

  return useSyncExternalStore(
    (listener) => (key ? subscribeMedia(key, listener) : () => {}),
    () => (key ? mediaUrl(key) : null),
    () => null,
  );
}

/**
 * Ссылка на фото из заявки (`BR-WEB-12`).
 *
 * <p>До приёма фото принадлежит заявке, поэтому у него свой адрес: профиль
 * ещё не существует, и `GET /api/avatars/{userId}` его не отдаст.
 */
export function useJoinRequestAvatarUrl(
  requestId: string | null | undefined,
  hasAvatar = true,
): string | null {
  const { api } = useSession();
  const key = requestId && hasAvatar ? joinRequestAvatarKey(requestId) : null;

  useEffect(() => {
    if (key && requestId) {
      ensureMedia(key, () => api.joinRequestAvatar(requestId));
    }
  }, [api, key, requestId]);

  return useSyncExternalStore(
    (listener) => (key ? subscribeMedia(key, listener) : () => {}),
    () => (key ? mediaUrl(key) : null),
    () => null,
  );
}
