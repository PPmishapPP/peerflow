# Tasks

## 1. zod 4 + @hookform/resolvers 7 (high в runtime)

- [x] 1.1 `npm install zod@^4.6.7 @hookform/resolvers@^7 react-hook-form@^7.92`
  в `web/`.
- [x] 1.2 `npm run typecheck` — ошибок типов нет.
- [x] 1.3 `npm test` — все тесты зелёные, включая
  `RegisterScreen.test.tsx > неверная форма не уходит на сервер`
  (именно он падал на PR #22).
- [x] 1.4 `npm run lint` — замечаний нет.
- [x] 1.5 Проверить, что `registrationSchema` не требует правок синтаксиса
  (используются `z.object`, `z.string`, `.refine`, `.optional`, `z.infer`).
- [x] 1.6 Проверить код возврата ошибок: `result.error.issues[0]?.message`
  в `validateRegistration` — в zod 4 поле `issues` сохранено.

## 2. react-router-dom 7 (high + medium в runtime)

- [x] 2.1 `npm install react-router-dom@^7.18.7`.
- [x] 2.2 `npm run typecheck` и `npm test` — зелёные.
- [x] 2.3 Пройти 16 файлов с импортами: всё сводится к `Link`, `NavLink`,
  `useNavigate`, `useParams`, `useLocation`, `BrowserRouter`, `Routes`,
  `Route` — переписывать роутинг не требуется.
- [x] 2.4 Тесты навигации (`routes.test.tsx`, 9 штук) проходят.

## 3. vitest 5 + coverage (critical и medium в dev)

- [x] 3.1 `npm install -D vitest@^5.1.2 @vitest/coverage-v8@^5.1.2`.
- [x] 3.2 Проверить, что `vite.config.ts` (`test.environment`, `globals`,
  `setupFiles`, `restoreMocks`) читается vitest 5 без изменений.
- [x] 3.3 `npm test` — все тесты зелёные.
- [x] 3.4 Проверить версию Node в CI: требуется `^22.12`, в
  `.github/workflows/ci.yml` стоит `node-version: '22'`.

## 4. Проверка перед PR

- [x] 4.1 `npm run build` — сборка проходит.
- [x] 4.2 `npm ci` с нуля — lock-файл консистентен.
- [ ] 4.3 Убедиться, что алерты `zod`, `react-router`, `tinypool`,
  `vitest`, `@vitest/mocker` закрылись после мержа.
- [x] 4.4 Убедиться, что `npm audit` не показывает новых проблем
  (`found 0 vulnerabilities`).

## 5. Закрытие

- [ ] 5.1 PR в `master`, три зелёных чека.
- [ ] 5.2 После деплоя проверить стенд: `/` = 200, `/api/proposals` = 401,
  регистрация и вход работают в браузере.
- [ ] 5.3 Заархивировать change (`skip_specs`, спеки не меняются).
