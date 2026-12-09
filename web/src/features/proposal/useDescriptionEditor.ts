import { useRef } from 'react';

/**
 * Поле описания с вставкой по курсору (`BR-FORMAT-5`).
 *
 * <p>Панель разметки, загрузка картинки и конструктор опроса вставляют текст в
 * одно и то же место — туда, где человек писал. Поэтому позиция курсора
 * запоминается здесь, а не в каждой кнопке: иначе кнопка панели вставляла бы
 * разметку в конец, а конструктор опроса — в начало.
 *
 * <p>Слушаем `select`, `keyup`, `click` и `blur`: кнопка панели на время
 * забирает фокус, а выделение к этому моменту должно быть уже запомнено
 * (`BR-WEB-2` — поле остаётся доступным с клавиатуры).
 */
export function useDescriptionEditor(
  value: string,
  onChange: (next: string) => void,
) {
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const selection = useRef({ start: value.length, end: value.length });

  function rememberSelection() {
    const textarea = textareaRef.current;
    if (textarea) {
      selection.current = {
        start: textarea.selectionStart ?? textarea.value.length,
        end: textarea.selectionEnd ?? textarea.value.length,
      };
    }
  }

  /**
   * Вставляет текст в позицию курсора, обрамляя выделение.
   *
   * @param before      текст перед выделением
   * @param after       текст после выделения
   * @param placeholder что подставить, если ничего не выделено
   */
  function insert(before: string, after: string, placeholder: string) {
    const { start, end } = selection.current;
    const selected = value.slice(start, end) || placeholder;
    const next = `${value.slice(0, start)}${before}${selected}${after}${value.slice(end)}`;
    onChange(next);

    // Курсор — сразу после вставленного: человек продолжает печатать там, где
    // остановился, а не ищет место заново.
    const caret = start + before.length + selected.length;
    queueMicrotask(() => {
      const textarea = textareaRef.current;
      if (textarea) {
        textarea.focus();
        textarea.setSelectionRange(caret, caret);
        selection.current = { start: caret, end: caret };
      }
    });
  }

  return { textareaRef, rememberSelection, insert };
}
