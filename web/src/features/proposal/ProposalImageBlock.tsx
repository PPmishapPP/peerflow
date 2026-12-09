import type { ProposalImage } from '../../shared/api/types';
import { useProposalImage } from '../../shared/ui/useProposalImage';

/**
 * Картинка внутри описания (`BR-FORMAT-3`, `BR-PRIV-1`).
 *
 * <p>Файл закрыт токеном, поэтому приходит блобом через склад медиа
 * (`design.md`, решение 7), а не по адресу в `<img src>`.
 *
 * <p>Пока файл грузится — место под картинку, но не пустота. Если файла нет
 * или сервер отказал, якорь остаётся видимым текстом: иначе автор не заметил
 * бы потери (`design.md`, решение 2).
 */
export function ProposalImageBlock({
  image,
  anchorId,
}: {
  image: ProposalImage | null;
  /** Идентификатор из якоря — для подписи, если файла нет. */
  anchorId: string;
}) {
  const media = useProposalImage(image?.id);

  if (!image || media.status === 'failed') {
    return (
      <span className="markdown-anchor-missing">
        {`[[image:${anchorId}]]`}
      </span>
    );
  }

  if (media.status === 'loading') {
    return <span className="proposal-image-loading">Картинка загружается…</span>;
  }

  return (
    <figure className="proposal-image">
      <img src={media.url} alt="Иллюстрация описания" loading="lazy" />
    </figure>
  );
}
