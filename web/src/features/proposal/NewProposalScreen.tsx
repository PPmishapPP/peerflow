import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, Field, TextArea, TextInput } from '../../shared/ui/components';
import { ApiError } from '../../shared/api/client';
import type {
  CreatePollInput,
  CreateProposalInput,
  ProposalImage,
  WorkKind,
} from '../../shared/api/types';
import { ImageUploader, PollComposer } from './ProposalComposer';
import { MarkdownToolbar } from './MarkdownToolbar';
import { ProposalRenderer } from './ProposalRenderer';
import { useDescriptionEditor } from './useDescriptionEditor';

/** Вид работы словами для человека (`BR-WORK-1`). */
const kindOptions: Array<{ value: WorkKind; label: string }> = [
  { value: 'ONE_OFF', label: 'Разовая задача' },
  { value: 'STANDING', label: 'Постоянная работа' },
];

/**
 * Внесение предложения (`BR-OVER-2`, `BR-BUDGET-2`, `BR-WORK-1`,
 * `BR-WORK-2`, `BR-BUDGET-11`, `BR-BUDGET-13`).
 *
 * <p>Автор выбирает вид работы, и от этого зависит вся стоимость
 * (`BR-WORK-1`). У разовой работы потолок необязателен: без него работа
 * считается бесплатной, пока лидер не назовёт цену (`BR-BUDGET-2`). Пустое
 * поле уходит как `null`, а ноль отклоняется — «денег нет» и «ноль рублей» не
 * одно и то же (`BR-BUDGET-12`). У постоянной работы потолка нет вовсе —
 * вместо него ставка в сутки, обязанности, срок и необязательный денежный
 * бюджет на месяц (`BR-WORK-2`, `BR-BUDGET-13`); поле потолка при этом
 * недоступно, а не просто пустое: иначе человек решил бы, что потолок всё-таки
 * нужен, и заполнил бы его.
 *
 * <p>Клиент проверяет те же значения, которые уйдут на сервер, и не решает
 * больше него: согласованность вида и стоимости окончательно проверяет домен.
 */
