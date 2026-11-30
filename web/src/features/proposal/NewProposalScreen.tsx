import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useSession } from '../../shared/session/SessionProvider';
import { Alert, Button, Field, TextArea, TextInput } from '../../shared/ui/components';
import { ApiError } from '../../shared/api/client';

/**
 * Внесение предложения (`BR-OVER-2`, `BR-BUDGET-2`).
 *
 * <p>Потолок бюджета обязателен: без него сообщество не знает, сколько
 * задача стоит, и голосовать «делаем» бессмысленно. Клиент проверяет то же
 * значение, которое уйдёт на сервер.
 */
export function NewProposalScreen() {
  const { api } = useSession();
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [budget, setBudget] = useState('');
  const [error, setError] = useState<string | null>(null);

  const create = useMutation({
    mutationFn: (input: { title: string; description: string; budget: number }) =>
      api.createProposal(input),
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
    const amount = Number(budget);
    if (!title.trim()) {
      setError('Укажите тему предложения');
      return;
    }
    if (!description.trim()) {
      setError('Опишите, что и зачем делаем');
      return;
    }
    if (!Number.isFinite(amount) || amount <= 0) {
      setError('Потолок бюджета обязателен и должен быть больше нуля');
      return;
    }
    create.mutate({
      title: title.trim(),
      description: description.trim(),
      budget: Math.round(amount),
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
