import { useCallback, useEffect, useRef, useState } from 'react';
import type { ChangeEvent, KeyboardEvent, PointerEvent as ReactPointerEvent } from 'react';
import { Button, Field, TextInput } from './components';
import {
  cropRect,
  cropSide,
  initialCrop,
  moveCrop,
  renderAvatarFrame,
  resizeCrop,
  zoomCrop,
} from './avatarCrop';
import type { CropCorner, CropState } from './avatarCrop';

/**
 * Выбор миниатюры (`BR-WEB-9`).
 *
 * <p>Человек выбирает квадратную область, внутри которой круг показывает, как
 * аватар будет выглядеть в карточке. На сервер уходит сам квадрат: он же
 * масштабируется в любой размер без искажений, а круглым его делает оформление.
 *
 * <p>Область двигают за середину, а размер меняют перетаскиванием угла: жест
 * совпадает с тем, что видно на экране, и не требует подсказок. Колесо мыши
 * площадка не перехватывает — страница прокручивается как обычно.
 *
 * <p>Клавиатура не украшение: без неё выбор области недоступен тем, кто не может
 * пользоваться указателем (`BR-WEB-2`).
 */
export interface AvatarPickerProps {
  /** Готовый квадратный кадр или `null`, если фото убрали. */
  onChange: (file: File | null) => void;
  disabled?: boolean;
  /** Подпись поля; на странице профиля она отличается от регистрации. */
  label?: string;
  hint?: string;
}

/** Кусочек фото, который видит человек: доля короткой стороны. */
const KEY_STEP_RATIO = 1 / 20;
const KEY_STEP_LARGE = 1 / 4;
const ZOOM_STEP = 1.1;
/** Круг предпросмотра: тот же размер, что у `.avatar` в оформлении. */
const PREVIEW_SIZE = 40;
/** Предел площадки в CSS (`.avatar-surface`); столько же берём, если измерить не вышло. */
const SURFACE_MAX = 320;
/** Углы рамки: те же имена, что у `CropCorner`. */
const CORNERS = ['nw', 'ne', 'sw', 'se'] as const;

