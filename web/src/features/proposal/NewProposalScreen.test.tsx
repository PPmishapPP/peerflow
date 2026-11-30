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
});
