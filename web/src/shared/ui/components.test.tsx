import { fireEvent, render, screen } from '@testing-library/react';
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

  it('размер аватара задаётся местом показа, а не самым мелким вариантом', () => {
    // `BR-WEB-12`: фото должно быть различимым — 40 px в карточке, 32 px в
    // плотной строке и 72 px в шапке профиля.
    const { rerender } = render(<Avatar name="Анна Петрова" />);
    expect(screen.getByText('АП').className).toBe('avatar');

    rerender(<Avatar name="Анна Петрова" size="sm" />);
    expect(screen.getByText('АП').className).toBe('avatar avatar-sm');

    rerender(<Avatar name="Анна Петрова" size="lg" />);
    expect(screen.getByText('АП').className).toBe('avatar avatar-lg');
  });

  it('фото показывается на любой ступени размера', () => {
    const { rerender } = render(<Avatar name="Анна Петрова" src="blob:avatar" size="lg" />);
    expect(document.querySelector('.avatar.avatar-lg .avatar-image')).not.toBeNull();

    rerender(<Avatar name="Анна Петрова" src="blob:avatar" size="sm" />);
    expect(document.querySelector('.avatar.avatar-sm .avatar-image')).not.toBeNull();
  });

  it('фото есть — аватар показывает снимок вместо инициалов', () => {
    render(<Avatar name="Анна Петрова" src="blob:avatar" />);

    const image = document.querySelector('.avatar-image');
    expect(image).not.toBeNull();
    expect(image?.getAttribute('src')).toBe('blob:avatar');
    // Подпись пустая: имя рядом читает диктор, дублировать его не нужно.
    expect(image?.getAttribute('alt')).toBe('');
    expect(screen.queryByText('АП')).toBeNull();
  });

  it('фото не прочиталось — аватар откатывается на инициалы', () => {
    render(<Avatar name="Анна Петрова" src="blob:broken" />);

    const image = document.querySelector('.avatar-image');
    expect(image).not.toBeNull();
    fireEvent.error(image as Element);

    expect(screen.queryByText('АП')).not.toBeNull();
    expect(document.querySelector('.avatar-image')).toBeNull();
  });

  it('сменилось фото — прежний отказ не переносится на новую ссылку', () => {
    const { rerender } = render(<Avatar name="Анна Петрова" src="blob:broken" />);

    fireEvent.error(document.querySelector('.avatar-image') as Element);
    expect(document.querySelector('.avatar-image')).toBeNull();

    rerender(<Avatar name="Анна Петрова" src="blob:fresh" />);

    expect(document.querySelector('.avatar-image')?.getAttribute('src')).toBe('blob:fresh');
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
