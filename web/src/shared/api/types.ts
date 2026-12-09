/**
 * Типы ответов сервера — зеркало DTO из `backend/…/web/dto`.
 *
 * <p>Клиент не выводит правила из этих полей: порядок, счётчики, значимость,
 * остаток бюджета и шкала поддержки уже посчитаны сервером (`BR-WEB-5`).
 * Здесь только форма данных.
 *
 * <p>Предложение и задача — разные сущности (`BR-TASK-1`): у предложения
 * спрашивают «делаем ли», у задачи — «как идёт работа». Поэтому у них разные
 * стадии, разные адреса и разные владельцы легитимности.
 */

export type RelevanceMark = 'UP' | 'DOWN';

/** Стадия предложения: обсуждение, принято, отклонено (`BR-LIFE-2`). */
export type ProposalStage = 'DISCUSSION' | 'ACCEPTED' | 'REJECTED';

/** Стадия задачи: в работе или закрыта (`BR-TASK-5`). */
export type TaskStage = 'IN_WORK' | 'CLOSED';

/**
 * Стадия подзадачи (`BR-SUB-5`).
 *
 * <p>«На проверке» — отдельная стадия, а не флаг: без неё заявление исполнителя
 * и подтверждение лидера были бы одним действием, и правило «лидер закрывает
 * только заявленную подзадачу» нечем было бы проверить.
 */
export type SubtaskStage = 'IN_WORK' | 'ON_REVIEW' | 'CLOSED';

/**
 * Кем был автор отчёта в момент публикации (`BR-SUB-4`).
 *
 * <p>Снимок, а не текущий мандат: к моменту чтения лидер мог смениться, а
 * отчёт остаётся отчётом того, кто его написал.
 */
export type ReportAuthorRole = 'LEADER' | 'EXECUTOR';

export type ProposalSort = 'relevant' | 'budget' | 'new';

/** Сортировка задач: по цене действующего лидера или по новизне (`BR-RANK-4`). */
export type TaskSort = 'price' | 'new';

export type MessageSort = 'relevant' | 'new';

/**
 * Почему кончился мандат (`BR-LEADER-9`, `BR-LEADER-10`, `BR-LIFE-9`,
 * `BR-WORK-5`).
 *
 * <p>`OVERTAKEN` — лидера обошёл более поддержанный кандидат; `UNSUPPORTED` —
 * поддержка кончилась; `TASK_CLOSED` — задача закрыта сообществом;
 * `CONFIRMATION_MISSED` — держатель постоянной работы не подтвердил
 * продолжение. Порога удержания больше нет, поэтому `MANDATE_LOST` не
 * существует.
 */
export type MandateEndReason =
  | 'OVERTAKEN'
  | 'UNSUPPORTED'
  | 'TASK_CLOSED'
  | 'CONFIRMATION_MISSED';

export type JoinRequestStatus = 'PENDING' | 'ACCEPTED' | 'REJECTED';

export interface AuthResponse {
  token: string;
  /** Момент истечения; `null` у бессрочного токена (`BR-WEB-4`). */
  expiresAt: string | null;
  userId: string;
  login: string;
  displayName: string;
  member: boolean;
  communityId: string | null;
}

export interface Profile {
  id: string;
  login: string;
  displayName: string;
  about: string | null;
  avatarPath: string | null;
  /** Есть ли фото профиля (`BR-WEB-12`); решает сервер, а не наличие пути. */
  hasAvatar: boolean;
  member: boolean;
  communityId: string | null;
}

export interface MyVote {
  inFavor: boolean;
  castAt: string;
}

/**
 * Вход создания предложения (`BR-WORK-1`, `BR-WORK-2`, `BR-BUDGET-2`,
 * `BR-BUDGET-11`, `BR-BUDGET-13`).
 *
 * <p>Стоимость входит в предложение вместе с видом работы: у разовой это
 * потолок бюджета, у постоянной — ставка в сутки, обязанности и, если человек
 * указал, денежный бюджет на месяц. Отдельного голосования о цене нет
 * (`BR-LIFE-4`), поэтому клиент присылает ровно то, за что сообщество будет
 * голосовать.
 *
 * <p>Потолок разовой работы необязателен: без него работа считается бесплатной
 * (`BR-BUDGET-2`). Поэтому в форме пустое поле уходит как `null`, а не как
 * число: «денег нет» и «ноль рублей» — разные состояния (`BR-BUDGET-12`).
 */
