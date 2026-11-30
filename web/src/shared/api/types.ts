/**
 * Типы ответов сервера — зеркало DTO из `backend/…/web/dto`.
 *
 * <p>Клиент не выводит правила из этих полей: порядок, счётчики, значимость,
 * остаток бюджета и шкала поддержки уже посчитаны сервером (`BR-WEB-5`).
 * Здесь только форма данных.
 */

export type RelevanceMark = 'UP' | 'DOWN';

export type ProposalStage = 'DISCUSSION' | 'IN_WORK' | 'CLOSED' | 'REJECTED';

export type ProposalSort = 'relevant' | 'budget' | 'new';

export type MessageSort = 'relevant' | 'new';

export type MandateEndReason = 'MANDATE_LOST' | 'TASK_CLOSED';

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
  budget: number;
  taskBudget: number | null;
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
  myVote: MyVote | null;
}

export interface ProposalList {
  inWork: Proposal[];
  discussing: Proposal[];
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
  requiredSupport: number;
  taskBudget: number;
  startedAt: string;
  active: boolean;
  endReason: MandateEndReason | null;
}

export interface LegitimacyBoard {
  proposalId: string;
  candidates: Candidate[];
  leader: Leader | null;
  myDelegation: string | null;
  total: number;
  members: number;
}

export interface Delegation {
  proposalId: string;
  proposalTitle: string;
  candidateId: string | null;
  candidateName: string | null;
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

export interface Report {
  proposalId: string;
  files: Attachment[];
  expenses: BudgetExpense[];
  budget: number;
  spent: number;
  remaining: number;
}

export interface MyClosureVote {
  completed: boolean;
  castAt: string;
}

export interface ClosureState {
  proposalId: string;
  stage: ProposalStage;
  open: boolean;
  votesFor: number;
  votesAgainst: number;
  members: number;
  deadline: string | null;
  status: string | null;
  myVote: MyClosureVote | null;
  leaderId: string | null;
  leaderName: string | null;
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

export interface ProposalEvent {
  type: 'MESSAGE_POSTED' | 'VOTE_CHANGED' | 'REPORT_POSTED' | 'TASK_CLOSED' | 'ready';
  proposalId: string | null;
  at: string;
}
