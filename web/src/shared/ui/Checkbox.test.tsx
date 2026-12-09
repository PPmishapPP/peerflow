import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { useState } from 'react';
import { Checkbox } from './components';

/**
 * Галочка (`BR-WEB-4`).
 *
 * <p>Нативная: клик по подписи переключает, состояние читается экранным
 * диктором. Отдельного обработчика нет — значит, клавиатура работает сама.
 */
function Probe({ initial = false }: { initial?: boolean }) {
  const [checked, setChecked] = useState(initial);
  return (
    <Checkbox
      id="remember"
      label="Запомнить меня"
      checked={checked}
      onChange={(event) => setChecked(event.target.checked)}
    />
  );
}

describe('галочка', () => {
  it('клик по подписи переключает выбор', async () => {
    render(<Probe />);

    const checkbox = screen.getByRole('checkbox', { name: 'Запомнить меня' });
    expect(checkbox).not.toBeChecked();

    await userEvent.click(screen.getByText('Запомнить меня'));

    expect(checkbox).toBeChecked();
  });

  it('пробел с клавиатуры переключает выбор', async () => {
    render(<Probe />);

    const checkbox = screen.getByRole('checkbox', { name: 'Запомнить меня' });
    checkbox.focus();
    await userEvent.keyboard(' ');

    expect(checkbox).toBeChecked();
  });

  it('состояние задаётся снаружи', () => {
    render(<Probe initial />);

    expect(screen.getByRole('checkbox', { name: 'Запомнить меня' })).toBeChecked();
  });
});
