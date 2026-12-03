import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeProposal } from '../../test/fakes';
import { NewProposalScreen } from './NewProposalScreen';

/**
 * Внесение предложения (`BR-OVER-2`, `BR-BUDGET-2`): без потолка бюджета
 * форма не отправляется — это же правило проверит сервер.
 */
describe('новое предложение', () => {
  it('без бюджета не отправляет форму', async () => {
    const createProposal = vi.fn();
    renderScreen(<NewProposalScreen />, { api: { createProposal } });

    await userEvent.type(screen.getByLabelText('Тема'), 'Аренда зала');
    await userEvent.type(screen.getByLabelText('Описание'), 'Нужен зал');
    await userEvent.click(screen.getByRole('button', { name: 'Внести предложение' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Потолок бюджета обязателен');
    expect(createProposal).not.toHaveBeenCalled();
  });

  it('нулевой бюджет тоже не проходит', async () => {
    const createProposal = vi.fn();
    renderScreen(<NewProposalScreen />, { api: { createProposal } });

    await userEvent.type(screen.getByLabelText('Тема'), 'Аренда зала');
    await userEvent.type(screen.getByLabelText('Описание'), 'Нужен зал');
    await userEvent.type(screen.getByLabelText(/Потолок бюджета/), '0');
    await userEvent.click(screen.getByRole('button', { name: 'Внести предложение' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('больше нуля');
    expect(createProposal).not.toHaveBeenCalled();
  });

  it('с бюджетом отправляет целое число и уходит в карточку', async () => {
    const createProposal = vi
      .fn()
      .mockResolvedValue(makeProposal({ id: 'new-1', title: 'Аренда зала' }));
    renderScreen(<NewProposalScreen />, { api: { createProposal } });

    await userEvent.type(screen.getByLabelText('Тема'), '  Аренда зала  ');
    await userEvent.type(screen.getByLabelText('Описание'), 'Нужен зал на субботу');
    await userEvent.type(screen.getByLabelText(/Потолок бюджета/), '10000');
    await userEvent.click(screen.getByRole('button', { name: 'Внести предложение' }));

    expect(createProposal).toHaveBeenCalledWith({
      title: 'Аренда зала',
      description: 'Нужен зал на субботу',
      budget: 10_000,
    });
  });

  /**
   * `BR-WORK-1`, `BR-WORK-2`, `BR-BUDGET-11`: вид работы выбирает автор, и от
   * него зависит, чем измеряется стоимость. У постоянной работы поле потолка
   * не просто пустое — его нет вовсе.
   */
  it('у постоянной работы потолка нет, а есть ставка и обязанности', async () => {
    const createProposal = vi.fn().mockResolvedValue(makeProposal({ id: 'new-2' }));
    renderScreen(<NewProposalScreen />, { api: { createProposal } });

    expect(screen.getByLabelText(/Потолок бюджета/)).toBeInTheDocument();

    await userEvent.selectOptions(screen.getByLabelText('Вид работы'), 'Постоянная работа');

    expect(screen.queryByLabelText(/Потолок бюджета/)).not.toBeInTheDocument();
    expect(screen.getByLabelText(/Ставка/)).toBeInTheDocument();
    expect(screen.getByLabelText('Обязанности')).toBeInTheDocument();
    expect(screen.getByLabelText(/Срок/)).toBeInTheDocument();
  });

  it('постоянная работа уходит со ставкой, обязанностями и сроком', async () => {
    const createProposal = vi.fn().mockResolvedValue(makeProposal({ id: 'new-3' }));
    renderScreen(<NewProposalScreen />, { api: { createProposal } });

    await userEvent.type(screen.getByLabelText('Тема'), 'Бухгалтерия');
    await userEvent.type(screen.getByLabelText('Описание'), 'Ведение книг');
    await userEvent.selectOptions(screen.getByLabelText('Вид работы'), 'Постоянная работа');
    await userEvent.type(screen.getByLabelText(/Ставка/), '100');
    await userEvent.type(screen.getByLabelText('Обязанности'), '  Считать взносы  ');
    await userEvent.type(screen.getByLabelText(/Срок/), '2026-12-20');
    await userEvent.click(screen.getByRole('button', { name: 'Внести предложение' }));

    expect(createProposal).toHaveBeenCalledWith({
      kind: 'STANDING',
      title: 'Бухгалтерия',
      description: 'Ведение книг',
      rate: 100,
      duties: 'Считать взносы',
      termEnd: '2026-12-20T00:00:00Z',
    });
  });

  it('бессрочная работа уходит без срока', async () => {
    const createProposal = vi.fn().mockResolvedValue(makeProposal({ id: 'new-4' }));
    renderScreen(<NewProposalScreen />, { api: { createProposal } });

    await userEvent.type(screen.getByLabelText('Тема'), 'Уборка');
    await userEvent.type(screen.getByLabelText('Описание'), 'Общая зона');
    await userEvent.selectOptions(screen.getByLabelText('Вид работы'), 'Постоянная работа');
    await userEvent.type(screen.getByLabelText(/Ставка/), '50');
    await userEvent.type(screen.getByLabelText('Обязанности'), 'Мыть пол');
    await userEvent.click(screen.getByRole('button', { name: 'Внести предложение' }));

    expect(createProposal).toHaveBeenCalledWith(
      expect.objectContaining({ kind: 'STANDING', termEnd: null }),
    );
  });

  it('постоянная работа без обязанностей не отправляется', async () => {
    const createProposal = vi.fn();
    renderScreen(<NewProposalScreen />, { api: { createProposal } });

    await userEvent.type(screen.getByLabelText('Тема'), 'Уборка');
    await userEvent.type(screen.getByLabelText('Описание'), 'Общая зона');
    await userEvent.selectOptions(screen.getByLabelText('Вид работы'), 'Постоянная работа');
    await userEvent.type(screen.getByLabelText(/Ставка/), '50');
    await userEvent.click(screen.getByRole('button', { name: 'Внести предложение' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('обязанности');
    expect(createProposal).not.toHaveBeenCalled();
  });
});
