// Сквозной прогон PeerFlow через API.
//
// Зачем: повторяемый локальный сценарий «сообщество проходит путь целиком» —
// от регистрации до закрытия задачи и постоянной работы. Скрипт создаёт данные
// сам, проверяет ключевые правила по ответам сервера и падает с понятным
// текстом, если правило нарушено.
//
// Запуск (сервер прогона уже поднят на http://localhost:8081):
//   node scripts/e2e/run.mjs
//
// Прогон живёт на отдельном сервере и базе (`peerflow_test`), поэтому ручные
// проверки на обычном стенде (`:8080`, база `peerflow`) не затрагиваются.
//
// Предусловие: пустая тестовая база (см. scripts/e2e/reset-db.ps1) и свежие
// пороги в application.yml. Скрипт не удаляет данные сам — иначе его нельзя
// было бы запускать на работающем стенде.

import { readFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const here = path.dirname(fileURLToPath(import.meta.url));
const accounts = JSON.parse(await readFile(path.join(here, 'accounts.json'), 'utf8'));

const baseUrl = process.env.PEERFLOW_BASE_URL ?? accounts.baseUrl ?? 'http://localhost:8081';
const state = { steps: [], ids: {}, tokens: {}, userIds: {} };

/** Шаг журнала: что сделали и что получили. */
function step(title, detail) {
  state.steps.push({ title, detail });
  console.log(`\n▶ ${title}${detail ? ` — ${detail}` : ''}`);
}

function check(condition, message) {
  if (!condition) {
    throw new Error(`Проверка не прошла: ${message}`);
  }
  console.log(`  ✓ ${message}`);
}

async function request(method, url, { token, json, form } = {}) {
  const headers = {};
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }
  let body;
  if (json !== undefined) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(json);
  } else if (form) {
    body = form;
  }

  const response = await fetch(`${baseUrl}${url}`, { method, headers, body });
  const text = await response.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = text;
    }
  }
  if (!response.ok) {
    const detail = data && typeof data === 'object'
      ? data.detail ?? data.title ?? JSON.stringify(data)
      : data || response.statusText;
    throw new Error(`${method} ${url} → ${response.status}: ${detail}`);
  }
  return data;
}

/** Часть multipart с JSON: так сервер принимает регистрацию и заявку. */
function jsonPart(value) {
  return new Blob([JSON.stringify(value)], { type: 'application/json' });
}

/**
 * Голосует по предложению, пока сервер не закроет голосование сам.
 *
 * <p>Порядок голосов задан явно: досрочное закрытие срабатывает на решающем
 * голосе, и попытка проголосовать после него — уже ошибка сервера, а не
 * проверка правила.
 */
async function voteUntilDecided(proposalId, votes) {
  for (const { account, inFavor } of votes) {
    const vote = await request('POST', `/api/proposals/${proposalId}/votes`, {
      token: state.tokens[account.key],
      json: { inFavor },
    });
    if (vote.stage !== 'DISCUSSION') {
      return vote;
    }
  }
  return request('GET', `/api/proposals/${proposalId}`, { token: state.tokens.anna });
}

async function register(account) {
  const form = new FormData();
  form.append('request', jsonPart({
    login: account.login,
    password: account.password,
    displayName: account.displayName,
    about: account.about,
  }));
  const auth = await request('POST', '/api/auth/register', { form });
  state.tokens[account.key] = auth.token;
  state.userIds[account.key] = auth.userId;
  check(auth.userId, `аккаунт ${account.login} зарегистрирован`);
  check(auth.member === (account.key === 'anna'),
    `${account.login}: членство сразу = ${account.key === 'anna'}`);
  return auth;
}

async function submitJoinRequest(account) {
  const form = new FormData();
  form.append('request', jsonPart({ about: account.about }));
  return request('POST', '/api/join-requests', { token: state.tokens[account.key], form });
}

