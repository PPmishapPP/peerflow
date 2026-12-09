import { Button } from '../../shared/ui/components';

/**
 * Панель разметки над полем описания (`BR-FORMAT-5`).
 *
 * <p>Автор вставляет заголовок, список, таблицу, ссылку, выделение и код
 * действием, не зная синтаксиса. Позицию курсора и вставку держит
 * `useDescriptionEditor`: панель только называет кусок разметки.
 *
 * <p>Как разметка выглядит, решает рендер (`BR-FORMAT-1`); здесь — только
 * синтаксис, который этот рендер понимает.
 */

/** Что вставляет кнопка: `before`/`after` обрамляют выделение. */
export type MarkdownSnippet = {
  label: string;
  before: string;
  after: string;
  /** Текст, который подставляется вместо пустого выделения. */
  placeholder: string;
};

export const MARKDOWN_SNIPPETS: MarkdownSnippet[] = [
  { label: 'Заголовок', before: '\n## ', after: '\n', placeholder: 'Заголовок' },
  { label: 'Список', before: '\n- ', after: '', placeholder: 'Пункт' },
  {
    label: 'Таблица',
    before: '\n| Колонка | Колонка |\n| --- | --- |\n| ',
    after: ' |  |\n',
    placeholder: 'значение',
  },
  { label: 'Ссылка', before: '[', after: '](https://)', placeholder: 'текст ссылки' },
  { label: 'Выделение', before: '**', after: '**', placeholder: 'важное' },
  { label: 'Код', before: '\n```\n', after: '\n```\n', placeholder: 'код' },
];

export function MarkdownToolbar({
  onInsert,
}: {
  onInsert: (snippet: MarkdownSnippet) => void;
}) {
  return (
    <div className="markdown-toolbar" role="toolbar" aria-label="Оформление описания">
      {MARKDOWN_SNIPPETS.map((snippet) => (
        <Button
          key={snippet.label}
          variant="ghost"
          small
          // Кнопка не должна красть фокус у поля: иначе выделение теряется.
          onMouseDown={(event) => event.preventDefault()}
          onClick={() => onInsert(snippet)}
        >
          {snippet.label}
        </Button>
      ))}
    </div>
  );
}