export type CreateProposalInput =
  | {
      kind?: 'ONE_OFF';
      title: string;
      description: string;
      budget: number | null;
      /** Совещательные опросы описания (`BR-POLL-2`); `undefined` — их нет. */
      polls?: CreatePollInput[];
    }
  | {
      kind: 'STANDING';
      title: string;
      description: string;
      /** Денежный бюджет на месяц; `null` — денег нет (`BR-BUDGET-13`). */
      monthlyBudget: number | null;
      rate: number;
      duties: string;
      /** Срок; `null` — бессрочная работа (`BR-WORK-7`). */
      termEnd: string | null;
      /** Совещательные опросы описания (`BR-POLL-2`); `undefined` — их нет. */
      polls?: CreatePollInput[];
    };

/**
 * Изображение описания (`BR-FORMAT-3`).
 *
 * <p>`url` — адрес файла, закрытого токеном. В `src` он не годится: браузер не
 * приложит `Authorization` (`BR-PRIV-1`). Клиент качает файл по `id` через
 * `api.proposalImage`, а `url` нужен лишь тем, кто показывает адрес как есть.
 */
export interface ProposalImage {
  id: string;
  url: string;
  contentType: string;
}

/**
 * Вариант совещательного опроса с числом выбравших (`BR-POLL-4`).
 *
 * <p>`votes` считает сервер: клиент не выводит его из общего числа ответов
 * (`BR-WEB-5`).
 */
export interface PollOption {
  id: string;
  label: string;
  votes: number;
}

/**
 * Совещательный опрос внутри описания (`BR-POLL-1` – `BR-POLL-5`).
 *
 * <p>Здесь нет ни срока, ни победителя: опрос — мнение, а решение принимает
 * голосование сообщества. `canAnswer` — ответ сервера на вопрос «можно ли
 * ответить сейчас»: после решения предложения опрос только читается
 * (`BR-POLL-5`).
 */
export interface Poll {
  /** Ключ из якоря `[[poll:<key>]]` — по нему опрос находит место в тексте. */
  key: string;
  question: string;
  options: PollOption[];
  /** Сколько человек всего ответили. */
  answers: number;
  /** Свой выбор; `null` — не отвечал. */
  myOptionId: string | null;
  canAnswer: boolean;
}

/** Опрос, который автор присылает вместе с описанием (`BR-POLL-2`). */
export interface CreatePollInput {
  key: string;
  question: string;
  /** Варианты по порядку: от двух до десяти. */
  options: string[];
}

export interface Proposal {
  id: string;
  title: string;
  description: string;
  authorId: string;
  authorName: string;
  /** Есть ли у автора фото (`BR-WEB-12`). */
  authorHasAvatar: boolean;
  /** Утверждённый потолок бюджета (`BR-BUDGET-2`); `null` — работы без денег. */
  budget: number | null;
  /** Денежный бюджет постоянной работы на месяц (`BR-BUDGET-13`); иначе `null`. */
  monthlyBudget: number | null;
  /** Вид работы (`BR-WORK-1`). */
  kind: WorkKind;
  /** Ставка признания в сутки; `null` у разовой работы (`BR-WORK-2`). */
  rate: number | null;
  /** Обязанности постоянной работы; `null` у разовой (`BR-WORK-1`). */
  duties: string | null;
  /** Срок постоянной работы; `null` — бессрочная или разовая (`BR-WORK-7`). */
  termEnd: string | null;
  stage: ProposalStage;
  votesFor: number;
  votesAgainst: number;
  participants: number;
  up: number;
  down: number;
  relevance: number;
  waitingForReview: boolean;
  myMark: RelevanceMark | null;
  canMark: boolean;
  createdAt: string;
  decidedAt: string | null;
  votingDeadline: string | null;
  votingClosed: boolean;
  votingStatus: string | null;
  /** Задача, созданная решением «делаем»; `null`, пока решения нет (`BR-TASK-1`). */
  taskId: string | null;
  myVote: MyVote | null;
  /** Изображения описания (`BR-FORMAT-3`); в строке списка пусто. */
  images: ProposalImage[];
  /** Совещательные опросы описания (`BR-POLL-4`); в строке списка пусто. */
  polls: Poll[];
}

