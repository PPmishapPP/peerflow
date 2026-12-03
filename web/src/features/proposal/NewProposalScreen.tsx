import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, Field, TextArea, TextInput } from '../../shared/ui/components';
import { ApiError } from '../../shared/api/client';
import type { CreateProposalInput, WorkKind } from '../../shared/api/types';

/** Вид работы словами для человека (`BR-WORK-1`). */
const kindOptions: Array<{ value: WorkKind; label: string }> = [
  { value: 'ONE_OFF', label: 'Разовая задача' },
  { value: 'STANDING', label: 'Постоянная работа' },
];

/**
 * Внесение предложения (`BR-OVER-2`, `BR-BUDGET-2`, `BR-WORK-1`,
 * `BR-WORK-2`, `BR-BUDGET-11`).
 *
 * <p>Автор выбирает вид работы, и от этого зависит вся стоимость
 * (`BR-WORK-1`). У разовой работы обязателен потолок бюджета: без него
 * сообщество не знает, сколько задача стоит, и голосовать «делаем»
 * бессмысленно. У постоянной потолка нет вовсе — вместо него ставка в сутки,
 * обязанности и срок (`BR-WORK-2`, `BR-BUDGET-11`); поле потолка при этом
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
  const [rate, setRate] = useState('');
  const [duties, setDuties] = useState('');
  const [termEnd, setTermEnd] = useState('');
  const [error, setError] = useState<string | null>(null);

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
      const amount = Number(budget);
      if (!Number.isFinite(amount) || amount <= 0) {
        setError('Потолок бюджета обязателен и должен быть больше нуля');
        return;
      }
      create.mutate({
        title: title.trim(),
        description: description.trim(),
        budget: Math.round(amount),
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
    create.mutate({
      kind: 'STANDING',
      title: title.trim(),
      description: description.trim(),
      rate: Math.round(daily),
      duties: duties.trim(),
      // Дата без времени — полночь UTC: срок у работы дневной, а не часовой.
      termEnd: termEnd ? `${termEnd}T00:00:00Z` : null,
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
        <Field id="proposal-description" label="Описание" hint="Что и зачем делаем">
          {({ id }) => (
            <TextArea
              id={id}
              name="description"
              value={description}
              onChange={(event) => setDescription(event.target.value)}
            />
          )}
        </Field>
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
            hint="Больше этой суммы задача стоить не может; сообщество утверждает потолок вместе с решением"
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
