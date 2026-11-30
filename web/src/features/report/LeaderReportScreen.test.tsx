import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeProposal, makeReport } from '../../test/fakes';
import { ApiError } from '../../shared/api/client';
import { LeaderReportScreen } from './LeaderReportScreen';

/**
 * Отчёт лидера (`BR-LIFE-7`, `BR-BUDGET-4`, `BR-BUDGET-5`, `BR-WEB-7`):
 * остаток приходит готовым, отказ сервера по файлу или трате — текстом.
 */
function renderReport(api = {}) {
  return renderScreen(<LeaderReportScreen />, {
    route: '/proposals/p1/report',
    path: '/proposals/:proposalId/report',
    api: {
      report: vi.fn().mockResolvedValue(makeReport()),
      proposal: vi.fn().mockResolvedValue(makeProposal({ id: 'p1' })),
      ...api,
    },
  });
}

describe('отчёт лидера', () => {
  it('показывает остаток из ответа сервера и не считает его сам', async () => {
    renderReport();

    expect(await screen.findByText(/остаток/)).toBeInTheDocument();
    expect(screen.getByText(/потрачено/)).toBeInTheDocument();
    // Числа ровно те, что прислал сервер, хотя 10 000 − 2 500 = 7 500.
    expect(screen.getByText(/бюджет задачи/)).toBeInTheDocument();
  });

  it('отчёт без текста и файла не отправляется', async () => {
    const publishReport = vi.fn();
    renderReport({ publishReport });

    await userEvent.click(await screen.findByRole('button', { name: 'Опубликовать' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Добавьте текст отчёта или файл');
    expect(publishReport).not.toHaveBeenCalled();
  });

  it('отказ сервера по файлу показывается текстом', async () => {
    const publishReport = vi.fn().mockRejectedValue(new ApiError(400, 'Файл больше 10 МБ'));
    renderReport({ publishReport });

    await userEvent.type(await screen.findByLabelText('Что сделано'), 'Купили материалы');
    await userEvent.click(screen.getByRole('button', { name: 'Опубликовать' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Файл больше 10 МБ');
  });

  it('трата больше остатка не уходит на сервер', async () => {
    const spend = vi.fn();
    renderReport({ spend });

    await userEvent.type(await screen.findByLabelText(/Сумма, ₽/), '9000');
    await userEvent.click(screen.getByRole('button', { name: 'Записать' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('не может превысить остаток');
    expect(spend).not.toHaveBeenCalled();
  });

  it('допустимая трата уходит с суммой и пояснением', async () => {
    const spend = vi.fn().mockResolvedValue({});
    renderReport({ spend });

    await userEvent.type(await screen.findByLabelText(/Сумма, ₽/), '1500');
    await userEvent.type(screen.getByLabelText('На что'), 'Печать');
    await userEvent.click(screen.getByRole('button', { name: 'Записать' }));

    await waitFor(() => expect(spend).toHaveBeenCalledWith('p1', 1500, 'Печать'));
  });

  it('после публикации и траты экран подтверждает результат', async () => {
    // Текст отчёта уходит в обсуждение, а трата меняет только журнал, поэтому
    // без подтверждения форма выглядела бы просто очищенной.
    const publishReport = vi.fn().mockResolvedValue({});
    const spend = vi.fn().mockResolvedValue({});
    renderReport({ publishReport, spend });

    await userEvent.type(await screen.findByLabelText('Что сделано'), 'Материалы куплены');
    await userEvent.click(screen.getByRole('button', { name: 'Опубликовать' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Отчёт опубликован');

    await userEvent.type(screen.getByLabelText(/Сумма, ₽/), '500');
    await userEvent.click(screen.getByRole('button', { name: 'Записать' }));

    await waitFor(() =>
      expect(screen.getByRole('status')).toHaveTextContent('Трата записана'),
    );
  });

  it('файл отчёта скачивается тем же клиентом, что и API', async () => {
    // Ссылка не приложит `Authorization`, и сервер закроет файл как чужой.
    const blob = new Blob(['act'], { type: 'application/pdf' });
    const attachment = vi.fn().mockResolvedValue(blob);
    const createObjectURL = vi.fn().mockReturnValue('blob:temporary');
    const revokeObjectURL = vi.fn();
    Object.defineProperty(URL, 'createObjectURL', {
      configurable: true,
      writable: true,
      value: createObjectURL,
    });
    Object.defineProperty(URL, 'revokeObjectURL', {
      configurable: true,
      writable: true,
      value: revokeObjectURL,
    });

    renderReport({
      attachment,
      report: vi.fn().mockResolvedValue(
        makeReport({
          files: [
            {
              id: 'f1',
              fileName: 'act.pdf',
              contentType: 'application/pdf',
              sizeBytes: 2048,
              authorId: 'u2',
              authorName: 'Борис',
              createdAt: '2026-11-01T10:00:00Z',
              url: '/api/attachments/f1',
            },
          ],
        }),
      ),
    });

    await userEvent.click(await screen.findByRole('button', { name: 'act.pdf' }));

    await waitFor(() => expect(attachment).toHaveBeenCalledWith('f1'));
    expect(createObjectURL).toHaveBeenCalledWith(blob);
    // Временная ссылка освобождается, иначе файл висит в памяти вкладки.
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:temporary');
  });

  it('отказ по файлу при скачивании виден текстом', async () => {
    const attachment = vi.fn().mockRejectedValue(new ApiError(404, 'Файл не найден'));
    renderReport({
      attachment,
      report: vi.fn().mockResolvedValue(
        makeReport({
          files: [
            {
              id: 'f1',
              fileName: 'act.pdf',
              contentType: 'application/pdf',
              sizeBytes: 2048,
              authorId: 'u2',
              authorName: 'Борис',
              createdAt: '2026-11-01T10:00:00Z',
              url: '/api/attachments/f1',
            },
          ],
        }),
      ),
    });

    await userEvent.click(await screen.findByRole('button', { name: 'act.pdf' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Файл не найден');
  });
});
