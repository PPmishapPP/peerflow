import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach, beforeEach } from 'vitest';

/**
 * Общая подготовка тестов: чистое дерево и чистый браузерный склад между
 * тестами, чтобы сессия одного теста не протекала в другой.
 */
afterEach(() => {
  cleanup();
});

beforeEach(() => {
  localStorage.clear();
});
