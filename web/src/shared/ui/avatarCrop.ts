/**
 * Геометрия выбора миниатюры (`BR-WEB-9`).
 *
 * <p>На сервер уходит квадрат: так фото одинаково обрезается во всех карточках,
 * а круглым его делает оформление. Круглая маска на экране ничего не режет —
 * она показывает, как квадрат будет выглядеть в аватаре.
 *
 * <p>Вся арифметика вынесена из компонента: её проверяют тестами без браузера,
 * а `AvatarPicker` только рисует и слушает события.
 */

/** Сторона кадра, который отправляется на сервер. */
export const AVATAR_SIZE = 512;

/** Наименьший масштаб: квадрат вписан в короткую сторону фото. */
export const MIN_ZOOM = 1;

/** Наибольший масштаб: квадрат — четверть короткой стороны. */
export const MAX_ZOOM = 4;

/** Размеры исходного фото. */
export interface CropSource {
  width: number;
  height: number;
}

/**
 * Выбранная область. Центр задан в координатах фото, поэтому при изменении
 * масштаба область остаётся там, куда её поставил человек.
 */
export interface CropState {
  zoom: number;
  centerX: number;
  centerY: number;
}

/** Квадрат в координатах фото. */
export interface CropRect {
  x: number;
  y: number;
  size: number;
}

function clampZoom(zoom: number): number {
  if (!Number.isFinite(zoom)) {
    return MIN_ZOOM;
  }
  return Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, zoom));
}

/** Исходное положение: квадрат по центру, масштаб минимальный. */
export function initialCrop(source: CropSource): CropState {
  return {
    zoom: MIN_ZOOM,
    centerX: source.width / 2,
    centerY: source.height / 2,
  };
}

/** Сторона квадрата в координатах фото — обратна масштабу. */
export function cropSide(source: CropSource, zoom: number): number {
  return Math.min(source.width, source.height) / clampZoom(zoom);
}

/**
 * Держит квадрат внутри фото: за краем картинки была бы пустота, а сервер
 * ждёт целый кадр. Выход за границы и недопустимый масштаб исправляются, а не
 * отклоняются — человек просто не может утащить область за край.
 */
export function clampCrop(source: CropSource, crop: CropState): CropState {
  const zoom = clampZoom(crop.zoom);
  const side = cropSide(source, zoom);
  const half = side / 2;

  const clampAxis = (value: number, extent: number): number => {
    if (!Number.isFinite(value)) {
      return extent / 2;
    }
    // Короткая сторона ровно равна квадрату — двигать нечего.
    if (extent <= side) {
      return extent / 2;
    }
    return Math.min(extent - half, Math.max(half, value));
  };

  return {
    zoom,
    centerX: clampAxis(crop.centerX, source.width),
    centerY: clampAxis(crop.centerY, source.height),
  };
}

/** Сдвиг области на `dx`/`dy` пикселей фото. */
export function moveCrop(source: CropSource, crop: CropState, dx: number, dy: number): CropState {
  return clampCrop(source, {
    ...crop,
    centerX: crop.centerX + dx,
    centerY: crop.centerY + dy,
  });
}

/** Изменение масштаба в `factor` раз вокруг текущего центра. */
export function zoomCrop(source: CropSource, crop: CropState, factor: number): CropState {
  if (!Number.isFinite(factor) || factor <= 0) {
    return clampCrop(source, crop);
  }
  return clampCrop(source, { ...crop, zoom: clampZoom(crop.zoom) * factor });
}

/** Угол рамки, за который тянут, чтобы изменить размер. */
export type CropCorner = 'nw' | 'ne' | 'sw' | 'se';

/**
 * Направление от противоположного угла к тому, за который тянут: тянут за
 * `nw` — рамка растёт влево-вверх, а `se` остаётся на месте.
 */
const CORNER_SIGNS: Record<CropCorner, { x: number; y: number }> = {
  nw: { x: -1, y: -1 },
  ne: { x: 1, y: -1 },
  sw: { x: -1, y: 1 },
  se: { x: 1, y: 1 },
};

/**
 * Размер области по перетаскиванию угла (`BR-WEB-9`).
 *
 * <p>Человек тянет угол внутрь — рамка уменьшается и показывает меньший кусок
 * фото, наружу — увеличивается. Противоположный угол остаётся на месте, а
 * сторона квадрата равна большему из смещений по осям: так рамка слушается
 * курсора и не вытягивается в прямоугольник.
 *
 * <p>`pointerX`/`pointerY` — координаты указателя в пикселях фото, а не экрана:
 * переводить экран в фото должен вызывающий, потому что только он знает, как
 * фото вписано в площадку.
 */
export function resizeCrop(
  source: CropSource,
  crop: CropState,
  corner: CropCorner,
  pointerX: number,
  pointerY: number,
): CropState {
  const rect = cropRect(source, crop);
  const sign = CORNER_SIGNS[corner];
  const anchorX = sign.x < 0 ? rect.x + rect.size : rect.x;
  const anchorY = sign.y < 0 ? rect.y + rect.size : rect.y;

  const short = Math.min(source.width, source.height);
  const smallest = short / MAX_ZOOM;
  const largest = short / MIN_ZOOM;
  // Смещение со знаком: если указатель ушёл за опору, сторона отрицательная и
  // область упирается в предел, а не переворачивается на другую сторону.
  const raw = Math.max((pointerX - anchorX) * sign.x, (pointerY - anchorY) * sign.y);
  const side = Math.min(largest, Math.max(smallest, raw));

  return clampCrop(source, {
    zoom: short / side,
    centerX: anchorX + (sign.x * side) / 2,
    centerY: anchorY + (sign.y * side) / 2,
  });
}

/** Прямоугольник выбранной области — то, что попадает в кадр. */
export function cropRect(source: CropSource, crop: CropState): CropRect {
  const safe = clampCrop(source, crop);
  const size = cropSide(source, safe.zoom);
  return {
    x: safe.centerX - size / 2,
    y: safe.centerY - size / 2,
    size,
  };
}

/** Создаёт холст нужного размера; вынесено, чтобы тест подменил отрисовку. */
function createCanvas(size: number): HTMLCanvasElement {
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  return canvas;
}

function canvasToBlob(canvas: HTMLCanvasElement): Promise<Blob> {
  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => {
      if (blob) {
        resolve(blob);
      } else {
        reject(new Error('Не удалось подготовить миниатюру.'));
      }
    }, 'image/png');
  });
}

/**
 * Вырезает выбранный квадрат и отдаёт готовый файл для отправки.
 *
 * <p>Кадр всегда `AVATAR_SIZE × AVATAR_SIZE`: сервер не масштабирует, значит
 * размер должен быть одинаковым у всех, иначе карточки будут прыгать.
 */
export async function renderAvatarFrame(
  image: CanvasImageSource,
  source: CropSource,
  crop: CropState,
  size: number = AVATAR_SIZE,
): Promise<File> {
  const rect = cropRect(source, crop);
  const canvas = createCanvas(size);
  const context = canvas.getContext('2d');
  if (!context) {
    throw new Error('Браузер не дал холст для миниатюры.');
  }
  context.imageSmoothingEnabled = true;
  context.imageSmoothingQuality = 'high';
  context.drawImage(image, rect.x, rect.y, rect.size, rect.size, 0, 0, size, size);

  const blob = await canvasToBlob(canvas);
  return new File([blob], 'avatar.png', { type: 'image/png' });
}