/**
 * Вид работы (`BR-WORK-1`): разовая задача или постоянная обязанность.
 *
 * <p>Тип задаёт предложение и после решения он не меняется (`BR-TASK-6`).
 */
export type WorkKind = 'ONE_OFF' | 'STANDING';

/**
 * Почему задача закончилась (`BR-TASK-7`).
 *
 * <p>`COMPLETED` — разовая работа признана выполненной; `TERMINATED` —
 * сообщество прекратило постоянную работу; `TERM_EXPIRED` — истёк срок
 * постоянной работы. Причина видна человеку и не переписывается.
 */
export type TaskEndReason = 'COMPLETED' | 'TERMINATED' | 'TERM_EXPIRED';

/**
 * Состояние постоянной работы на странице задачи (`BR-WORK-2` – `BR-WORK-6`).
 *
 * <p>Все числа считает сервер (`BR-WEB-5`): число подписчиков, покрытие,
 * недобор и свою долю. Клиент не выводит их из ставки сам — деление с остатком
 * по кругу это правило, и оно не должно разъезжаться между экранами.
 *
 * <p>`canSubscribe`, `canConfirm` и `canComplain` — ответы сервера на вопрос
 * «что человек может сделать», а не расчёт клиента: у клиента нет данных о
 * мандате и открытой претензии.
 */
export interface StandingState {
  /** Ставка признания в сутки (`BR-WORK-2`). */
  rate: number;
  /** Срок; `null` — работа бессрочная (`BR-WORK-1`). */
  termEnd: string | null;
  subscribers: number;
  /** Сколько ставки покрыто подписками за период. */
  covered: number;
  /** Недобор: ставка минус покрытое (`BR-WORK-4`). */
  shortfall: number;
  /** Своя доля в сутки, если человек подписан; иначе `null`. */
  myShare: number | null;
  subscribed: boolean;
  canSubscribe: boolean;
  /** Текущий человек — действующий держатель. */
  holder: boolean;
  /** Начало текущих суток — период, который подтверждают. */
  periodStart: string;
  /** Когда держатель подтвердил текущий период; `null` — ещё нет (`BR-WORK-5`). */
  periodConfirmedAt: string | null;
  canConfirm: boolean;
  /** Идёт ли разбор претензии (`BR-WORK-6`). */
  complaintOpen: boolean;
  /** Чем сейчас кончается разбор — словами сервера (`BR-VOTE-17`). */
  complaintStatus: string | null;
  /** Когда голосование по претензии закроется само. */
  complaintDeadline: string | null;
  /** Свой голос по претензии: `true` «прекратить», `false` «продолжать», `null` — не голосовал. */
  myComplaintVote: boolean | null;
  canComplain: boolean;
  /** Денежный бюджет работы на календарный месяц (`BR-BUDGET-13`); `null` — денег нет. */
  monthlyBudget: number | null;
  /** Остаток текущего месяца (`BR-BUDGET-14`); `null`, если бюджета нет. */
  monthRemaining: number | null;
}

/**
 * Задача — работа по принятому предложению (`BR-TASK-2`, `BR-TASK-3`).
 *
 * <p>`leader` — ответ сервера на вопрос «я ли лидер этой задачи». Клиент по
 * нему показывает кнопки отчёта и закрытия и не выводит это правило сам: у
 * клиента нет данных о мандате (`BR-WEB-5`).
 *
 * <p>`standing` есть только у постоянной работы; у разовой он `null`, и клиент
 * по этому признаку решает, какой карточке что показывать (`BR-TASK-3`).
 */
