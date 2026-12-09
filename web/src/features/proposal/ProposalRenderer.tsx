import Markdown from 'react-markdown';
import remarkBreaks from 'remark-breaks';
import remarkGfm from 'remark-gfm';
import type { Components } from 'react-markdown';
import { splitAnchors } from '../../shared/markdown/anchors';
import type { Poll, ProposalImage } from '../../shared/api/types';
import { ProposalImageBlock } from './ProposalImageBlock';
import { PollWidget } from './PollWidget';

/**
 * Описание предложения и задачи в одном виде (`BR-FORMAT-1`, `BR-FORMAT-4`,
 * `design.md`, решение 6).
 *
 * <p>Один компонент на оба экрана и на предпросмотр в форме: иначе автор увидел
 * бы в предпросмотре одно, а после отправки другое — ровно то, что запрещает
 * `BR-FORMAT-5`.
 *
 * <p>Разметка — markdown + GFM; `rehype-raw` не подключён, поэтому сырой HTML
 * остаётся видимым текстом, а скрипт вставить нельзя (`BR-FORMAT-1`).
 * `remark-breaks` держит переносы старых описаний, которые писались обычным
 * текстом (`design.md`, решение 9) — и только их: в описании с разметкой
 * перенос строки исходника абзац не разрывает.
 *
 * <p>Внешние картинки не загружаются (`BR-FORMAT-3`): `<img>` с чужим адресом
 * заменяется текстом адреса, чтобы читатель не обращался к чужому серверу.
 *
 * <p>Якоря `[[image:<id>]]` и `[[poll:<key>]]` разрешаются в компоненты по
 * месту в тексте (`design.md`, решения 2 и 3). Якорь без записи остаётся
 * видимым текстом, а не пустотой.
 */
export function ProposalRenderer({
  description,
  images = [],
  polls = [],
  proposalId = null,
}: {
  description: string;
  images?: ProposalImage[];
  polls?: Poll[];
  /**
   * Предложение, к которому относятся опросы: по нему уходит ответ
   * (`BR-POLL-3`). `null` — предпросмотр в форме, отвечать некуда.
   */
  proposalId?: string | null;
}) {
  const imagesById = new Map(images.map((image) => [image.id, image]));
  const pollsByKey = new Map(polls.map((poll) => [poll.key, poll]));

  return (
    <div className="proposal-description">
      {splitAnchors(description).map((segment, index) => {
        if (segment.type === 'text') {
          if (!segment.text.trim()) {
            return null;
          }
          return <MarkdownBlock key={`text-${index}`} text={segment.text} />;
        }
        if (segment.anchor.kind === 'image') {
          return (
            <ProposalImageBlock
              key={`image-${index}`}
              image={imagesById.get(segment.anchor.id) ?? null}
              anchorId={segment.anchor.id}
            />
          );
        }
        return (
          <PollWidget
            key={`poll-${segment.anchor.key}`}
            poll={pollsByKey.get(segment.anchor.key) ?? null}
            pollKey={segment.anchor.key}
            proposalId={proposalId}
          />
        );
      })}
    </div>
  );
}

/** Разметка одного куска текста между якорями. */
function MarkdownBlock({ text }: { text: string }) {
  return (
    <Markdown
      // `rehype-raw` не подключён (`design.md`, решение 1): HTML-тег остаётся
      // видимым текстом, а не элементом страницы. Именно текст, а не пустота —
      // этого требует `BR-FORMAT-1`: человек должен видеть, что написал.
      remarkPlugins={isPlainText(text) ? [remarkGfm, remarkBreaks] : [remarkGfm]}
      components={markdownComponents}
    >
      {text}
    </Markdown>
  );
}

/**
 * Описание написано обычным текстом, а не разметкой.
 *
 * <p>Зачем различать: в старом описании перенос строки был осмысленным — человек
 * писал абзацы обычным текстом, и склеивать их нельзя (`design.md`, решение 9).
 * В описании с разметкой переносы — это переносы исходника: markdown сам решает,
 * где кончается абзац, а `remark-breaks` разорвал бы фразу на куски по ширине
 * окна редактора.
 *
 * <p>Признаки разметки — те, что даёт панель формы и понимает GFM: заголовок,
 * список, таблица, ссылка, выделение, код и цитата.
 */
function isPlainText(text: string): boolean {
  return !/^\s{0,3}(#{1,6}\s|[-*+]\s|\d+[.)]\s|>|\|)|\*\*|__|`|\[[^\]]*\]\(/m.test(text);
}

/**
 * Оформление элементов разметки.
 *
 * <p>`img` осознанно заменён текстом: внешний адрес не загружается
 * (`BR-FORMAT-3`), а картинка описания приходит якорем, а не адресом.
 *
 * <p>`a` получает `rel` и `target`: чужой сайт не должен видеть, откуда пришёл
 * человек, и не должен получать доступ к окну приложения.
 */
const markdownComponents: Components = {
  img: ({ src, alt }) => (
    <span className="markdown-foreign-image">
      {alt ? `${alt}: ` : ''}
      {src ?? 'внешняя картинка'}
    </span>
  ),
  a: ({ href, children }) => (
    <a href={href} target="_blank" rel="noreferrer noopener">
      {children}
    </a>
  ),
  table: ({ children }) => (
    // Таблица шире карточки получает свою прокрутку, а не растягивает страницу
    // (`design.md`, Risks).
    <div className="table-scroll">
      <table>{children}</table>
    </div>
  ),
  pre: ({ children }) => (
    <pre className="code-block" tabIndex={0}>
      {children}
    </pre>
  ),
};
