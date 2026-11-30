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

export type ProposalSort = 'relevant' | 'budget' | 'new';

/** Сортировка задач: по цене действующего лидера или по новизне (`BR-RANK-4`). */
export type TaskSort = 'price' | 'new';

export type MessageSort = 'relevant' | 'new';

/**
 * Почему кончился мандат (`BR-LEADER-9`, `BR-LEADER-10`, `BR-LIFE-9`).
 *
 * <p>`OVERTAKEN` — лидера обошёл более поддержанный кандидат; `UNSUPPORTED` —
 * поддержка кончилась; `TASK_CLOSED` — задача закрыта сообществом. Порога
 * удержания больше нет, поэтому `MANDATE_LOST` не существует.
 */
export type MandateEndReason = 'OVERTAKEN' | 'UNSUPPORTED' | 'TASK_CLOSED';

export type JoinRequestStatus = 'PENDING' | 'ACCEPTED' | 'REJECTED';

export interface AuthResponse {
  token: string;
  expiresAt: string;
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
  member: boolean;
  communityId: string | null;
}

export interface MyVote {
  inFavor: boolean;
  castAt: string;
}

export interface Proposal {
  id: string;
  title: string;
  description: string;
  authorId: string;
  authorName: string;
  /** Утверждённый потолок бюджета (`BR-BUDGET-2`). */
  budget: number;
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
}

/**
 * Задача — работа по принятому предложению (`BR-TASK-2`, `BR-TASK-3`).
 *
 * <p>`leader` — ответ сервера на вопрос «я ли лидер этой задачи». Клиент по
 * нему показывает кнопки отчёта и закрытия и не выводит это правило сам: у
 * клиента нет данных о мандате (`BR-WEB-5`).
 */
export interface Task {
  id: string;
  /** Предложение, из которого создана задача (`BR-TASK-2`). */
  proposalId: string;
  title: string;
  description: string;
  /** Потолок, утверждённый сообществом (`BR-BUDGET-2`). */
  ceiling: number;
  /** Цена действующего лидера; `null`, пока лидера нет (`BR-BUDGET-3`). */
  taskBudget: number | null;
  stage: TaskStage;
  leaderId: string | null;
  leaderName: string | null;
  createdAt: string;
  decidedAt: string | null;
  closureOpen: boolean;
  /** Действующий лидер смотрит на задачу — кнопки отчёта и закрытия. */
  leader: boolean;
}

/** Главный список двумя разделами (`BR-RANK-5`, `BR-WEB-8`). */
export interface ProposalList {
  tasks: Task[];
  proposals: Proposal[];
}

export interface Message {
  id: string;
  authorId: string;
  authorName: string;
  body: string;
  createdAt: string;
  up: number;
  down: number;
  relevance: number;
  waitingForReview: boolean;
  myMark: RelevanceMark | null;
  canMark: boolean;
  replies: Message[];
}

export interface Thread {
  messages: Message[];
}

export interface Candidate {
  memberId: string;
  displayName: string;
  support: number;
  reputation: number;
  price: number;
  me: boolean;
}

export interface Leader {
  memberId: string;
  displayName: string;
  support: number;
  initialSupport: number;
  taskBudget: number;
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

export interface Delegation {
  taskId: string | null;
  proposalId: string | null;
  title: string;
  recipientId: string | null;
  recipientName: string | null;
}

export interface MyLegitimacy {
  reputation: number;
  delegations: Delegation[];
}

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
  amount: number;
  note: string | null;
  createdAt: string;
}

export interface ReportComment {
  id: string;
  authorId: string;
  authorName: string;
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
  body: string;
  createdAt: string;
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
  budget: number;
  spent: number;
  remaining: number;
  /** Публиковать отчёт может только действующий лидер в задаче в работе. */
  canReport: boolean;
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
  reputationAwarded: number;
}

export interface JoinRequest {
  id: string;
  applicantId: string;
  applicantName: string;
  about: string | null;
  avatarPath: string | null;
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