export interface Task {
  id: string;
  /** Предложение, из которого создана задача (`BR-TASK-2`). */
  proposalId: string;
  title: string;
  description: string;
  /** Вид работы (`BR-TASK-6`). */
  kind: WorkKind;
  /** Почему задача закончилась; `null` — ещё в работе (`BR-TASK-7`). */
  endReason: TaskEndReason | null;
  /** Потолок, утверждённый сообществом (`BR-BUDGET-2`); `null` — денег нет. */
  ceiling: number | null;
  /** Цена действующего лидера; `null`, пока лидера нет (`BR-BUDGET-3`). */
  taskBudget: number | null;
  stage: TaskStage;
  leaderId: string | null;
  leaderName: string | null;
  /** Есть ли у лидера фото (`BR-WEB-12`). */
  leaderHasAvatar: boolean;
  createdAt: string;
  decidedAt: string | null;
  closureOpen: boolean;
  /** Действующий лидер смотрит на задачу — кнопки отчёта и закрытия. */
  leader: boolean;
  /** Сколько подзадач открыто — число считает сервер (`BR-SUB-8`). */
  openSubtasks: number;
  /** Сколько подзадач закрыто — число считает сервер (`BR-SUB-8`). */
  closedSubtasks: number;
  /** Может ли текущий человек создать подзадачу (`BR-SUB-1`). */
  canDecompose: boolean;
  /** Ставка, подписки и подтверждение; `null` — работа разовая (`BR-WORK-4`). */
  standing: StandingState | null;
  /** Изображения описания (`BR-FORMAT-3`); в строке списка пусто. */
  images: ProposalImage[];
  /** Совещательные опросы описания (`BR-POLL-4`); в строке списка пусто. */
  polls: Poll[];
}

/**
 * Подзадача в дереве задачи (`BR-SUB-1` – `BR-SUB-9`).
 *
 * <p>`depth` задаёт отступ: дерево приходит плоским списком в порядке обхода, и
 * клиент только рисует присланное (`BR-SUB-8`). Вложенных `children` нет —
 * иначе клиент собирал бы дерево сам, а порядок и вложенность разъехались бы с
 * серверными.
 *
 * <p>`executorId` — конкретный человек: сервер уже сложил «пусто значит лидер»
 * (`BR-SUB-3`). `executorAssigned` отличает исполняющего лидера от явно
 * назначенного исполнителя, который оказался тем же лидером.
 */
export interface Subtask {
  id: string;
  taskId: string;
  parentId: string | null;
  /** Глубина в дереве; `0` — верхний уровень. */
  depth: number;
  title: string;
  description: string;
  stage: SubtaskStage;
  /** Подпись стадии с сервера (`BR-WEB-5`). */
  stageLabel: string;
  executorId: string | null;
  executorName: string | null;
  executorHasAvatar: boolean;
  executorAssigned: boolean;
  leaderId: string | null;
  leaderName: string | null;
  leaderHasAvatar: boolean;
  createdAt: string;
  claimedAt: string | null;
  closedAt: string | null;
  canReport: boolean;
  canClaim: boolean;
  canConfirm: boolean;
  canReturn: boolean;
  canAssignExecutor: boolean;
  canDecompose: boolean;
  /** Ветка заморожена: задача закрыта (`BR-SUB-9`). */
  frozen: boolean;
}

/** Дерево подзадач задачи плоским списком (`BR-SUB-8`). */
export interface SubtaskTree {
  taskId: string;
  subtasks: Subtask[];
  canDecompose: boolean;
}

/**
 * Отчёты подзадачи (`BR-SUB-4`).
 *
 * <p>Бюджета и трат здесь нет: у подзадачи их не бывает (`BR-SUB-6`). Бюджет
 * задачи клиент берёт из отчётов задачи — `taskId` для этого и приходит.
 */
export interface SubtaskReport {
  subtaskId: string;
  taskId: string;
  reports: ReportEntry[];
  canReport: boolean;
  /** Ветка заморожена: задача закрыта, отчёты и комментарии только читаются (`BR-SUB-9`). */
  frozen: boolean;
}

/**
 * Подзадача, которую человек исполняет, — строка профиля (`BR-SUB-11`).
 *
 * <p>`stage` — подпись стадии с сервера (`BR-WEB-5`).
 */
export interface MyExecutingSubtask {
  subtaskId: string;
  taskId: string;
  taskTitle: string;
  title: string;
  stage: string;
}

