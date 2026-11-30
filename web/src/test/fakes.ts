import type { EventListener, RealtimeClient, StatusListener } from '../shared/realtime/realtime';
import type {
  ClosureState,
  JoinRequest,
  LegitimacyBoard,
  Message,
  MyLegitimacy,
  Profile,
  Proposal,
  ProposalEvent,
  ProposalList,
  Report,
  ReportComment,
  ReportEntry,
  Task,
  Thread,
} from '../shared/api/types';

/** Наблюдатель живых обновлений без сети: тест сам «публикует» событие. */
export interface MemoryRealtime extends RealtimeClient {
  emit(event: ProposalEvent): void;
}

export function createMemoryRealtime(): MemoryRealtime {
  const listeners = new Set<EventListener>();
  const statusListeners = new Set<StatusListener>();
  return {
    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    subscribeStatus(listener) {
      statusListeners.add(listener);
      return () => statusListeners.delete(listener);
    },
    start() {},
    stop() {},
    emit(event) {
      for (const listener of listeners) {
        listener(event);
      }
    },
  };
}

export const testProfile: Profile = {
  id: 'u1',
  login: 'anna',
  displayName: 'Анна',
  about: null,
  avatarPath: null,
  member: true,
  communityId: 'c1',
};

export function makeProposal(overrides: Partial<Proposal> = {}): Proposal {
  return {
    id: 'p1',
    title: 'Аренда помещения для лекции',
    description: 'Нужен зал на субботу',
    authorId: 'u2',
    authorName: 'Борис',
    budget: 10_000,
    stage: 'DISCUSSION',
    votesFor: 2,
    votesAgainst: 1,
    participants: 5,
    up: 3,
    down: 0,
    relevance: 3,
    waitingForReview: false,
    myMark: null,
    canMark: true,
    createdAt: '2026-11-01T10:00:00Z',
    decidedAt: null,
    votingDeadline: '2026-11-03T10:00:00Z',
    votingClosed: false,
    votingStatus: null,
    taskId: null,
    myVote: null,
    ...overrides,
  };
}

export function makeTask(overrides: Partial<Task> = {}): Task {
  return {
    id: 't1',
    proposalId: 'p1',
    title: 'Аренда помещения для лекции',
    description: 'Нужен зал на субботу',
    ceiling: 10_000,
    taskBudget: 9_000,
    stage: 'IN_WORK',
    leaderId: 'u2',
    leaderName: 'Борис',
    createdAt: '2026-11-03T10:00:00Z',
    decidedAt: null,
    closureOpen: false,
    leader: false,
    ...overrides,
  };
}

export function makeList(overrides: Partial<ProposalList> = {}): ProposalList {
  return { tasks: [], proposals: [], ...overrides };
}

export function makeJoinRequest(overrides: Partial<JoinRequest> = {}): JoinRequest {
  return {
    id: 'j1',
    applicantId: 'u9',
    applicantName: 'Гость',
    about: 'Хочу участвовать',
    avatarPath: null,
    status: 'PENDING',
    createdAt: '2026-11-01T10:00:00Z',
    decidedAt: null,
    accepts: 1,
    votes: 3,
    required: 4,
    votedByMe: false,
    ...overrides,
  };
}

export function makeMessage(overrides: Partial<Message> = {}): Message {
  return {
    id: 'm1',
    authorId: 'u2',
    authorName: 'Борис',
    body: 'Предлагаю начать в субботу',
    createdAt: '2026-11-01T10:00:00Z',
    up: 2,
    down: 0,
    relevance: 2,
    waitingForReview: false,
    myMark: null,
    canMark: true,
    replies: [],
    ...overrides,
  };
}

export function makeThread(messages: Message[] = []): Thread {
  return { messages };
}

export function makeLegitimacyBoard(overrides: Partial<LegitimacyBoard> = {}): LegitimacyBoard {
  return {
    proposalId: 'p1',
    taskId: null,
    candidates: [],
    leader: null,
    myDelegation: null,
    total: 0,
    members: 5,
    ...overrides,
  };
}

export function makeReportComment(overrides: Partial<ReportComment> = {}): ReportComment {
  return {
    id: 'rc1',
    authorId: 'u3',
    authorName: 'Вера',
    body: 'А где фото?',
    createdAt: '2026-11-04T10:00:00Z',
    up: 1,
    down: 0,
    relevance: 1,
    waitingForReview: false,
    myMark: null,
    canMark: true,
    reply: null,
    ...overrides,
  };
}

export function makeReportEntry(overrides: Partial<ReportEntry> = {}): ReportEntry {
  return {
    id: 'r1',
    authorId: 'u2',
    authorName: 'Борис',
    body: 'Зал забронирован',
    createdAt: '2026-11-04T10:00:00Z',
    up: 2,
    down: 0,
    myMark: null,
    canMark: true,
    files: [],
    comments: [],
    ...overrides,
  };
}

export function makeReport(overrides: Partial<Report> = {}): Report {
  return {
    taskId: 't1',
    reports: [],
    expenses: [],
    budget: 10_000,
    spent: 2_500,
    remaining: 7_500,
    canReport: false,
    ...overrides,
  };
}

export function makeClosure(overrides: Partial<ClosureState> = {}): ClosureState {
  return {
    taskId: 't1',
    proposalId: 'p1',
    stage: 'IN_WORK',
    open: false,
    leaderId: 'u2',
    votesFor: 0,
    votesAgainst: 0,
    myVote: null,
    deadline: null,
    status: null,
    reputationAwarded: 0,
    ...overrides,
  };
}

export function makeMyLegitimacy(overrides: Partial<MyLegitimacy> = {}): MyLegitimacy {
  return { reputation: 4, delegations: [], ...overrides };
}