export function AvatarPicker({
  onChange,
  disabled = false,
  label = 'Фото',
  hint = 'Необязательно: png, jpg или webp до 5 МБ',
}: AvatarPickerProps) {
  const [imageUrl, setImageUrl] = useState<string | null>(null);
  const [source, setSource] = useState<{ width: number; height: number } | null>(null);
  const [crop, setCrop] = useState<CropState | null>(null);
  const [error, setError] = useState<string | null>(null);
  const imageRef = useRef<HTMLImageElement | null>(null);
  const surfaceRef = useRef<HTMLDivElement | null>(null);
  /** Размер площадки в пикселях: без него не перевести жест в координаты фото. */
  const [surface, setSurface] = useState({ width: 0, height: 0 });
  /** Последний отданный кадр; повторно тот же файл не производим. */
  const frameKey = useRef<string>('');
  const pointer = useRef<{ id: number; x: number; y: number } | null>(null);
  /** Угол, за который тянут: пока он задан, жест меняет размер, а не положение. */
  const draggedCorner = useRef<CropCorner | null>(null);
  /** Область на момент нажатия: опора рамки не должна ползти вместе с ней. */
  const resizeStart = useRef<CropState | null>(null);
  const resizePointer = useRef<number | null>(null);
  /** Пальцы на экране: расстояние между ними задаёт масштаб. */
  const touches = useRef(new Map<number, { x: number; y: number }>());
  const pinchDistance = useRef<number | null>(null);

  /** Освобождаем ссылку на файл: иначе браузер держит кадр в памяти. */
  useEffect(() => {
    return () => {
      if (imageUrl) {
        URL.revokeObjectURL(imageUrl);
      }
    };
  }, [imageUrl]);

  /**
   * Площадка не всегда имеет заданный CSS размер — читаем фактический.
   * Зависимость от `source` нужна потому, что площадка появляется в разметке
   * только вместе с размерами фото: если мерить лишь по `imageUrl`, узел
   * ещё отсутствует и размер остаётся нулевым (жест не во что перевести).
   *
   * <p>Нулевой размер — не «размер ноль», а «ещё не измерили»: раскладка могла
   * не случиться на момент эффекта. Такой замер повторяем на следующем кадре,
   * а не запоминаем: иначе площадка осталась бы без масштаба.
   */
  useEffect(() => {
    const node = surfaceRef.current;
    if (!node) {
      return;
    }
    let frame = 0;
    const measure = () => {
      const rect = node.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) {
        setSurface({ width: rect.width, height: rect.height });
        return;
      }
      if (typeof requestAnimationFrame === 'function') {
        frame = requestAnimationFrame(measure);
      }
    };
    measure();
    if (typeof ResizeObserver === 'undefined') {
      return () => {
        if (typeof cancelAnimationFrame === 'function') {
          cancelAnimationFrame(frame);
        }
      };
    }
    const observer = new ResizeObserver(measure);
    observer.observe(node);
    return () => {
      if (typeof cancelAnimationFrame === 'function') {
        cancelAnimationFrame(frame);
      }
      observer.disconnect();
    };
  }, [imageUrl, source]);

  const pick = (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0] ?? null;
    setError(null);
    if (!file) {
      return;
    }
    if (!file.type.startsWith('image/')) {
      setError('Это не изображение — выберите png, jpg или webp.');
      return;
    }
    if (imageUrl) {
      URL.revokeObjectURL(imageUrl);
    }
    const url = URL.createObjectURL(file);
    setImageUrl(url);
    setSource(null);
    setCrop(null);
    frameKey.current = '';
    onChange(null);

    const probe = new Image();
    probe.onload = () => {
      const size = { width: probe.naturalWidth, height: probe.naturalHeight };
      if (size.width <= 0 || size.height <= 0) {
        setError('Не удалось прочитать изображение.');
        return;
      }
      setSource(size);
      setCrop(initialCrop(size));
    };
    probe.onerror = () => setError('Не удалось прочитать изображение.');
    probe.src = url;
  };

  /**
   * Пересобирает кадр при каждом изменении области. Ключ не даёт отправить
   * родителю один и тот же кадр дважды.
   */
  useEffect(() => {
    if (!imageRef.current || !source || !crop) {
      return;
    }
    const key = `${crop.zoom.toFixed(4)}:${crop.centerX.toFixed(2)}:${crop.centerY.toFixed(2)}`;
    if (key === frameKey.current) {
      return;
    }
    frameKey.current = key;
    let cancelled = false;
    renderAvatarFrame(imageRef.current, source, crop)
      .then((file) => {
        if (!cancelled) {
          onChange(file);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setError('Не удалось подготовить миниатюру — попробуйте другое фото.');
        }
      });
    return () => {
      cancelled = true;
    };
  }, [crop, source, onChange]);

  /**
   * Масштаб отображения: фото целиком вписано в площадку.
   *
   * <p>Пока площадка не измерена, берётся её предельная ширина из оформления:
   * считать масштаб нулём нельзя — тогда фото и рамка сжимаются в точку, и
   * тень рамки заливает площадку ровным серым прямоугольником. Пусть лучше
   * кадр на мгновение окажется не по размеру, чем человек не увидит фото.
   */
  const surfaceWidth = surface.width > 0 ? surface.width : SURFACE_MAX;
  const surfaceHeight = surface.height > 0 ? surface.height : SURFACE_MAX;
  const displayScale = source
    ? Math.min(surfaceWidth / source.width, surfaceHeight / source.height)
    : 0;

  const offsetX = source ? (surfaceWidth - source.width * displayScale) / 2 : 0;
  const offsetY = source ? (surfaceHeight - source.height * displayScale) / 2 : 0;

  const rect = source && crop ? cropRect(source, crop) : null;

  const toImageDelta = useCallback(
    (dx: number, dy: number) => {
      if (!displayScale) {
        return [0, 0] as const;
      }
      return [dx / displayScale, dy / displayScale] as const;
    },
    [displayScale],
  );

  const shift = useCallback(
    (dx: number, dy: number) => {
      if (!source) {
        return;
      }
      setCrop((current) => (current ? moveCrop(source, current, dx, dy) : current));
    },
    [source],
  );

  const zoomBy = useCallback(
    (factor: number) => {
      if (!source) {
        return;
      }
      setCrop((current) => (current ? zoomCrop(source, current, factor) : current));
    },
    [source],
  );

  const onPointerDown = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (disabled || !crop) {
      return;
    }
    // Захват указателя держит жест, даже если курсор ушёл за площадку.
    // Синтетическое событие без живого указателя здесь бросает исключение —
    // это не повод терять сам жест.
    try {
      (event.currentTarget as HTMLElement).setPointerCapture?.(event.pointerId);
    } catch {
      /* указатель уже отпущен */
    }
    touches.current.set(event.pointerId, { x: event.clientX, y: event.clientY });
    if (touches.current.size === 1) {
      pointer.current = { id: event.pointerId, x: event.clientX, y: event.clientY };
    } else if (touches.current.size === 2) {
      const [first, second] = [...touches.current.values()];
      if (!first || !second) {
        return;
      }
      pinchDistance.current = Math.hypot(first.x - second.x, first.y - second.y);
      pointer.current = null;
    }
  };

  /**
   * Начало перетаскивания угла (`BR-WEB-9`).
   *
   * <p>Запоминаем область на момент нажатия, а не текущую: опора — противоположный
   * угол — должна стоять на месте весь жест. Если считать её по «текущей»
   * области, рамка догоняла бы саму себя и дёргалась.
   */
  const startResize = (corner: CropCorner) => (event: ReactPointerEvent<HTMLElement>) => {
    if (disabled || !crop) {
      return;
    }
    event.stopPropagation();
    event.preventDefault();
    resizeStart.current = crop;
    draggedCorner.current = corner;
    resizePointer.current = event.pointerId;
    pointer.current = null;
    try {
      surfaceRef.current?.setPointerCapture?.(event.pointerId);
    } catch {
      /* синтетический указатель: захват не нужен */
    }
  };

  /** Экранная точка → координаты фото: только так рамка слушается курсора. */
  const toImagePoint = useCallback(
    (clientX: number, clientY: number) => {
      const node = surfaceRef.current;
      if (!node || !displayScale) {
        return null;
      }
      const box = node.getBoundingClientRect();
      return [
        (clientX - box.left - offsetX) / displayScale,
        (clientY - box.top - offsetY) / displayScale,
      ] as const;
    },
    [displayScale, offsetX, offsetY],
  );

  const onPointerMove = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (disabled || !crop) {
      return;
    }
    if (touches.current.has(event.pointerId)) {
      touches.current.set(event.pointerId, { x: event.clientX, y: event.clientY });
    }

    // Два пальца — масштаб: отношение расстояний, а не абсолютная длина.
    if (touches.current.size === 2 && pinchDistance.current) {
      const [first, second] = [...touches.current.values()];
      if (!first || !second) {
        return;
      }
      const distance = Math.hypot(first.x - second.x, first.y - second.y);
      if (distance > 0) {
        zoomBy(distance / pinchDistance.current);
        pinchDistance.current = distance;
      }
      return;
    }

    // Тянут за угол — меняется размер, а не положение.
    const corner = draggedCorner.current;
    const start = resizeStart.current;
    if (corner && start && resizePointer.current === event.pointerId && source) {
      const point = toImagePoint(event.clientX, event.clientY);
      if (point) {
        setCrop(resizeCrop(source, start, corner, point[0], point[1]));
      }
      return;
    }

    const active = pointer.current;
    if (!active || active.id !== event.pointerId) {
      return;
    }
    const [dx, dy] = toImageDelta(event.clientX - active.x, event.clientY - active.y);
    pointer.current = { id: active.id, x: event.clientX, y: event.clientY };
    shift(dx, dy);
  };

  const endPointer = (event: ReactPointerEvent<HTMLDivElement>) => {
    touches.current.delete(event.pointerId);
    if (pointer.current?.id === event.pointerId) {
      pointer.current = null;
    }
    if (resizePointer.current === event.pointerId) {
      draggedCorner.current = null;
      resizeStart.current = null;
      resizePointer.current = null;
    }
    if (touches.current.size < 2) {
      pinchDistance.current = null;
    }
  };

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (disabled || !source || !crop) {
      return;
    }
    const side = cropSide(source, crop.zoom);
    const step = event.shiftKey ? side / KEY_STEP_LARGE : side / KEY_STEP_RATIO;
    switch (event.key) {
      case 'ArrowLeft':
        shift(-step, 0);
        break;
      case 'ArrowRight':
        shift(step, 0);
        break;
      case 'ArrowUp':
        shift(0, -step);
        break;
      case 'ArrowDown':
        shift(0, step);
        break;
      case '+':
      case '=':
        zoomBy(ZOOM_STEP);
        break;
      case '-':
      case '_':
        zoomBy(1 / ZOOM_STEP);
        break;
      default:
        return;
    }
    event.preventDefault();
  };

  const clear = () => {
    if (imageUrl) {
      URL.revokeObjectURL(imageUrl);
    }
    setImageUrl(null);
    setSource(null);
    setCrop(null);
    frameKey.current = '';
    onChange(null);
  };

  /**
   * Круг предпросмотра повторяет кадр целиком: считаем масштаб от натурального
   * размера фото, а не от размера на площадке. Иначе масштаб применялся бы
   * дважды — сначала вписыванием в площадку, потом подгонкой под круг.
   */
  const previewFit = rect ? PREVIEW_SIZE / rect.size : 1;

  return (
    <Field id="avatar-input" label={label} hint={hint} error={error ?? undefined}>
      {({ id, describedBy }) => (
        <div className="stack avatar-picker">
          <TextInput
            id={id}
            name="avatar"
            type="file"
            accept="image/png,image/jpeg,image/webp"
            aria-describedby={describedBy}
            disabled={disabled}
            onChange={pick}
          />

          {imageUrl && source && crop && rect && (
            <>
              <div
                className="avatar-surface"
                ref={surfaceRef}
                role="group"
                aria-label="Выбор области миниатюры"
                tabIndex={0}
                aria-describedby={describedBy}
                data-ready={surface.width > 0 && surface.height > 0 || undefined}
                onPointerDown={onPointerDown}
                onPointerMove={onPointerMove}
                onPointerUp={endPointer}
                onPointerCancel={endPointer}
                onKeyDown={onKeyDown}
              >
                <img
                  ref={imageRef}
                  src={imageUrl}
                  alt="Выбранное фото"
                  className="avatar-surface-image"
                  draggable={false}
                  style={{
                    left: offsetX,
                    top: offsetY,
                    width: source.width * displayScale,
                    height: source.height * displayScale,
                  }}
                />
                <div
                  className="avatar-crop"
                  style={{
                    left: offsetX + rect.x * displayScale,
                    top: offsetY + rect.y * displayScale,
                    width: rect.size * displayScale,
                    height: rect.size * displayScale,
                  }}
                >
                  {/* Круг — предпросмотр: именно так кадр будет выглядеть в карточке. */}
                  <span className="avatar-crop-mask" aria-hidden="true" />
                  {/* Углы — ручки размера: тянут внутрь — кадр меньше, наружу — больше. */}
                  {CORNERS.map((corner) => (
                    <span
                      key={corner}
                      className={`avatar-crop-handle avatar-crop-handle-${corner}`}
                      aria-hidden="true"
                      data-corner={corner}
                      onPointerDown={startResize(corner)}
                    />
                  ))}
                </div>
              </div>
              <div className="row">
                <span
                  className="avatar avatar-preview"
                  aria-hidden="true"
                  style={{
                    backgroundImage: `url(${imageUrl})`,
                    backgroundSize: `${source.width * previewFit}px ${source.height * previewFit}px`,
                    backgroundPosition: `${-rect.x * previewFit}px ${-rect.y * previewFit}px`,
                  }}
                />
                <div className="stack">
                  <span className="small muted">Так миниатюра будет выглядеть в карточках.</span>
                </div>
                <span className="spacer" />
                <Button variant="ghost" small onClick={clear} disabled={disabled}>
                  Убрать фото
                </Button>
              </div>
            </>
          )}
        </div>
      )}
    </Field>
  );
}