export interface Message {
  id: string;
  authorId: string;
  authorName: string;
  /** Есть ли у автора фото (`BR-WEB-12`). */
  authorHasAvatar: boolean;
  body: string;
  createdAt: string;
  up: number;
  down: number;
  relevance: number;
  waitingForReview: boolean;
  myMark: RelevanceMark | null;
  canMark: boolean;
  /** Уровень в ветке: 1 — комментарий, 2 — ответ, 3 — ответ на ответ (`BR-DISC-9`). */
  depth: number;
  /** Может ли текущий человек ответить по `BR-DISC-9` (`BR-WEB-15`). */
  canReply: boolean;
  replies: Message[];
}

export interface Thread {
  messages: Message[];
}

export interface Candidate {
  memberId: string;
  displayName: string;
  /** Есть ли у кандидата фото (`BR-WEB-12`). */
  hasAvatar: boolean;
  support: number;
  /** Цена кандидата; `null` — не названа или у постоянной работы (`BR-BUDGET-12`). */
  price: number | null;
  me: boolean;
}

export interface Leader {
  memberId: string;
  displayName: string;
  /** Есть ли у лидера фото (`BR-WEB-12`). */
  hasAvatar: boolean;
  support: number;
  initialSupport: number;
  /** Бюджет, за который работает лидер; `null` — мандат не действует или денег нет. */
  taskBudget: number | null;
  startedAt: string;
  active: boolean;
  endReason: MandateEndReason | null;
}

/**
 * Доска легитимности. Адрес определяет, о чём она: во время обсуждения — о
 * предложении (`proposalId`), после решения — о задаче (`taskId`)
 * (`BR-LEGIT-2`).
 */
export interface LegitimacyBoard {
  proposalId: string | null;
  taskId: string | null;
  candidates: Candidate[];
  leader: Leader | null;
  myDelegation: string | null;
  total: number;
  members: number;
}

/**
 * Передача доверия по одной задаче или одному предложению (`BR-LEGIT-2`,
 * `BR-LEGIT-5`, `BR-LEGIT-7`).
 *
 * <p>`stage` — подпись стадии с сервера: у задачи и у предложения свои стадии,
 * поэтому здесь строка, а не перечисление. Клиент показывает её как есть
 * (`BR-WEB-5`) и не выводит статус из дат сам.
 */
export interface Delegation {
  taskId: string | null;
  proposalId: string | null;
  title: string;
  recipientId: string | null;
  recipientName: string | null;
  /** Есть ли у получателя фото (`BR-WEB-12`). */
  recipientHasAvatar: boolean;
  /** Подпись стадии задачи или предложения (`BR-LEGIT-7`). */
  stage: string;
  /** Идёт ли голосование о закрытии задачи (`BR-LIFE-8`). */
  closureOpen: boolean;
}

/**
 * Запас признания глазами клиента (`BR-RECOG-2`).
 *
 * <p>Все три числа считает сервер: клиент не выводит остаток из дат и жестов
 * (`BR-WEB-5`). Норма — сколько возвращается за сутки, потолок — выше него
 * запас не копится.
 */
export interface RecognitionSupply {
  balance: number;
  dailyNorm: number;
  cap: number;
}

/** Вид работы, за которую передают признание (`BR-RECOG-3`). */
export type RecognitionSubjectKind = 'TASK' | 'SUBTASK';

/**
 * Запись витрины репутации: кто, за какую работу и сколько (`BR-RECOG-4`).
 *
 * <p>`reason` — основание начисления подписью сервера: у исторических записей
 * это закрытие задачи, у новых — признание. Клиент показывает подпись и не
 * выводит её сам (`BR-WEB-5`).
 */
export interface ReputationEntry {
  id: string;
  fromId: string | null;
  fromName: string | null;
  fromHasAvatar: boolean;
  subject: {
    kind: RecognitionSubjectKind;
    id: string;
    title: string;
    /** Задача подзадачи; `null`, если работа — сама задача (`BR-WEB-8`). */
    taskId: string | null;
  } | null;
  points: number;
  reason: string;
  createdAt: string;
}

