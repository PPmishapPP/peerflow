import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeProposal, makeProposalImage } from '../../test/fakes';
import { ApiError } from '../../shared/api/client';
import { NewProposalScreen } from './NewProposalScreen';

/**
 * Оформление описания в форме (`BR-FORMAT-5`, `BR-FORMAT-3`, `BR-POLL-2`,
 * `BR-POLL-6`, `BR-WEB-7`).
 *
 * <p>Автор не обязан знать разметку: кнопка вставляет её в место курсора,
 * предпросмотр показывает результат до отправки, а отказ загрузки картинки
 * виден здесь же — набранный текст при этом не теряется.
 */
describe('оформление описания в форме', () => {
  it('кнопка вставляет заголовок в место курсора, а не в конец (BR-FORMAT-5)', async () => {
    renderScreen(<NewProposalScreen />, { api: { createProposal: vi.fn() } });

    const description = screen.getByLabelText('Описание') as HTMLTextAreaElement;
    await userEvent.click(description);
    await userEvent.type(description, 'Начало');
    // Ставим курсор после «Начало» и вставляем заголовок.
    description.setSelectionRange(6, 6);
    description.dispatchEvent(new Event('select', { bubbles: true }));

    await userEvent.click(screen.getByRole('button', { name: 'Заголовок' }));

    await waitFor(() => expect(description.value).toContain('## Заголовок'));
    // Поле остаётся доступным с клавиатуры: фокус вернулся в него.
    expect(description).toHaveFocus();
  });

  it('выделенный текст обрамляется, а не заменяется (BR-FORMAT-5)', async () => {
    renderScreen(<NewProposalScreen />, { api: { createProposal: vi.fn() } });

    const description = screen.getByLabelText('Описание') as HTMLTextAreaElement;
    await userEvent.type(description, 'важное слово');
    description.setSelectionRange(0, 6);
    description.dispatchEvent(new Event('select', { bubbles: true }));

    await userEvent.click(screen.getByRole('button', { name: 'Выделение' }));

    await waitFor(() => expect(description.value).toContain('**важное** слово'));
  });

  it('предпросмотр показывает таблицу до отправки (BR-FORMAT-5)', async () => {
    renderScreen(<NewProposalScreen />, { api: { createProposal: vi.fn() } });

    await userEvent.type(
      screen.getByLabelText('Описание'),
      '| Что | Цена |{enter}| --- | --- |{enter}| Машина | 34500 |',
    );
    await userEvent.click(screen.getByRole('button', { name: 'Предпросмотр' }));

    const preview = await screen.findByLabelText('Предпросмотр описания');
    expect(preview.querySelector('table')).not.toBeNull();
    expect(preview.textContent).toContain('Машина');
  });

  it('загруженная картинка вставляется якорем и сохраняется в тексте (BR-FORMAT-3)', async () => {
    const image = makeProposalImage();
    const uploadProposalImage = vi.fn().mockResolvedValue(image);
    const createProposal = vi.fn().mockResolvedValue(makeProposal({ id: 'new-c' }));
    renderScreen(<NewProposalScreen />, { api: { uploadProposalImage, createProposal } });

    await userEvent.type(screen.getByLabelText('Тема'), 'Пилот кофе');
    await userEvent.type(screen.getByLabelText('Описание'), 'Оплата');
    await userEvent.upload(
      screen.getByLabelText('Файл картинки'),
      new File(['кадр'], 'receipt.png', { type: 'image/png' }),
    );

    await waitFor(() => expect(uploadProposalImage).toHaveBeenCalledOnce());
    const description = screen.getByLabelText('Описание') as HTMLTextAreaElement;
    await waitFor(() => expect(description.value).toContain(`[[image:${image.id}]]`));

    await userEvent.click(screen.getByRole('button', { name: 'Внести предложение' }));

    await waitFor(() =>
      expect(createProposal).toHaveBeenCalledWith(
        expect.objectContaining({ description: expect.stringContaining(`[[image:${image.id}]]`) }),
      ),
    );
  });

  it('отказ загрузки виден, а набранный текст остаётся (BR-WEB-7)', async () => {
    // Тип верный, а сервер файл не принял — например, слишком большой. Отказ
    // сервера должен быть виден до отправки предложения.
    const uploadProposalImage = vi
      .fn()
      .mockRejectedValue(new ApiError(400, 'файл больше 10 МБ'));
    renderScreen(<NewProposalScreen />, { api: { uploadProposalImage } });

    await userEvent.type(screen.getByLabelText('Описание'), 'Текст не должен пропасть');
    await userEvent.upload(
      screen.getByLabelText('Файл картинки'),
      new File(['кадр'], 'huge.png', { type: 'image/png' }),
    );

    expect(await screen.findByRole('alert')).toHaveTextContent('файл больше 10 МБ');
    expect(screen.getByLabelText('Описание')).toHaveValue('Текст не должен пропасть');
  });

  it('опрос с одним вариантом не вставляется, подпись о совещательности видна (BR-POLL-2, BR-POLL-6)', async () => {
    renderScreen(<NewProposalScreen />, { api: { createProposal: vi.fn() } });

    expect(screen.getByText(/опрос совещательный/i)).toBeInTheDocument();

    await userEvent.type(screen.getByLabelText('Вопрос'), 'Какую машину?');
    await userEvent.type(screen.getByLabelText('Вариант 1'), 'Weissgauff');
    await userEvent.click(screen.getByRole('button', { name: 'Вставить опрос в описание' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('не меньше двух вариантов');
    expect(screen.getByLabelText('Описание')).toHaveValue('');
  });

  it('опрос с двумя вариантами вставляется якорем и уходит с описанием (BR-POLL-2)', async () => {
    const createProposal = vi.fn().mockResolvedValue(makeProposal({ id: 'new-p' }));
    renderScreen(<NewProposalScreen />, { api: { createProposal } });

    await userEvent.type(screen.getByLabelText('Тема'), 'Пилот кофе');
    await userEvent.type(screen.getByLabelText('Описание'), 'Выбор машины:');
    await userEvent.type(screen.getByLabelText('Вопрос'), 'Какую машину?');
    await userEvent.type(screen.getByLabelText('Вариант 1'), 'Weissgauff');
    await userEvent.type(screen.getByLabelText('Вариант 2'), 'Другая');
    await userEvent.click(screen.getByRole('button', { name: 'Вставить опрос в описание' }));

    const description = screen.getByLabelText('Описание') as HTMLTextAreaElement;
    await waitFor(() => expect(description.value).toMatch(/\[\[poll:[A-Za-z0-9_-]+]]/));

    await userEvent.click(screen.getByRole('button', { name: 'Внести предложение' }));

    await waitFor(() =>
      expect(createProposal).toHaveBeenCalledWith(
        expect.objectContaining({
          polls: [
            {
              key: expect.stringMatching(/^poll\d+$/),
              question: 'Какую машину?',
              options: ['Weissgauff', 'Другая'],
            },
          ],
        }),
      ),
    );
  });
});