async function main() {
  console.log(`PeerFlow e2e → ${baseUrl}`);

  // 0. Живость и пустая база.
  const health = await request('GET', '/actuator/health');
  check(health.status === 'UP', 'сервер отвечает UP');
  const [anna, boris, vera, gleb] = accounts.accounts;

  // 1. Регистрация. Первый становится членом сообщества сам.
  step('Регистрация', '4 аккаунта, пароли — в scripts/e2e/accounts.json');
  await register(anna);
  await register(boris);
  await register(vera);
  await register(gleb);

  // 2. Приём в сообщество: заявка → голос действующего члена.
  step('Приём в сообщество', 'заявка + голос «за» от действующего члена');
  for (const account of [boris, vera, gleb]) {
    const joinRequest = await submitJoinRequest(account);
    check(joinRequest.status === 'PENDING', `заявка ${account.login} в ожидании`);
    const voted = await request('POST', `/api/join-requests/${joinRequest.id}/votes`, {
      token: state.tokens.anna,
      json: { accept: true },
    });
    check(voted.status === 'ACCEPTED', `${account.login} принят в сообщество`);
  }
  const members = await request('GET', '/api/members', { token: state.tokens.anna });
  check(members.length === 4, `в сообществе 4 члена (${members.length})`);

  // 2.1 «Запомнить меня»: бессрочный токен проходит проверку (BR-WEB-4).
  step('Вход с запоминанием', 'токен без срока принимается сервером');
  const persistent = await request('POST', '/api/auth/login', {
    json: { login: anna.login, password: anna.password, rememberMe: true },
  });
  check(persistent.token, 'бессрочный токен выдан');
  check(persistent.expiresAt === null,
    `у бессрочного токена нет срока (${persistent.expiresAt})`);
  const persistentProfile = await request('GET', '/api/auth/me', { token: persistent.token });
  check(persistentProfile.login === anna.login,
    `бессрочный токен читает профиль (${persistentProfile.login})`);
  const finite = await request('POST', '/api/auth/login', {
    json: { login: anna.login, password: anna.password, rememberMe: false },
  });
  check(finite.expiresAt,
    `без запоминания срок есть (${finite.expiresAt})`);

  // 3. Предложение: тема, описание с разметкой, картинкой и опросом, потолок.
  step('Предложение', 'разовая задача с описанием, картинкой и опросом');
  // Картинка описания загружается до предложения: сервер выдаёт id, автор
  // вставляет его якорем в текст (BR-FORMAT-3).
  const screenshot = await readFile(path.join(here, '..', '..', 'case', 'Screenshot_1.jpg'));
  const imageForm = new FormData();
  imageForm.append('file', new Blob([screenshot], { type: 'image/jpeg' }), 'Screenshot_1.jpg');
  const uploadedImage = await request('POST', '/api/proposals/images', {
    token: state.tokens.anna,
    form: imageForm,
  });
  check(Boolean(uploadedImage.id), 'картинка описания загружена');

  const proposal = await request('POST', '/api/proposals', {
    token: state.tokens.anna,
    json: {
      kind: 'ONE_OFF',
      title: 'Починить крышу над подъездом',
      description: [
        '## Что делаем',
        '',
        'Заменить два листа профнастила и заделать стык: течёт в дождь.',
        '',
        '| Работа | Цена |',
        '| --- | --- |',
        '| Профнастил | 6 000 ₽ |',
        '| Работа | 4 000 ₽ |',
        '',
        `[[image:${uploadedImage.id}]]`,
        '',
        '## Какой профнастил берём',
        '',
        '[[poll:sheet]]',
      ].join('\n'),
      polls: [
        {
          key: 'sheet',
          question: 'Какой профнастил берём?',
          options: ['Оцинкованный', 'С полимерным покрытием'],
        },
      ],
      budget: 10_000,
    },
  });
  state.ids.proposal = proposal.id;
  check(proposal.stage === 'DISCUSSION', 'предложение на обсуждении');
  check(proposal.images.length === 1, 'картинка пришла в карточке предложения');
  check(proposal.polls.length === 1, 'опрос пришёл в карточке предложения');

  // 4. Обсуждение: корневое сообщение, ответ, метка «по делу».
  step('Обсуждение', 'сообщение, ответ в ветку, метки');
  const thread0 = await request('POST', `/api/proposals/${proposal.id}/messages`, {
    token: state.tokens.vera,
    json: { body: 'Берусь помочь с замером: нужен доступ на крышу.' },
  });
  const rootMessage = thread0.messages[0];
  check(rootMessage.body.includes('замер'), 'сообщение в ветке видно');
  await request('POST', `/api/proposals/${proposal.id}/messages`, {
    token: state.tokens.anna,
    json: { body: 'Доступ согласую с управляющей компанией.', parentId: rootMessage.id },
  });
  const marked = await request('POST', `/api/messages/${rootMessage.id}/reactions`, {
    token: state.tokens.boris,
    json: { kind: 'UP' },
  });
  check(marked.messages[0].up === 1, 'метка «вверх» подняла сообщение');
  const markedProposal = await request('POST', `/api/proposals/${proposal.id}/marks`, {
    token: state.tokens.gleb,
    json: { kind: 'UP' },
  });
  check(markedProposal.up === 1, 'метка «вверх» на предложении учтена');

  // Опрос — мнение, а не решение (BR-POLL-1): ответ не двигает ни голоса, ни
  // стадию. Смена выбора не создаёт второй ответ.
  step('Опрос в описании', 'ответ, смена выбора, итог');
  const pollOption = proposal.polls[0].options[1];
  const answered = await request(
    'POST',
    `/api/proposals/${proposal.id}/polls/sheet/votes`,
    { token: state.tokens.boris, json: { optionId: pollOption.id } },
  );
  check(answered.answers === 1, 'ответ на опрос учтён');
  check(answered.myOptionId === pollOption.id, 'свой выбор отмечен');
  const changed = await request(
    'POST',
    `/api/proposals/${proposal.id}/polls/sheet/votes`,
    { token: state.tokens.boris, json: { optionId: proposal.polls[0].options[0].id } },
  );
  check(changed.answers === 1, 'смена выбора не создала второй ответ');
  const afterPoll = await request('GET', `/api/proposals/${proposal.id}`, {
    token: state.tokens.anna,
  });
  check(afterPoll.stage === 'DISCUSSION', 'опрос не изменил стадию предложения');
  check(afterPoll.votesFor === 0 && afterPoll.votesAgainst === 0,
    'опрос не считается голосом «делаем / не делаем»');

  // Настоящий документ примера (`case/proposal-coffee-pilot.md`) проходит через
  // живой сервер целиком: разметка, три картинки, четыре опроса и потолок.
  // Это проверка формата на реальном тексте, а не на синтетическом описании.
  step('Пример пилота кофе', 'документ из case/ внедряется с картинками и опросами');
  const pilot = await readFile(path.join(here, '..', '..', 'case', 'proposal-coffee-pilot.md'), 'utf8');
  const pilotPolls = [
    { key: 'format', question: 'Что наливать гостям в первую очередь?',
      options: ['Эспрессо и американо', 'Капучино и латте', 'Всё понемногу'] },
    { key: 'term', question: 'Сколько длится пилот?',
      options: ['Один месяц', 'Два-три месяца', 'Полгода'] },
    { key: 'fridge', question: 'Берём холодильник для молока?',
      options: ['Да, капучино важнее', 'Нет, эспрессо достаточно'] },
    { key: 'owner', question: 'Кому принадлежит кофемашина?',
      options: ['Пространству', 'Лично лидеру', 'Партнёру пространства'] },
  ];
  const pilotImages = await Promise.all(
    ['Screenshot_1.jpg', 'Screenshot_2.jpg', 'Screenshot_3.jpg'].map(async (name) => {
      const bytes = await readFile(path.join(here, '..', '..', 'case', name));
      const form = new FormData();
      form.append('file', new Blob([bytes], { type: 'image/jpeg' }), name);
      return request('POST', '/api/proposals/images', { token: state.tokens.anna, form });
    }),
  );
  // В документе стоят постоянные UUID; подменяем их на выданные сервером, чтобы
  // пример оставался читаемым, а прогон — настоящим.
  let pilotDescription = pilot;
  const placeholders = ['11111111-1111-4111-8111-111111111111',
    '22222222-2222-4222-8222-222222222222',
    '33333333-3333-4333-8333-333333333333'];
  placeholders.forEach((placeholder, index) => {
    pilotDescription = pilotDescription.split(`[[image:${placeholder}]]`)
      .join(`[[image:${pilotImages[index].id}]]`);
  });
  const pilotProposal = await request('POST', '/api/proposals', {
    token: state.tokens.anna,
    json: {
      kind: 'ONE_OFF',
      title: 'Кофе для гостей: пилот на одном автомате',
      description: pilotDescription,
      polls: pilotPolls,
      budget: 42_700,
    },
  });
  check(pilotProposal.images.length === 3, 'три скриншота привязаны к описанию');
  check(pilotProposal.polls.length === 4, 'четыре опроса привязаны к описанию');
  const pilotCard = await request('GET', `/api/proposals/${pilotProposal.id}`, {
    token: state.tokens.vera,
  });
  check(pilotCard.description.includes('{@code') === false, 'разметка примера хранится текстом');
  check(pilotCard.description.includes('| Позиция | Цена |'), 'таблица примера на месте');
  // Картинку член сообщества получает файлом, а не адресом (`BR-PRIV-1`).
  const imageResponse = await fetch(
    `${baseUrl}/api/proposals/images/${pilotProposal.images[0].id}`,
    { headers: { Authorization: `Bearer ${state.tokens.vera}` } },
  );
  check(imageResponse.ok, 'картинка описания отдаётся члену сообщества');
  const imageBytes = await imageResponse.arrayBuffer();
  check(imageBytes.byteLength > 1000, `файл картинки не пуст (${imageBytes.byteLength} байт)`);
  // 5. Выдвижение и доверие. У каждого члена одна единица доверия на предмет.
  step('Выдвижение', 'двое кандидатов, доверие перевесом в пользу Бориса');
  await request('POST', `/api/proposals/${proposal.id}/legitimacy/candidates`, {
    token: state.tokens.boris,
    json: { price: 8_000 },
  });
  await request('POST', `/api/proposals/${proposal.id}/legitimacy/candidates`, {
    token: state.tokens.vera,
    json: { price: 9_000 },
  });
  // Себе передать нельзя — это проверка сервера, а не только кнопки.
  let selfDelegationFailed = false;
  try {
    await request('POST', `/api/proposals/${proposal.id}/legitimacy/${state.userIds.boris}`, {
      token: state.tokens.boris,
    });
  } catch {
    selfDelegationFailed = true;
  }
  check(selfDelegationFailed, 'передать доверие себе сервер не даёт');
  await request('POST', `/api/proposals/${proposal.id}/legitimacy/${state.userIds.boris}`, {
    token: state.tokens.anna,
  });
  await request('POST', `/api/proposals/${proposal.id}/legitimacy/${state.userIds.boris}`, {
    token: state.tokens.vera,
  });
  const board = await request('POST', `/api/proposals/${proposal.id}/legitimacy/${state.userIds.vera}`, {
    token: state.tokens.gleb,
  });
  const borisCandidate = board.candidates.find((candidate) => candidate.memberId === state.userIds.boris);
  const veraCandidate = board.candidates.find((candidate) => candidate.memberId === state.userIds.vera);
  check(borisCandidate.support === 2, 'у Бориса 2 единицы доверия');
  check(veraCandidate.support === 1, 'у Веры 1 единица доверия');
  check(board.candidates[0].memberId === state.userIds.boris, 'кандидаты идут от сильнейшего');

  // 6. Голосование «делаем»: два голоса «за» против одного «против» дают
  // перевес 2:1 и закрывают голосование досрочно, без ожидания 48 часов.
  step('Голосование по предложению', '2:1 «делаем» — досрочное закрытие');
  const decided = await voteUntilDecided(proposal.id, [
    { account: anna, inFavor: true },
    { account: boris, inFavor: false },
    { account: vera, inFavor: true },
  ]);
  check(decided.stage === 'ACCEPTED', 'предложение принято');
  check(decided.votesFor === 2 && decided.votesAgainst === 1,
    `итог голосования 2:1 (${decided.votesFor}:${decided.votesAgainst})`);
  check(Boolean(decided.taskId), 'решение «делаем» создало задачу');
  state.ids.task = decided.taskId;

  // 7. Задача: лидер и бюджет из цены кандидата.
  step('Задача', 'лидер — кандидат с наибольшей поддержкой');
  const task = await request('GET', `/api/tasks/${decided.taskId}`, {
    token: state.tokens.anna,
  });
  check(task.leaderId === state.userIds.boris, 'лидером стал Борис');
  check(task.taskBudget === 8_000, `бюджет задачи = цена лидера (${task.taskBudget})`);
  check(task.ceiling === 10_000, 'потолок задачи сохранён');
  check(task.images.length === 1, 'картинка описания пришла в задачу');
  check(task.polls.length === 1, 'опрос описания пришёл в задачу');
  check(task.polls[0].canAnswer === false, 'у решённого предложения опрос только читается');
  check(task.leader === false, 'для Анны признак «я лидер» ложен');
  const leaderTask = await request('GET', `/api/tasks/${task.id}`, {
    token: state.tokens.boris,
  });
  check(leaderTask.leader === true, 'для Бориса признак «я лидер» истинен');
  check(leaderTask.canDecompose === true, 'лидер может дробить задачу');

  // 8. Подзадачи: создать, назначить исполнителя, заявить, подтвердить.
  step('Подзадачи', 'ветка из двух уровней и цикл «заявил → подтвердил»');
  const parentSubtask = await request('POST', `/api/tasks/${task.id}/subtasks`, {
    token: state.tokens.boris,
    json: {
      parentId: null,
      title: 'Замерить площадь крыши',
      description: 'Записать размеры и сфотографировать повреждения.',
      executorId: state.userIds.vera,
    },
  });
  check(parentSubtask.executorId === state.userIds.vera, 'исполнитель назначен');
  check(parentSubtask.canClaim === false, 'лидеру подзадача Веры не «моя»');
  const childSubtask = await request('POST', `/api/tasks/${task.id}/subtasks`, {
    token: state.tokens.boris,
    json: {
      parentId: parentSubtask.id,
      title: 'Купить профнастил',
      description: 'Два листа по размеру, чек сохранить.',
      executorId: null,
    },
  });
  check(childSubtask.executorId === state.userIds.boris, 'без исполнителя работает лидер');
  const claimed = await request('POST', `/api/tasks/${task.id}/subtasks/${parentSubtask.id}/claim`, {
    token: state.tokens.vera,
  });
  check(claimed.stage === 'ON_REVIEW', 'исполнитель заявил готовность');
  const closedSubtask = await request('POST', `/api/tasks/${task.id}/subtasks/${parentSubtask.id}/close`, {
    token: state.tokens.boris,
  });
  check(closedSubtask.stage === 'CLOSED', 'лидер подтвердил закрытие');
  const tree = await request('GET', `/api/tasks/${task.id}/subtasks`, {
    token: state.tokens.vera,
  });
  check(tree.subtasks.length === 2, 'в дереве две подзадачи');
  check(tree.subtasks[1].depth === 1, 'вложенность пришла с сервера');

  // 9. Отчёты: текст и файл, комментарий, ответ лидера, метки, трата.
  step('Отчёты и бюджет', 'отчёт с файлом, комментарий, ответ, трата');
  const reportForm = new FormData();
  reportForm.append('text', 'Замер сделан, повреждение 2×1 м. Приложен акт.');
  reportForm.append('file', new Blob(['акт осмотра крыши'], { type: 'text/plain' }), 'act.txt');
  const afterReport = await request('POST', `/api/tasks/${task.id}/reports`, {
    token: state.tokens.boris,
    form: reportForm,
  });
  check(afterReport.reports.length === 1, 'отчёт опубликован');
  check(afterReport.reports[0].files.length === 1, 'файл прикреплён к отчёту');
  const reportId = afterReport.reports[0].id;

  // Не лидер отчёт публиковать не может.
  let outsiderReportFailed = false;
  try {
    const foreign = new FormData();
    foreign.append('text', 'Пробую отчитаться без мандата.');
    await request('POST', `/api/tasks/${task.id}/reports`, {
      token: state.tokens.vera,
      form: foreign,
    });
  } catch {
    outsiderReportFailed = true;
  }
  check(outsiderReportFailed, 'без мандата лидера отчёт не публикуется');

  const commented = await request('POST', `/api/reports/${reportId}/comments`, {
    token: state.tokens.vera,
    json: { body: 'Сколько листов нужно на стык?' },
  });
  const rootComment = commented[0];
  check(rootComment.body.includes('листов'), 'комментарий к отчёту сохранён');
  const reply = await request('POST', `/api/reports/${reportId}/comments`, {
    token: state.tokens.boris,
    json: { body: 'Два листа и герметик.', parentId: rootComment.id },
  });
  check(
    reply.some((comment) => comment.reply && comment.reply.body.includes('Два листа')),
    'лидер ответил на комментарий',
  );
  const markedReport = await request('POST', `/api/reports/${reportId}/marks`, {
    token: state.tokens.anna,
    json: { kind: 'UP' },
  });
  check(markedReport.up === 1, 'метка «вверх» на отчёте учтена');
  const commentedMark = await request('POST',
    `/api/reports/${reportId}/comments/${rootComment.id}/marks`, {
      token: state.tokens.gleb,
      json: { kind: 'UP' },
    });
  check(commentedMark.up === 1, 'метка «вверх» на комментарии учтена');

  const spent = await request('POST', `/api/tasks/${task.id}/expenses`, {
    token: state.tokens.boris,
    json: { amount: 3_000, note: 'профнастил и крепёж' },
  });
  check(spent.spent === 3_000, 'трата записана');
  check(spent.remaining === 5_000, `остаток бюджета 5 000 (${spent.remaining})`);

  // Трата сверх остатка — отказ.
  let overspendFailed = false;
  try {
    await request('POST', `/api/tasks/${task.id}/expenses`, {
      token: state.tokens.boris,
      json: { amount: 9_000, note: 'слишком много' },
    });
  } catch {
    overspendFailed = true;
  }
  check(overspendFailed, 'трата сверх остатка отклонена');

  // 10. Признание: получателя выводит сервер, себе нельзя.
  step('Признание', 'жесты за задачу и за подзадачу');
  const supplyBefore = await request('GET', '/api/recognition', { token: state.tokens.anna });
  check(supplyBefore.balance >= 20, `у Анны есть запас (${supplyBefore.balance})`);
  const afterGift = await request('POST', '/api/recognition', {
    token: state.tokens.anna,
    json: { subjectKind: 'TASK', subjectId: task.id, points: 20 },
  });
  check(afterGift.balance === supplyBefore.balance - 20, 'запас уменьшился на жест');
  await request('POST', '/api/recognition', {
    token: state.tokens.anna,
    json: { subjectKind: 'SUBTASK', subjectId: parentSubtask.id, points: 10 },
  });
  const borisProfile = await request('GET', `/api/members/${state.userIds.boris}/overview`, {
    token: state.tokens.anna,
  });
  check(borisProfile.reputation === 20, `репутация Бориса 20 (${borisProfile.reputation})`);
  const veraProfile = await request('GET', `/api/members/${state.userIds.vera}/overview`, {
    token: state.tokens.anna,
  });
  check(veraProfile.reputation === 10, `репутация Веры 10 (${veraProfile.reputation})`);

  // 11. Закрытие задачи: лидер запускает, сообщество решает.
  step('Закрытие задачи', 'лидер запускает, двое голосуют «выполнено»');
  const opened = await request('POST', `/api/tasks/${task.id}/closure`, {
    token: state.tokens.boris,
  });
  check(opened.open === true, 'процедура закрытия открыта');
  check(opened.votesFor === 0, 'голосов ещё нет');
  await request('POST', `/api/tasks/${task.id}/closure/votes`, {
    token: state.tokens.anna,
    json: { completed: true },
  });
  const voted = await request('POST', `/api/tasks/${task.id}/closure/votes`, {
    token: state.tokens.vera,
    json: { completed: true },
  });
  check(voted.stage === 'CLOSED', 'досрочное закрытие 2:0 применилось');
  const closedTask = await request('GET', `/api/tasks/${task.id}`, {
    token: state.tokens.anna,
  });
  check(closedTask.stage === 'CLOSED', 'закрытая задача читается по адресу');
  check(closedTask.endReason === 'COMPLETED', 'причина окончания — «выполнена»');
  check(closedTask.taskBudget === null, 'бюджет закрытой задачи пуст');
  check(closedTask.leader === false, 'у закрытой задачи нет действующего лидера');
  const closedReport = await request('GET', `/api/tasks/${task.id}/report`, {
    token: state.tokens.anna,
  });
  check(closedReport.canReport === false, 'в закрытой задаче отчёт не публикуется');
  const closedTree = await request('GET', `/api/tasks/${task.id}/subtasks`, {
    token: state.tokens.vera,
  });
  check(closedTree.canDecompose === false, 'в закрытой задаче нельзя дробить');
  check(closedTree.subtasks.every((subtask) => subtask.frozen), 'ветка подзадач заморожена');

  // Признание за закрытую задачу: получатель — последний лидер.
  await request('POST', '/api/recognition', {
    token: state.tokens.gleb,
    json: { subjectKind: 'TASK', subjectId: task.id, points: 5 },
  });

  // 12. Постоянная работа: ставка, подписки, подтверждение, претензия.
  step('Постоянная работа', 'ставка 100/сутки, подписки, подтверждение, претензия');
  const standingProposal = await request('POST', '/api/proposals', {
    token: state.tokens.vera,
    json: {
      kind: 'STANDING',
      title: 'Убирать подъезд по субботам',
      description: 'Мыть полы и выносить мусор раз в неделю.',
      rate: 100,
      duties: 'Субботняя уборка: полы, пыль, мусор.',
      termEnd: null,
    },
  });
  check(standingProposal.kind === 'STANDING', 'предложение — постоянная работа');
  check(standingProposal.budget === null, 'у постоянной работы нет потолка');
  await request('POST', `/api/proposals/${standingProposal.id}/legitimacy/candidates`, {
    token: state.tokens.boris,
    json: { price: null },
  });
  let pricedStandingFailed = false;
  try {
    await request('POST', `/api/proposals/${standingProposal.id}/legitimacy/candidates`, {
      token: state.tokens.vera,
      json: { price: 500 },
    });
  } catch {
    pricedStandingFailed = true;
  }
  check(pricedStandingFailed, 'у постоянной работы цена кандидата не принимается');
  await request('POST', `/api/proposals/${standingProposal.id}/legitimacy/${state.userIds.boris}`, {
    token: state.tokens.vera,
  });
  const standingDecided = await voteUntilDecided(standingProposal.id, [
    { account: anna, inFavor: true },
    { account: boris, inFavor: true },
  ]);
  check(standingDecided.stage === 'ACCEPTED', 'постоянная работа принята');
  state.ids.standingTask = standingDecided.taskId;
  const standingTask = await request('GET', `/api/tasks/${standingDecided.taskId}`, {
    token: state.tokens.anna,
  });
  check(standingTask.leaderId === state.userIds.boris, 'держатель — Борис');
  check(standingTask.taskBudget === null, 'у постоянной работы нет бюджета задачи');
  check(standingTask.standing !== null, 'блок постоянной работы пришёл');
  check(standingTask.standing.rate === 100, 'ставка в сутки 100');
  check(standingTask.standing.monthlyBudget === null,
    'денежного бюджета у работы нет — null, а не 0');
  check(standingTask.closureOpen === false, 'у постоянной работы нет закрытия');

  // Закрыть постоянную работу голосованием нельзя.
  let standingClosureFailed = false;
  try {
    await request('POST', `/api/tasks/${standingTask.id}/closure`, {
      token: state.tokens.boris,
    });
  } catch {
    standingClosureFailed = true;
  }
  check(standingClosureFailed, 'постоянная работа не закрывается голосованием');

  const annaTask = await request('POST', `/api/tasks/${standingTask.id}/subscription`, {
    token: state.tokens.anna,
  });
  check(annaTask.standing.subscribed === true, 'Анна подписалась');
  check(annaTask.standing.myShare === 100,
    `единственный подписчик платит всю ставку (${annaTask.standing.myShare})`);
  const veraTask = await request('POST', `/api/tasks/${standingTask.id}/subscription`, {
    token: state.tokens.vera,
  });
  check(veraTask.standing.subscribers === 2, 'подписчиков двое');
  check(veraTask.standing.covered === 100, 'ставка покрыта полностью');
  check(veraTask.standing.shortfall === 0, 'недобора нет');
  let holderSubscribedFailed = false;
  try {
    await request('POST', `/api/tasks/${standingTask.id}/subscription`, {
      token: state.tokens.boris,
    });
  } catch {
    holderSubscribedFailed = true;
  }
  check(holderSubscribedFailed, 'держатель на свою работу не подписывается');
  const confirmed = await request('POST', `/api/tasks/${standingTask.id}/confirm`, {
    token: state.tokens.boris,
  });
  check(Boolean(confirmed.standing.periodConfirmedAt), 'держатель подтвердил продолжение');
  check(confirmed.standing.canConfirm === false, 'повторно подтверждать нечего');

  const complained = await request('POST', `/api/tasks/${standingTask.id}/complaints`, {
    token: state.tokens.gleb,
  });
  check(complained.standing.complaintOpen === true, 'претензия открыта');
  await request('POST', `/api/tasks/${standingTask.id}/complaints/votes`, {
    token: state.tokens.anna,
    json: { terminate: false },
  });
  const complaintVoted = await request('POST', `/api/tasks/${standingTask.id}/complaints/votes`, {
    token: state.tokens.vera,
    json: { terminate: false },
  });
  check(complaintVoted.standing.complaintOpen === false, 'претензия разобрана 2:0 «продолжать»');
  check(complaintVoted.stage === 'IN_WORK', 'работа продолжается');

  // 13. Профиль и сводка: числа должны сойтись с действиями.
  step('Профиль', 'сводка и чужой профиль отвечают одним моментом');
  const overview = await request('GET', '/api/me/overview', { token: state.tokens.anna });
  check(Array.isArray(overview.openVotes), 'сводка содержит свои открытые голоса');
  check(overview.recognition.balance > 0, 'сводка содержит остаток признания');
  const myLegitimacy = await request('GET', '/api/me/legitimacy', { token: state.tokens.anna });
  check(Array.isArray(myLegitimacy.delegations), 'своя легитимность читается');
  const tasks = await request('GET', '/api/tasks?sort=price', { token: state.tokens.anna });
  check(Array.isArray(tasks), 'раздел задач читается');

  // 14. Сохраняем итог прогона, чтобы им можно было открыть данные в браузере.
  const { writeFile } = await import('node:fs/promises');
  await writeFile(
    path.join(here, 'last-run.json'),
    JSON.stringify({
      finishedAt: new Date().toISOString(),
      baseUrl,
      ids: state.ids,
      userIds: state.userIds,
      steps: state.steps,
    }, null, 2),
    'utf8',
  );

  console.log('\n════════════════════════════════════════');
  console.log(`Готово. Шагов: ${state.steps.length}`);
  console.log(`Предложение: ${baseUrl}/proposals/${state.ids.proposal}`);
  console.log(`Задача:      ${baseUrl}/tasks/${state.ids.task}`);
  console.log(`Постоянная:  ${baseUrl}/tasks/${state.ids.standingTask}`);
  console.log(`Логины/пароли: scripts/e2e/accounts.json`);
  console.log(`Итог прогона:  scripts/e2e/last-run.json`);
}

main().catch((error) => {
  console.error('\n✗ Прогон остановлен');
  console.error(error instanceof Error ? error.message : error);
  process.exitCode = 1;
});
