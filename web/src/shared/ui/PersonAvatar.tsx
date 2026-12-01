import { Avatar } from './components';
import type { AvatarSize } from './components';
import { useAvatarUrl, useJoinRequestAvatarUrl } from './useAvatarUrl';

/**
 * Лицо человека там, где сервер уже сказал, есть ли у него фото
 * (`BR-WEB-12`).
 *
 * <p>Зачем отдельный компонент: признак фото и загрузка ссылки — одна и та же
 * пара на каждом экране (ветка, доска, отчёты, заявки). Если каждый экран
 * собирал бы их сам, где-то признак забыли бы передать, и фото молча не
 * появлялось бы.
 *
 * <p>`revision` — путь файла, если сервер его прислал: по нему видно замену
 * фото, и карточка не показывает старый кадр из склада.
 *
 * <p>`size` — ступень шкалы: `md` (40 px) для карточек и списков, `sm` (32 px)
 * для шапки и вложенных ответов, `lg` (72 px) для шапки своего профиля.
 */
export function PersonAvatar({
  userId,
  name,
  hasAvatar,
  revision,
  size = 'md',
}: {
  userId: string | null | undefined;
  name: string;
  hasAvatar: boolean | null | undefined;
  revision?: string | null;
  size?: AvatarSize;
}) {
  const src = useAvatarUrl(userId, hasAvatar === true, revision);
  return <Avatar name={name} src={src} size={size} />;
}

/**
 * Лицо заявителя до приёма (`BR-WEB-12`).
 *
 * <p>Пока заявку не приняли, у человека нет профиля члена, и фото живёт в самой
 * заявке. Поэтому адрес другой — `GET /api/join-requests/{id}/avatar` — и
 * запрашивается он только при признаке фото от сервера.
 */
export function ApplicantAvatar({
  requestId,
  name,
  hasAvatar,
  size = 'md',
}: {
  requestId: string;
  name: string;
  hasAvatar: boolean | null | undefined;
  size?: AvatarSize;
}) {
  const src = useJoinRequestAvatarUrl(requestId, hasAvatar === true);
  return <Avatar name={name} src={src} size={size} />;
}