export interface MyLegitimacy {
  reputation: number;
  delegations: Delegation[];
}

/**
 * Свой голос по открытому предложению (`BR-VOTE-14`).
 *
 * <p>`votingStatus`, `decideAt` и `secondsRemaining` — ответ сервера, а не
 * расчёт клиента: клиент показывает их как есть (`BR-WEB-5`, `BR-WEB-11`).
 */
export interface MyOpenVote {
  proposalId: string;
  title: string;
  /** Подпись стадии предложения с сервера. */
  stage: string;
  inFavor: boolean;
  castAt: string;
  votesFor: number;
  votesAgainst: number;
  /** Подпись состояния голосования: что ждём и когда решится. */
  votingStatus: string;
  decideAt: string;
  secondsRemaining: number;
}

/**
 * Задача с действующим мандатом лидера (`BR-LEADER-12`).
 *
 * <p>`support` — уже посчитанная легитимность задачи, `taskBudget` — цена
 * лидера; обе величины приходят с сервера (`BR-WEB-5`).
 */
export interface MyLeaderTask {
  taskId: string;
  proposalId: string;
  title: string;
  /** Подпись стадии задачи с сервера. */
  stage: string;
  closureOpen: boolean;
  support: number;
  taskBudget: number | null;
  startedAt: string;
}

/**
 * Сводка профиля одним ответом (`BR-WEB-11`): экран — один момент времени,
 * поэтому все блоки приходят из одного запроса.
 */
export interface MyOverview {
  profile: Profile;
  reputation: number;
  /** Записи, из которых сложилась репутация (`BR-RECOG-4`). */
  reputationEntries: ReputationEntry[];
  /** Мой запас признания и норма (`BR-RECOG-2`). */
  recognition: RecognitionSupply;
  delegations: Delegation[];
  openVotes: MyOpenVote[];
  leaderTasks: MyLeaderTask[];
  /** Подзадачи, где человек исполнитель (`BR-SUB-11`). */
  executingSubtasks: MyExecutingSubtask[];
}

/**
 * Краткая карточка члена сообщества в списке (`BR-JOIN-8`, `BR-JOIN-9`).
 *
 * <p>Краткая карточка не повторяет профиль: голоса и передачи доверия живут
 * только в `MemberProfile` (`BR-JOIN-9`). `reputation` и `joinedAt` считает
 * сервер (`BR-WEB-5`); клиент по `BR-WEB-14` их только упорядочивает.
 */
export interface MemberSummary {
  id: string;
  displayName: string;
  about: string | null;
  avatarPath: string | null;
  /** Есть ли фото (`BR-WEB-12`); решает сервер. */
  hasAvatar: boolean;
  /** Дата вступления — значение сервера, клиент её не выводит (`BR-WEB-14`). */
  joinedAt: string;
  reputation: number;
}

/**
 * Голос человека по предложению — как его видит сообщество (`BR-VOTE-16`).
 *
 * <p>Отличие от `MyOpenVote`: здесь и голоса по уже решённым предложениям, и
 * поэтому нет остатка срока. `stage` и `votingStatus` — подписи сервера
 * (`BR-WEB-5`); `taskId` ведёт туда, где решение живёт дальше (`BR-TASK-1`).
 */
export interface MemberVote {
  proposalId: string;
  title: string;
  stage: string;
  inFavor: boolean;
  castAt: string;
  votesFor: number;
  votesAgainst: number;
  votingStatus: string;
  taskId: string | null;
}

/**
 * Профиль другого члена сообщества одним ответом (`BR-JOIN-9`, `BR-WEB-13`).
 *
 * <p>`votes` и `delegations` приходят из того же ответа, что карточка: экран
 * показывает один момент времени. `reputation` дублирует `member.reputation`
 * осознанно — так же, как в `MyOverview`.
 */
export interface MemberProfile {
  member: MemberSummary;
  /**
   * Когда человек зарегистрировал аккаунт (`BR-JOIN-9`).
   *
   * <p>Отдельно от `member.joinedAt`: регистрация — появление в системе,
   * вступление — приём в сообщество. Профиль показывает обе даты, потому что
   * только он и различает их; строка списка несёт одну дату вступления.
   */
  registeredAt: string;
  reputation: number;
  /** Записи, из которых сложилась репутация (`BR-RECOG-4`). */
  reputationEntries: ReputationEntry[];
  votes: MemberVote[];
  delegations: Delegation[];
}