export function NewProposalScreen() {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const [kind, setKind] = useState<WorkKind>('ONE_OFF');
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [budget, setBudget] = useState('');
  const [monthlyBudget, setMonthlyBudget] = useState('');
  const [rate, setRate] = useState('');
  const [duties, setDuties] = useState('');
  const [termEnd, setTermEnd] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [images, setImages] = useState<ProposalImage[]>([]);
  const [polls, setPolls] = useState<CreatePollInput[]>([]);
  const [preview, setPreview] = useState(false);

  const editor = useDescriptionEditor(description, setDescription);

  /**
   * Вставляет якорь картинки или в конец описания, или в место курсора
   * (`design.md`, решение 3). Пробелы вокруг — чтобы якорь стоял отдельным
   * блоком, а не прилипал к слову.
   */
  function insertAnchor(anchor: string) {
    editor.insert(`\n\n${anchor}\n\n`, '', '');
  }

  function addPoll(poll: CreatePollInput) {
    setPolls((current) => [...current, poll]);
    insertAnchor(`[[poll:${poll.key}]]`);
  }

  function insertImage(imageId: string) {
    insertAnchor(`[[image:${imageId}]]`);
  }

  const create = useMutation({
    mutationFn: (input: CreateProposalInput) => api.createProposal(input),
    onSuccess: (proposal) => {
      queryClient.invalidateQueries({ queryKey: ['proposals'] });
      navigate(`/proposals/${proposal.id}`);
    },
    onError: (caught) => {
      setError(caught instanceof ApiError ? caught.message : 'Не удалось внести предложение.');
    },
  });

  function submit(event: React.FormEvent) {
    event.preventDefault();
    setError(null);
    if (!title.trim()) {
      setError('Укажите тему предложения');
      return;
    }
    if (!description.trim()) {
      setError('Опишите, что и зачем делаем');
      return;
    }

    if (kind === 'ONE_OFF') {
      // Пустое поле — работа без денег, а не ноль (`BR-BUDGET-12`).
      const ceiling = parseOptionalAmount(budget, 'Потолок бюджета');
      if (ceiling.error) {
        setError(ceiling.error);
        return;
      }
      create.mutate({
        title: title.trim(),
        description: description.trim(),
        budget: ceiling.value,
        polls: polls.length > 0 ? polls : undefined,
      });
      return;
    }

    // Постоянная работа (`BR-WORK-2`): ставка и обязанности обязательны, срок
    // необязателен — без него работа бессрочная (`BR-WORK-1`).
    const daily = Number(rate);
    if (!Number.isFinite(daily) || daily <= 0) {
      setError('Ставка обязательна и должна быть больше нуля');
      return;
    }
    if (!duties.trim()) {
      setError('Опишите обязанности постоянной работы');
      return;
    }
    const monthly = parseOptionalAmount(monthlyBudget, 'Месячный бюджет');
    if (monthly.error) {
      setError(monthly.error);
      return;
    }
    create.mutate({
      kind: 'STANDING',
      title: title.trim(),
      description: description.trim(),
      monthlyBudget: monthly.value,
      rate: Math.round(daily),
      duties: duties.trim(),
      // Дата без времени — полночь UTC: срок у работы дневной, а не часовой.
      termEnd: termEnd ? `${termEnd}T00:00:00Z` : null,
      polls: polls.length > 0 ? polls : undefined,
    });
  }

  return (
    <div className="screen">
      <header className="screen-header">
        <h1>Новое предложение</h1>
      </header>
      <form className="card stack" onSubmit={submit} noValidate>
        {error && <Alert tone="error">{error}</Alert>}
        <Field id="proposal-title" label="Тема" hint="До 200 символов">
          {({ id }) => (
            <TextInput
              id={id}
              name="title"
              maxLength={200}
              value={title}
              onChange={(event) => setTitle(event.target.value)}
            />
          )}
        </Field>
        <div className="field">
          <label className="field-label" htmlFor="proposal-description">
            Описание
          </label>
          {/* Панель разметки (`BR-FORMAT-5`): автор не обязан знать синтаксис. */}
          <MarkdownToolbar
            onInsert={(snippet) => editor.insert(snippet.before, snippet.after, snippet.placeholder)}
          />
          <TextArea
            id="proposal-description"
            name="description"
            ref={editor.textareaRef}
            value={description}
            onSelect={editor.rememberSelection}
            onKeyUp={editor.rememberSelection}
            onClick={editor.rememberSelection}
            onChange={(event) => setDescription(event.target.value)}
          />
          <div className="row">
            <Button variant="ghost" small onClick={() => setPreview((value) => !value)}>
              {preview ? 'Скрыть предпросмотр' : 'Предпросмотр'}
            </Button>
            <span className="small muted">
              Разметка: заголовки, списки, таблицы, ссылки и выделение
            </span>
          </div>
          {/* Предпросмотр — тем же компонентом, что и карточка (`BR-FORMAT-5`):
              иначе автор увидел бы одно, а после отправки другое. */}
          {preview && (
            <div className="card" aria-label="Предпросмотр описания">
              <ProposalRenderer description={description} images={images} polls={[]} />
            </div>
          )}
        </div>
        <ImageUploader
          images={images}
          onUploaded={(image) => setImages((current) => [...current, image])}
          onInsert={insertImage}
        />
        <PollComposer onAdd={addPoll} />
        <Field
          id="proposal-kind"
          label="Вид работы"
          hint="От вида зависит, чем измеряется стоимость и как работа заканчивается"
        >
          {({ id, describedBy }) => (
            <select
              id={id}
              name="kind"
              className="input"
              aria-describedby={describedBy}
              value={kind}
              onChange={(event) => setKind(event.target.value as WorkKind)}
            >
              {kindOptions.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          )}
        </Field>

        {kind === 'ONE_OFF' ? (
          <Field
            id="proposal-budget"
            label="Потолок бюджета, ₽"
            hint="Необязателен: пусто — работа без денег. Больше этой суммы задача стоить не может"
          >
            {({ id, describedBy }) => (
              <TextInput
                id={id}
                name="budget"
                type="number"
                inputMode="numeric"
                min={1}
                step={1}
                aria-describedby={describedBy}
                value={budget}
                onChange={(event) => setBudget(event.target.value)}
              />
            )}
          </Field>
        ) : (
          <>
            <Field
              id="proposal-rate"
              label="Ставка, единиц признания в сутки"
              hint="Столько работа стоит за сутки; делят между собой подписчики"
            >
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  name="rate"
                  type="number"
                  inputMode="numeric"
                  min={1}
                  step={1}
                  aria-describedby={describedBy}
                  value={rate}
                  onChange={(event) => setRate(event.target.value)}
                />
              )}
            </Field>
            <Field
              id="proposal-monthly-budget"
              label="Денежный бюджет на месяц, ₽"
              hint="Необязателен: пусто — работа без денег. Сумма выделяется работе на каждый календарный месяц"
            >
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  name="monthlyBudget"
                  type="number"
                  inputMode="numeric"
                  min={1}
                  step={1}
                  aria-describedby={describedBy}
                  value={monthlyBudget}
                  onChange={(event) => setMonthlyBudget(event.target.value)}
                />
              )}
            </Field>
            <Field
              id="proposal-duties"
              label="Обязанности"
              hint="Что держатель делает постоянно, а не один раз"
            >
              {({ id }) => (
                <TextArea
                  id={id}
                  name="duties"
                  value={duties}
                  onChange={(event) => setDuties(event.target.value)}
                />
              )}
            </Field>
            <Field
              id="proposal-term"
              label="Срок"
              hint="Оставьте пустым для бессрочной работы"
            >
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  name="termEnd"
                  type="date"
                  aria-describedby={describedBy}
                  value={termEnd}
                  onChange={(event) => setTermEnd(event.target.value)}
                />
              )}
            </Field>
          </>
        )}

        <div className="row">
          <Button type="submit" variant="primary" disabled={create.isPending}>
            {create.isPending ? 'Отправляем…' : 'Внести предложение'}
          </Button>
          <Button variant="ghost" onClick={() => navigate(-1)}>
            Отмена
          </Button>
        </div>
      </form>
    </div>
  );
}

/**
 * Разбирает необязательную денежную сумму (`BR-BUDGET-12`).
 *
 * <p>Пусто — `null` («денег нет»), а не ноль: сервер различает эти состояния, и
 * клиент не должен превращать одно в другое. Ноль — ошибка: «ноль рублей» не
 * бывает, бесплатность выражается отсутствием суммы.
 */
function parseOptionalAmount(
  raw: string,
  field: string,
): { value: number | null; error: null } | { value: null; error: string } {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { value: null, error: null };
  }
  const amount = Number(trimmed);
  if (!Number.isFinite(amount) || amount <= 0) {
    return { value: null, error: `${field} должен быть больше нуля или пустым` };
  }
  return { value: Math.round(amount), error: null };
}
