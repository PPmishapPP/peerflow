import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

/**
 * Сборка веб-клиента.
 *
 * <p>`base: '/'` — статику раздаёт сервер по своему корню, поэтому пути
 * к ресурсам абсолютные и одинаковые в разработке и в образе.
 *
 * <p>В разработке запросы `/api` уходят на локальный сервер (`bootRun`),
 * а в образе клиент и API живут на одном origin — прокси нужен только
 * для режима `npm run dev`.
 */
export default defineConfig({
  base: '/',
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: process.env.PEERFLOW_API_URL ?? 'http://localhost:8080',
        changeOrigin: false,
      },
    },
  },
  build: {
    outDir: 'dist',
    sourcemap: false,
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
  },
});
