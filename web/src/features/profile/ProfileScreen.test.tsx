import { screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { renderScreen } from '../../test/render';
import { makeMyLegitimacy } from '../../test/fakes';
import { ProfileScreen } from './ProfileScreen';

/**
 * Профиль (`BR-REP-2`, `BR-LEGIT-3`, `BR-WEB-3`): репутация и передачи
 * доверия приходят одним ответом; «доверие у себя» — не пустой экран.
 */
describe('профиль', () => {
  it('показывает имя, логин и репутацию', async () => {
    renderScreen(<ProfileScreen />, {
      api: { myLegitimacy: vi.fn().mockResolvedValue(makeMyLegitimacy({ reputation: 6 })) },
    });

    expect(await screen.findByText('6')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Анна' })).toBeInTheDocument();
    expect(screen.getByText('@anna')).toBeInTheDocument();
  });

  it('пустая передача доверия подписана, а не выглядит ошибкой', async () => {
    renderScreen(<ProfileScreen />, {
      api: { myLegitimacy: vi.fn().mockResolvedValue(makeMyLegitimacy({ delegations: [] })) },
    });

    expect(
      await screen.findByText(/доверие осталось у вас — вы голосуете своей долей сами/),
    ).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('передача доверия по задаче ведёт в эту задачу', async () => {
    renderScreen(<ProfileScreen />, {
      api: {
        myLegitimacy: vi.fn().mockResolvedValue(
          makeMyLegitimacy({
            delegations: [
              {
                proposalId: 'p7',
                proposalTitle: 'Аренда зала',
                candidateId: 'u2',
                candidateName: 'Борис',
              },
            ],
          }),
        ),
      },
    });

    const link = await screen.findByRole('link', { name: 'Аренда зала' });
    expect(link).toHaveAttribute('href', '/proposals/p7');
    expect(screen.getByText('передано: Борис')).toBeInTheDocument();
    expect(screen.queryByText(/доверие осталось у вас/)).not.toBeInTheDocument();
  });

  it('ошибка загрузки не стирает карточку профиля', async () => {
    renderScreen(<ProfileScreen />, {
      api: { myLegitimacy: vi.fn().mockRejectedValue(new Error('сеть')) },
    });

    expect(await screen.findByText(/Не удалось загрузить передачи доверия/)).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Анна' })).toBeInTheDocument();
  });
});
