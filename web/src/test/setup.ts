import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach, beforeEach } from 'vitest';
import { clearAvatarCache } from '../shared/ui/avatarCache';

/**
 * Общая подготовка тестов: чистое дерево и чистый браузерный склад между
 * тестами, чтобы сессия одного теста не протекала в другой.
 */
afterEach(() => {
  cleanup();
});

beforeEach(() => {
  localStorage.clear();
  // Ссылки на фото — общий склад на модуль: без очистки тест увидел бы кадр
  // соседнего случая и не запросил бы файл вовсе (`BR-WEB-12`).
  clearAvatarCache();
});

/**
 * Недостающее браузерное API в jsdom (`BR-WEB-9`).
 *
 * <p>Выбор миниатюры — не украшение экрана, а рабочий сценарий: файл читается
 * ссылкой, измеряется картинкой, режется холстом и уходит на сервер готовым
 * квадратом. jsdom не умеет ни ссылок на файл, ни холста, ни загрузки картинок,
 * поэтому подменяем ровно эти три вещи. Проверяемая логика (жесты, границы
 * области, состав формы) остаётся настоящей.
 */
let blobCounter = 0;

if (typeof URL.createObjectURL !== 'function') {
  URL.createObjectURL = () => `blob:test-${(blobCounter += 1)}`;
}

if (typeof URL.revokeObjectURL !== 'function') {
  URL.revokeObjectURL = () => {};
}

/** Холст: рисуем «в никуда», но отдаём настоящий файл обещанного типа. */
HTMLCanvasElement.prototype.getContext = function getContext() {
  return {
    imageSmoothingEnabled: true,
    imageSmoothingQuality: 'high',
    drawImage() {},
  } as unknown as CanvasRenderingContext2D;
} as unknown as typeof HTMLCanvasElement.prototype.getContext;

HTMLCanvasElement.prototype.toBlob = function toBlob(callback: BlobCallback) {
  callback(new Blob(['frame'], { type: 'image/png' }));
};

/**
 * Картинка: jsdom не загружает `src`, поэтому сразу сообщаем размеры.
 * Без этого пикер не смог бы показать область выбора.
 */
const IMAGE_WIDTH = 1200;
const IMAGE_HEIGHT = 800;

class TestImage {
  naturalWidth = IMAGE_WIDTH;
  naturalHeight = IMAGE_HEIGHT;
  onload: (() => void) | null = null;
  onerror: (() => void) | null = null;

  set src(_value: string) {
    // `onload` назначается после `src`, поэтому отвечаем на следующем такте.
    queueMicrotask(() => this.onload?.());
  }
}

globalThis.Image = TestImage as unknown as typeof Image;
