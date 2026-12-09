import { useRef, useState } from 'react';
import { Button, Field, TextInput } from '../../shared/ui/components';
import { ApiError } from '../../shared/api/client';
import { useSession } from '../../shared/session/SessionProvider';
import type { CreatePollInput, ProposalImage } from '../../shared/api/types';

/**
 * Конструктор опроса и загрузка картинки в форме предложения
 * (`BR-POLL-2`, `BR-POLL-6`, `BR-FORMAT-3`, `BR-WEB-7`).
 *
 * <p>Ключ опроса придумывается здесь же: записи на сервере ещё нет, а автор уже
 * вставляет якорь в текст (`design.md`, решение 3). Картинку, наоборот, сначала
 * загружаем — идентификатор выдаёт сервер.
 *
 * <p>Отказ сервера (тип, размер, число вариантов) показывается до отправки
 * предложения, и введённый текст остаётся на месте (`BR-WEB-7`).
 */

export function PollComposer({
  onAdd,
}: {
  /**
   * Принимает готовый опрос и вставляет якорь `[[poll:<key>]]` в описание.
   *
   * <p>Ключ создаётся здесь: он часть текста, и без него якорь некуда вставить.
   */
  onAdd: (poll: CreatePollInput) => void;
}) {
  const [question, setQuestion] = useState('');
  const [options, setOptions] = useState<string[]>(['', '']);
  const [error, setError] = useState<string | null>(null);
  // Ключ считается от счётчика, а не от времени: два опроса, добавленных в
  // одну миллисекунду в тесте, получили бы один ключ.
  const [counter, setCounter] = useState(1);

  function changeOption(index: number, value: string) {
    setOptions((current) => current.map((item, i) => (i === index ? value : item)));
  }

  function addPoll() {
    const cleanQuestion = question.trim();
    const cleanOptions = options.map((option) => option.trim()).filter(Boolean);
    if (!cleanQuestion) {
      setError('У опроса должен быть вопрос');
      return;
    }
    if (cleanOptions.length < 2) {
      setError('У опроса должно быть не меньше двух вариантов ответа');
      return;
    }
    // Ключ — латиница и цифры: он живёт в якоре и в адресе ответа.
    const key = `poll${counter}`;
    onAdd({ key, question: cleanQuestion, options: cleanOptions });
    setCounter((value) => value + 1);
    setQuestion('');
    setOptions(['', '']);
    setError(null);
  }

  return (
    <section className="card stack" aria-labelledby="poll-composer-title">
      <h3 id="poll-composer-title">Опрос в описании</h3>
      <p className="small muted">
        Опрос совещательный: он показывает, чего хочет сообщество, но не заменяет
        голосование «делаем / не делаем» и не утверждает стоимость.
      </p>
      {error && (
        <p className="small" role="alert">
          {error}
        </p>
      )}
      <Field id="poll-question" label="Вопрос">
        {({ id }) => (
          <TextInput
            id={id}
            name="pollQuestion"
            value={question}
            onChange={(event) => setQuestion(event.target.value)}
          />
        )}
      </Field>
      {options.map((option, index) => (
        <Field key={index} id={`poll-option-${index}`} label={`Вариант ${index + 1}`}>
          {({ id }) => (
            <TextInput
              id={id}
              name={`pollOption${index}`}
              value={option}
              onChange={(event) => changeOption(index, event.target.value)}
            />
          )}
        </Field>
      ))}
      <div className="row">
        <Button
          variant="ghost"
          onClick={() => setOptions((current) => [...current, ''])}
          disabled={options.length >= 10}
        >
          Ещё вариант
        </Button>
        <Button variant="primary" onClick={addPoll}>
          Вставить опрос в описание
        </Button>
      </div>
    </section>
  );
}

/**
 * Загрузка картинки в форму предложения (`BR-FORMAT-3`).
 *
 * <p>Файл уходит на сервер сразу: идентификатор выдаёт сервер, и только потом
 * появляется якорь `[[image:<id>]]` (`design.md`, решение 3). Отказ приходит до
 * отправки предложения, поэтому набранный текст не теряется (`BR-WEB-7`).
 */
export function ImageUploader({
  images,
  onUploaded,
  onInsert,
}: {
  images: ProposalImage[];
  onUploaded: (image: ProposalImage) => void;
  onInsert: (imageId: string) => void;
}) {
  const { api } = useSession();
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  const inputRef = useRef<HTMLInputElement | null>(null);

  async function upload(file: File) {
    setError(null);
    setPending(true);
    try {
      const image = await api.uploadProposalImage(file, file.name);
      onUploaded(image);
      onInsert(image.id);
    } catch (caught) {
      setError(
        caught instanceof ApiError ? caught.message : 'Картинка не загрузилась.',
      );
    } finally {
      setPending(false);
      // Поле очищаем: повторный выбор того же файла должен снова сработать.
      if (inputRef.current) {
        inputRef.current.value = '';
      }
    }
  }

  return (
    <section className="card stack" aria-labelledby="image-uploader-title">
      <h3 id="image-uploader-title">Картинка в описании</h3>
      <div className="row">
        <input
          ref={inputRef}
          type="file"
          accept="image/png,image/jpeg,image/webp"
          aria-label="Файл картинки"
          onChange={(event) => {
            const file = event.target.files?.[0];
            if (file) {
              void upload(file);
            }
          }}
        />
        {pending && <span className="small muted">Загружаем…</span>}
      </div>
      {error && (
        <p className="small" role="alert">
          {error}
        </p>
      )}
      {images.length > 0 && (
        <ul className="list" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
          {images.map((image) => (
            <li key={image.id} className="row">
              <span className="small muted">Картинка загружена</span>
              <Button variant="ghost" small onClick={() => onInsert(image.id)}>
                Вставить в описание
              </Button>
            </li>
          ))}
        </ul>
      )}
      <span className="field-hint">
        Поддерживаются PNG, JPEG и WebP. Отказ сервера виден здесь, до отправки
        предложения.
      </span>
    </section>
  );
}
