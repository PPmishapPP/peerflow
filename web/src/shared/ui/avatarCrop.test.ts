import { describe, expect, it } from 'vitest';
import {
  AVATAR_SIZE,
  MAX_ZOOM,
  MIN_ZOOM,
  cropRect,
  cropSide,
  initialCrop,
  moveCrop,
  resizeCrop,
  zoomCrop,
} from './avatarCrop';

/**
 * Геометрия миниатюры (`BR-WEB-9`).
 *
 * <p>На сервер уходит квадрат, поэтому вся арифметика проверяется здесь: если
 * квадрат вылезет за фото, человек получит пустую полосу по краю аватара, и
 * заметит это уже в карточке, а не в пикере.
 */
describe('выбор миниатюры', () => {
  const landscape = { width: 1200, height: 800 };
  const portrait = { width: 800, height: 1200 };

  it('начинает с центра фото и минимального масштаба', () => {
    expect(initialCrop(landscape)).toEqual({ zoom: MIN_ZOOM, centerX: 600, centerY: 400 });
  });

  it('при минимальном масштабе квадрат вписан в короткую сторону', () => {
    // Короткая сторона 800: ровно столько и попадает в кадр.
    expect(cropSide(landscape, MIN_ZOOM)).toBe(800);
    expect(cropSide(portrait, MIN_ZOOM)).toBe(800);
  });

  it('при наибольшем масштабе квадрат — четверть короткой стороны', () => {
    expect(cropSide(landscape, MAX_ZOOM)).toBe(200);
  });

  it('масштаб вне границ подтягивается к ближайшей границе', () => {
    expect(cropSide(landscape, 0.1)).toBe(800);
    expect(cropSide(landscape, 100)).toBe(200);
    expect(cropSide(landscape, Number.NaN)).toBe(800);
  });

  it('область не выходит за край фото: сдвиг ограничен', () => {
    const crop = initialCrop(landscape);
    const moved = moveCrop(landscape, crop, -10_000, -10_000);
    expect(moved.centerX).toBe(400);
    expect(moved.centerY).toBe(400);

    const other = moveCrop(landscape, crop, 10_000, 10_000);
    expect(other.centerX).toBe(800);
    expect(other.centerY).toBe(400);
  });

  it('по короткой стороне двигать нечего при минимальном масштабе', () => {
    const crop = initialCrop(landscape);
    const moved = moveCrop(landscape, crop, 0, 200);
    expect(moved.centerY).toBe(400);
  });

  it('масштаб вокруг центра оставляет центр на месте', () => {
    const crop = initialCrop(landscape);
    const zoomed = zoomCrop(landscape, crop, 2);
    expect(zoomed.zoom).toBe(2);
    expect(zoomed.centerX).toBe(600);
    expect(zoomed.centerY).toBe(400);
  });

  it('нечисловой коэффициент масштаба ничего не ломает', () => {
    const crop = initialCrop(landscape);
    expect(zoomCrop(landscape, crop, Number.NaN)).toEqual(crop);
    expect(zoomCrop(landscape, crop, 0)).toEqual(crop);
  });

  it('кадр — квадрат внутри фото', () => {
    const rect = cropRect(landscape, initialCrop(landscape));
    expect(rect.size).toBe(800);
    expect(rect.x).toBe(200);
    expect(rect.y).toBe(0);
  });

  it('кадр при максимальном масштабе тоже остаётся внутри фото', () => {
    const rect = cropRect(landscape, { zoom: MAX_ZOOM, centerX: 600, centerY: 400 });
    expect(rect).toEqual({ x: 500, y: 300, size: 200 });
  });

  it('размер готового кадра одинаков у всех', () => {
    expect(AVATAR_SIZE).toBe(512);
  });
});

/**
 * Размер области углом (`BR-WEB-9`).
 *
 * <p>Человек тянет угол рамки: внутрь — кадр меньше, наружу — больше.
 * Противоположный угол служит опорой и не сдвигается, иначе рамка «убегала» бы
 * из-под курсора.
 */
describe('размер области углом', () => {
  const landscape = { width: 1200, height: 800 };

  it('тянут за угол внутрь — область уменьшается', () => {
    const crop = initialCrop(landscape);
    // Рамка на весь кадр: угол `se` — в точке (1000, 800). Тянем его к центру.
    const resized = resizeCrop(landscape, crop, 'se', 700, 500);

    expect(cropSide(landscape, resized.zoom)).toBeLessThan(cropSide(landscape, crop.zoom));
    expect(resized.zoom).toBeGreaterThan(MIN_ZOOM);
  });

  it('тянут за угол наружу — область растёт и упирается в край фото', () => {
    const crop = { zoom: 2, centerX: 600, centerY: 400 };
    const resized = resizeCrop(landscape, crop, 'se', 1900, 1500);

    // Больше короткой стороны фото кадр не бывает: за краем была бы пустота.
    expect(cropSide(landscape, resized.zoom)).toBe(800);
    expect(resized.zoom).toBe(MIN_ZOOM);
    // Кадр вписан в фото целиком, даже если указатель ушёл далеко за край.
    expect(cropRect(landscape, resized)).toEqual({ x: 400, y: 0, size: 800 });
  });

  it('противоположный угол остаётся на месте', () => {
    const crop = { zoom: 2, centerX: 600, centerY: 400 };
    const before = cropRect(landscape, crop);

    // Тянем `se`, значит опора — `nw`.
    const resized = resizeCrop(landscape, crop, 'se', before.x + 300, before.y + 300);
    const after = cropRect(landscape, resized);

    expect(after.x).toBeCloseTo(before.x, 5);
    expect(after.y).toBeCloseTo(before.y, 5);
    expect(after.size).toBeCloseTo(300, 5);
  });

  it('тянут за левый верхний угол — опора справа внизу', () => {
    const crop = { zoom: 2, centerX: 600, centerY: 400 };
    const before = cropRect(landscape, crop);

    const resized = resizeCrop(landscape, crop, 'nw', before.x + 200, before.y + 200);
    const after = cropRect(landscape, resized);

    expect(after.x + after.size).toBeCloseTo(before.x + before.size, 5);
    expect(after.y + after.size).toBeCloseTo(before.y + before.size, 5);
    expect(after.size).toBeCloseTo(200, 5);
  });

  it('область остаётся квадратной и не выходит за фото', () => {
    const crop = initialCrop(landscape);
    const points: Array<[number, number]> = [
      [-500, -500],
      [5000, 5000],
      [600, 400],
    ];
    for (const corner of ['nw', 'ne', 'sw', 'se'] as const) {
      for (const [x, y] of points) {
        const rect = cropRect(landscape, resizeCrop(landscape, crop, corner, x, y));
        expect(rect.x).toBeGreaterThanOrEqual(0);
        expect(rect.y).toBeGreaterThanOrEqual(0);
        expect(rect.x + rect.size).toBeLessThanOrEqual(landscape.width + 1e-6);
        expect(rect.y + rect.size).toBeLessThanOrEqual(landscape.height + 1e-6);
      }
    }
  });

  it('не тянет область меньше допустимого', () => {
    const crop = initialCrop(landscape);
    // Тянем почти в точку опоры: дальше предела `MAX_ZOOM` не уменьшается.
    const resized = resizeCrop(landscape, crop, 'se', 201, 1);

    expect(cropSide(landscape, resized.zoom)).toBe(800 / MAX_ZOOM);
    expect(resized.zoom).toBe(MAX_ZOOM);
  });
});