/**
 * Порядок списка членов выбирает человек (`BR-WEB-14`).
 *
 * <p>Это единственный список, который клиент сортирует сам (`BR-WEB-5`):
 * значения для порядка по-прежнему считает сервер.
 */
export type MemberSort = 'name' | 'joined' | 'reputation';

export interface Attachment {
  id: string;
  fileName: string;
  contentType: string;
  sizeBytes: number;
  authorId: string;
  authorName: string;
  createdAt: string;
  url: string;
}

export interface BudgetExpense {
  id: string;
  memberId: string;
  memberName: string;
  /** Есть ли у потратившего фото (`BR-WEB-12`). */
  memberHasAvatar: boolean;
  amount: number;
  note: string | null;
  createdAt: string;
}

export interface ReportComment {
  id: string;
  authorId: string;
  authorName: string;
  /** Есть ли у автора фото (`BR-WEB-12`). */
  authorHasAvatar: boolean;
  body: string;
  createdAt: string;
  up: number;
  down: number;
  relevance: number;
  waitingForReview: boolean;
  myMark: RelevanceMark | null;
  canMark: boolean;
  /** Ответ лидера; `null` — комментарий без ответа (`BR-DISC-8`). */
  reply: ReportComment | null;
}

/** Отчёт лидера — отдельная запись под задачей (`BR-LIFE-7`, `BR-REPORT-1`). */
export interface ReportEntry {
  id: string;
  authorId: string;
  authorName: string;
  /** Есть ли у автора фото (`BR-WEB-12`). */
  authorHasAvatar: boolean;
  body: string;
  createdAt: string;
  /** Кем был автор в момент публикации (`BR-SUB-4`); снимок, а не мандат. */
  authorRole: ReportAuthorRole;
  up: number;
  down: number;
  myMark: RelevanceMark | null;
  canMark: boolean;
  files: Attachment[];
  comments: ReportComment[];
}

export interface Report {
  taskId: string;
  /** Отчёты в порядке создания — клиент не пересортировывает (`BR-REPORT-1`). */
  reports: ReportEntry[];
  expenses: BudgetExpense[];
  /** Бюджет работы; `null` — денег нет, денежный блок не показывается (`BR-WEB-15`). */
  budget: number | null;
  spent: number;
  /** Остаток; `null` вместе с бюджетом (`BR-WEB-5`). */
  remaining: number | null;
  /** Публиковать отчёт может только действующий лидер в задаче в работе. */
  canReport: boolean;
  /** Тратить может действующий лидер, если у работы есть бюджет (`BR-BUDGET-4`). */
  canSpend: boolean;
}

export interface MyClosureVote {
  completed: boolean;
  castAt: string;
}

export interface ClosureState {
  taskId: string;
  proposalId: string;
  /** Стадия задачи, а не предложения (`BR-TASK-5`). */
  stage: TaskStage;
  open: boolean;
  leaderId: string | null;
  votesFor: number;
  votesAgainst: number;
  myVote: MyClosureVote | null;
  deadline: string | null;
  status: string | null;
}

export interface JoinRequest {
  id: string;
  applicantId: string;
  applicantName: string;
  about: string | null;
  avatarPath: string | null;
  /** Есть ли у заявки фото (`BR-WEB-12`). */
  hasAvatar: boolean;
  status: JoinRequestStatus;
  createdAt: string;
  decidedAt: string | null;
  accepts: number;
  votes: number;
  required: number;
  votedByMe: boolean;
}

/**
 * Событие потока `/api/events`. Данных не несёт — только «что и где
 * изменилось»: клиент перезапрашивает задачу или предложение (`BR-WEB-6`).
 */
export interface ProposalEvent {
  type: 'MESSAGE_POSTED' | 'VOTE_CHANGED' | 'REPORT_POSTED' | 'TASK_CLOSED' | 'ready';
  taskId: string | null;
  proposalId: string | null;
  at: string;
}
