import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { Alert, Avatar, Button, Chip, Field, TextInput } from './components';

/**
 * Базовые элементы (`BR-WEB-2`): у каждого действия есть доступное имя, фокус
 * берётся клавиатурой, а подпись поля связана с самим полем — иначе экранный
 * диктор читает «поле ввода» без названия.
 */
describe('элементы интерфейса', () => {
  it('кнопка получает фокус и нажимается с клавиатуры', async () => {
    const onClick = vi.fn();
    render(<Button onClick={onClick}>Внести предложение</Button>);

    await userEvent.tab();
    expect(screen.getByRole('button', { name: 'Внести предложение' })).toHaveFocus();

    await userEvent.keyboard('{Enter}');
    expect(onClick).toHaveBeenCalledOnce();
  });

  it('поле связано с подписью и подсказкой', () => {
    render(
      <Field id="budget" label="Потолок бюджета" hint="Больше нуля">
        {({ id, describedBy }) => <TextInput id={id} aria-describedby={describedBy} />}
      </Field>,
    );

    const input = screen.getByLabelText('Потолок бюджета');
    expect(input).toBeInTheDocument();
    expect(input.getAttribute('aria-describedby')).toBe('budget-hint');
    expect(screen.getByText('Больше нуля')).toHaveAttribute('id', 'budget-hint');
  });

  it('переключатель сообщает состояние через `aria-pressed`', async () => {
    const onClick = vi.fn();
    render(
      <div>
        <Chip active onClick={onClick}>
          По делу
        </Chip>
        <Chip active={false} onClick={onClick}>
          Новые
        </Chip>
      </div>,
    );

    const active = screen.getByRole('button', { name: 'По делу' });
    expect(active).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'Новые' })).toHaveAttribute('aria-pressed', 'false');

    await userEvent.click(active);
    expect(onClick).toHaveBeenCalledOnce();
  });

  it('аватар не дублирует имя для диктора, но показывает инициалы', () => {
    render(<Avatar name="Анна Петрова" />);

    expect(screen.getByText('АП')).toBeInTheDocument();
    expect(screen.getByText('АП').closest('[aria-hidden="true"]')).not.toBeNull();
  });

  it('ошибка объявлена как `alert`, сообщение — как `status`', () => {
    render(
      <div>
        <Alert tone="error">Не сохранилось</Alert>
        <Alert>Черновик сохранён</Alert>
      </div>,
    );

    expect(screen.getByRole('alert')).toHaveTextContent('Не сохранилось');
    expect(screen.getByRole('status')).toHaveTextContent('Черновик сохранён');
  });
});
