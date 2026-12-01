import { fireEvent, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { AvatarPicker } from './AvatarPicker';

/**
 * jsdom не считает раскладку: без подмены `getBoundingClientRect` площадка
 * имеет нулевой размер, и жест не во что перевести. Возвращаем ей 400×400 —
 * этого достаточно, чтобы масштаб отображения стал ненулевым.
 */
function withSurfaceSize(size = 400) {
  const original = HTMLElement.prototype.getBoundingClientRect;
  HTMLElement.prototype.getBoundingClientRect = function patched() {
    const rect = original.call(this);
    if (this.classList?.contains('avatar-surface')) {
      return {
        ...rect,
        width: size,
        height: size,
        top: 0,
        left: 0,
        right: size,
        bottom: size,
        x: 0,
        y: 0,
        toJSON: () => ({}),
      } as DOMRect;
    }
    return rect;
  };
  return () => {
    HTMLElement.prototype.getBoundingClientRect = original;
  };
}

/**
 * Событие указателя с координатами. `fireEvent.pointerMove` в jsdom не
 * переносит `clientX`/`pointerId`, поэтому собираем событие вручную.
 */
function pointer(type: string, target: Element, init: Record<string, number>) {
  const event = new Event(type, { bubbles: true, cancelable: true });
  Object.assign(event, init);
  fireEvent(target, event);
}

/**
 * Выбор миниатюры (`BR-WEB-9`).
 *
 * <p>Проверяется то, что видит человек: после выбора файла появляется область
 * с кругом-предпросмотром, стрелки и «+» двигают и масштабируют её, не-картинка
 * отклоняется с объяснением, а «Убрать фото» возвращает `null` — фото
 * необязательно.
 */
function uploadPng(user: ReturnType<typeof userEvent.setup>) {
  const file = new File(['photo'], 'me.png', { type: 'image/png' });
  return user.upload(screen.getByLabelText('Фото'), file);
}

describe('выбор миниатюры', () => {
  it('после выбора фото показывает область с предпросмотром', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    renderScreen(<AvatarPicker onChange={onChange} />);

    await uploadPng(user);

    expect(
      await screen.findByRole('group', { name: 'Выбор области миниатюры' }),
    ).toBeInTheDocument();
    expect(screen.getByAltText('Выбранное фото')).toBeInTheDocument();
    expect(
      screen.getByText('Так миниатюра будет выглядеть в карточках.'),
    ).toBeInTheDocument();
    // Готовый кадр отдан родителю: отправлять на сервер будет он.
    await waitFor(() => expect(onChange).toHaveBeenCalled());
    expect(onChange.mock.calls.at(-1)?.[0]).toBeInstanceOf(File);
  });

  it('стрелки и масштаб меняют кадр', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    renderScreen(<AvatarPicker onChange={onChange} />);

    await uploadPng(user);
    const surface = await screen.findByRole('group', { name: 'Выбор области миниатюры' });
    await waitFor(() => expect(onChange).toHaveBeenCalled());

    const before = onChange.mock.calls.length;
    surface.focus();
    await user.keyboard('{ArrowLeft}{ArrowRight}{+}{-}');

    // Каждое движение — новый кадр: иначе человек сохранил бы старую область.
    await waitFor(() => expect(onChange.mock.calls.length).toBeGreaterThan(before));
  });

  it('перетаскивание мышью меняет область и кадр', async () => {
    const restore = withSurfaceSize();
    try {
      const user = userEvent.setup();
      const onChange = vi.fn();
      renderScreen(<AvatarPicker onChange={onChange} />);

      await uploadPng(user);
      const surface = await screen.findByRole('group', { name: 'Выбор области миниатюры' });
      await waitFor(() => expect(onChange).toHaveBeenCalled());

      // При минимальном масштабе область занимает весь кадр, и сдвигать её некуда:
      // сначала приближаем, чтобы у перетаскивания был запас.
      fireEvent.wheel(surface, { deltaY: -100, bubbles: true, cancelable: true });
      fireEvent.wheel(surface, { deltaY: -100, bubbles: true, cancelable: true });
      const before = onChange.mock.calls.length;

      pointer('pointerdown', surface, { pointerId: 1, clientX: 200, clientY: 200 });
      pointer('pointermove', surface, { pointerId: 1, clientX: 240, clientY: 210 });

      await waitFor(() => expect(onChange.mock.calls.length).toBeGreaterThan(before));
    } finally {
      restore();
    }
  });

  it('колесо не меняет размер, а прокручивает страницу', async () => {
    const restore = withSurfaceSize();
    try {
      const user = userEvent.setup();
      const onChange = vi.fn();
      renderScreen(<AvatarPicker onChange={onChange} />);

      await uploadPng(user);
      const surface = await screen.findByRole('group', { name: 'Выбор области миниатюры' });
      await waitFor(() => expect(onChange).toHaveBeenCalled());
      const before = onChange.mock.calls.length;

      const wheel = new Event('wheel', { bubbles: true, cancelable: true });
      Object.assign(wheel, { deltaY: -100 });
      fireEvent(surface, wheel);

      // Прокрутка страницы над фото — ожидаемое поведение (`BR-WEB-9`).
      expect(wheel.defaultPrevented).toBe(false);
      await new Promise((resolve) => setTimeout(resolve, 20));
      expect(onChange.mock.calls.length).toBe(before);
    } finally {
      restore();
    }
  });

  it('перетаскивание угла меняет размер области', async () => {
    const restore = withSurfaceSize(400);
    try {
      const user = userEvent.setup();
      const onChange = vi.fn();
      renderScreen(<AvatarPicker onChange={onChange} />);

      await uploadPng(user);
      const surface = await screen.findByRole('group', { name: 'Выбор области миниатюры' });
      await waitFor(() => expect(onChange).toHaveBeenCalled());

      const crop = surface.querySelector('.avatar-crop') as HTMLElement;
      const before = parseFloat(crop.style.width);
      const handle = surface.querySelector('[data-corner="se"]') as HTMLElement;
      expect(handle).not.toBeNull();

      pointer('pointerdown', handle, { pointerId: 3, clientX: 320, clientY: 320 });
      pointer('pointermove', handle, { pointerId: 3, clientX: 240, clientY: 240 });
      pointer('pointerup', handle, { pointerId: 3, clientX: 240, clientY: 240 });

      // Внутрь — кадр меньше: тянем угол к центру.
      await waitFor(() => expect(parseFloat(crop.style.width)).toBeLessThan(before));
    } finally {
      restore();
    }
  });

  it('перетаскивание середины двигает область, а не меняет размер', async () => {
    const restore = withSurfaceSize(400);
    try {
      const user = userEvent.setup();
      const onChange = vi.fn();
      renderScreen(<AvatarPicker onChange={onChange} />);

      await uploadPng(user);
      const surface = await screen.findByRole('group', { name: 'Выбор области миниатюры' });
      await waitFor(() => expect(onChange).toHaveBeenCalled());

      // Приближаем: при минимальном масштабе область занимает весь кадр,
      // и сдвигать её некуда.
      surface.focus();
      await user.keyboard('{+}{+}');
      const crop = surface.querySelector('.avatar-crop') as HTMLElement;
      const beforeLeft = parseFloat(crop.style.left);
      const beforeWidth = parseFloat(crop.style.width);

      pointer('pointerdown', surface, { pointerId: 4, clientX: 200, clientY: 200 });
      pointer('pointermove', surface, { pointerId: 4, clientX: 240, clientY: 210 });
      pointer('pointerup', surface, { pointerId: 4, clientX: 240, clientY: 210 });

      await waitFor(() => expect(parseFloat(crop.style.left)).not.toBe(beforeLeft));
      // Размер не тронут: за середину двигают, за угол — растягивают.
      expect(parseFloat(crop.style.width)).toBeCloseTo(beforeWidth, 3);
    } finally {
      restore();
    }
  });

  it('подсказок о том, как двигать область, нет', async () => {
    const user = userEvent.setup();
    renderScreen(<AvatarPicker onChange={vi.fn()} />);

    await uploadPng(user);
    await screen.findByRole('group', { name: 'Выбор области миниатюры' });

    expect(screen.queryByText(/Двигайте область/)).not.toBeInTheDocument();
    expect(screen.queryByText(/Масштаб — колесо/)).not.toBeInTheDocument();
    expect(screen.queryByText(/Масштаб: от/)).not.toBeInTheDocument();
  });

  it('щипок двумя пальцами меняет масштаб области', async () => {
    const restore = withSurfaceSize();
    try {
      const user = userEvent.setup();
      const onChange = vi.fn();
      renderScreen(<AvatarPicker onChange={onChange} />);

      await uploadPng(user);
      const surface = await screen.findByRole('group', { name: 'Выбор области миниатюры' });
      await waitFor(() => expect(onChange).toHaveBeenCalled());
      const before = onChange.mock.calls.length;

      pointer('pointerdown', surface, { pointerId: 1, clientX: 100, clientY: 100 });
      pointer('pointerdown', surface, { pointerId: 2, clientX: 200, clientY: 100 });
      pointer('pointermove', surface, { pointerId: 2, clientX: 260, clientY: 100 });

      await waitFor(() => expect(onChange.mock.calls.length).toBeGreaterThan(before));
    } finally {
      restore();
    }
  });

  it('не-изображение отклоняется с понятной причиной', async () => {
    // `applyAccept: false` — проверяем свою проверку, а не фильтр поля.
    const user = userEvent.setup({ applyAccept: false });
    const onChange = vi.fn();
    renderScreen(<AvatarPicker onChange={onChange} />);

    await user.upload(
      screen.getByLabelText('Фото'),
      new File(['text'], 'заметка.txt', { type: 'text/plain' }),
    );

    expect(
      await screen.findByText('Это не изображение — выберите png, jpg или webp.'),
    ).toBeInTheDocument();
    expect(screen.queryByRole('group', { name: 'Выбор области миниатюры' })).not.toBeInTheDocument();
  });

  it('«Убрать фото» возвращает пустое значение', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    renderScreen(<AvatarPicker onChange={onChange} />);

    await uploadPng(user);
    await screen.findByRole('group', { name: 'Выбор области миниатюры' });

    await user.click(screen.getByRole('button', { name: 'Убрать фото' }));

    expect(onChange.mock.calls.at(-1)?.[0]).toBeNull();
    expect(screen.queryByRole('group', { name: 'Выбор области миниатюры' })).not.toBeInTheDocument();
  });

  it('в занятом состоянии поле недоступно', async () => {
    renderScreen(<AvatarPicker onChange={vi.fn()} disabled />);

    // `waitFor` заодно гасит асинхронную инициализацию сессии в провайдере.
    await waitFor(() => expect(screen.getByLabelText('Фото')).toBeDisabled());
  });

  it('без измеренной площадки фото всё равно видно, а не серый прямоугольник', async () => {
    const user = userEvent.setup();
    renderScreen(<AvatarPicker onChange={vi.fn()} />);

    // jsdom не считает раскладку: размер площадки нулевой. Раньше масштаб
    // становился нулём, фото и рамка сжимались в точку, и тёмная тень рамки
    // заливала площадку ровным серым — человек не видел ни фото, ни области.
    await uploadPng(user);

    const surface = await screen.findByRole('group', { name: 'Выбор области миниатюры' });
    const image = screen.getByAltText('Выбранное фото');
    expect(parseFloat(image.style.width)).toBeGreaterThan(0);
    expect(parseFloat(image.style.height)).toBeGreaterThan(0);
    // Затемнение рамки включается только на измеренной площадке.
    expect(surface).not.toHaveAttribute('data-ready');
  });
});
