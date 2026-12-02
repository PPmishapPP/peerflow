import type { EventListener, RealtimeClient, StatusListener } from '../shared/realtime/realtime';
import type {
  BudgetExpense,
  ClosureState,
  Delegation,
  JoinRequest,
  LegitimacyBoard,
  MemberProfile,
  MemberSummary,
  MemberVote,
  Message,
  MyExecutingSubtask,
  MyLeaderTask,
  MyOpenVote,
  MyOverview,
  Profile,
  Proposal,
  ProposalEvent,
  Report,
  ReportComment,
  ReportEntry,
  Subtask,
  SubtaskReport,
  SubtaskTree,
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
  hasAvatar: false,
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
    authorHasAvatar: false,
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

/** Задача списка: числа подзадач и признаки кнопок считает сервер (`BR-SUB-8`). */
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
    leaderHasAvatar: false,
    createdAt: '2026-11-03T10:00:00Z',
    decidedAt: null,
    closureOpen: false,
    leader: false,
    openSubtasks: 0,
    closedSubtasks: 0,
    canDecompose: false,
    ...overrides,
  };
}

export function makeSubtask(overrides: Partial<Subtask> = {}): Subtask {
  return {
    id: 's1',
    taskId: 't1',
    parentId: null,
    depth: 0,
    title: 'Купить петли',
    description: 'Двадцать штук',
    stage: 'IN_WORK',
    stageLabel: 'В работе',
    executorId: 'u2',
    executorName: 'Борис',
    executorHasAvatar: false,
    executorAssigned: false,
    leaderId: 'u2',
    leaderName: 'Борис',
    leaderHasAvatar: false,
    createdAt: '2026-11-04T10:00:00Z',
    claimedAt: null,
    closedAt: null,
    canReport: false,
    canClaim: false,
    canConfirm: false,
    canReturn: false,
    canAssignExecutor: false,
    canDecompose: false,
    frozen: false,
    ...overrides,
  };
}

export function makeSubtaskTree(overrides: Partial<SubtaskTree> = {}): SubtaskTree {
  return { taskId: 't1', subtasks: [], canDecompose: false, ...overrides };
}

export function makeSubtaskReport(overrides: Partial<SubtaskReport> = {}): SubtaskReport {
  return {
    subtaskId: 's1',
    taskId: 't1',
    reports: [],
    canReport: false,
    frozen: false,
    ...overrides,
  };
}

export function makeMyExecutingSubtask(
  overrides: Partial<MyExecutingSubtask> = {},
): MyExecutingSubtask {
  return {
    subtaskId: 's1',
    taskId: 't1',
    taskTitle: 'Аренда помещения для лекции',
    title: 'Купить петли',
    stage: 'В работе',
    ...overrides,
  };
}

export function makeJoinRequest(overrides: Partial<JoinRequest> = {}): JoinRequest {
  return {
    id: 'j1',
    applicantId: 'u9',
    applicantName: 'Гость',
    about: 'Хочу участвовать',
    avatarPath: null,
    hasAvatar: false,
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
    authorHasAvatar: false,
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
    authorHasAvatar: false,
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
    authorHasAvatar: false,
    body: 'Зал забронирован',
    createdAt: '2026-11-04T10:00:00Z',
    authorRole: 'LEADER',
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

/** Трата бюджета: в журнале человек тоже назван, поэтому несёт признак фото. */
export function makeExpense(overrides: Partial<BudgetExpense> = {}): BudgetExpense {
  return {
    id: 'e1',
    memberId: 'u2',
    memberName: 'Борис',
    memberHasAvatar: false,
    amount: 2_500,
    note: 'Печать',
    createdAt: '2026-11-04T10:00:00Z',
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

export function makeDelegation(overrides: Partial<Delegation> = {}): Delegation {
  return {
    taskId: 't1',
    proposalId: null,
    title: 'Аренда помещения для лекции',
    recipientId: 'u2',
    recipientName: 'Борис',
    recipientHasAvatar: false,
    stage: 'В работе',
    closureOpen: false,
    ...overrides,
  };
}

export function makeMyOpenVote(overrides: Partial<MyOpenVote> = {}): MyOpenVote {
  return {
    proposalId: 'p1',
    title: 'Аренда помещения для лекции',
    stage: 'Обсуждение',
    inFavor: true,
    castAt: '2026-11-02T10:00:00Z',
    votesFor: 2,
    votesAgainst: 1,
    votingStatus: 'Идёт обсуждение',
    decideAt: '2026-11-05T10:00:00Z',
    secondsRemaining: 172_800,
    ...overrides,
  };
}

export function makeMyLeaderTask(overrides: Partial<MyLeaderTask> = {}): MyLeaderTask {
  return {
    taskId: 't1',
    proposalId: 'p1',
    title: 'Аренда помещения для лекции',
    stage: 'В работе',
    closureOpen: false,
    support: 3,
    taskBudget: 9_000,
    startedAt: '2026-11-03T10:00:00Z',
    ...overrides,
  };
}

export function makeMyOverview(overrides: Partial<MyOverview> = {}): MyOverview {
  return {
    profile: testProfile,
    reputation: 4,
    delegations: [],
    openVotes: [],
    leaderTasks: [],
    executingSubtasks: [],
    ...overrides,
  };
}

export function makeMemberSummary(overrides: Partial<MemberSummary> = {}): MemberSummary {
  return {
    id: 'u2',
    displayName: 'Борис',
    about: 'Делаю мебель',
    avatarPath: null,
    hasAvatar: false,
    joinedAt: '2026-11-01T10:00:00Z',
    reputation: 0,
    ...overrides,
  };
}

export function makeMemberVote(overrides: Partial<MemberVote> = {}): MemberVote {
  return {
    proposalId: 'p1',
    title: 'Аренда помещения для лекции',
    stage: 'На обсуждении',
    inFavor: true,
    castAt: '2026-11-02T10:00:00Z',
    votesFor: 2,
    votesAgainst: 1,
    votingStatus: 'ждём голоса сообщества',
    taskId: null,
    ...overrides,
  };
}

export function makeMemberProfile(overrides: Partial<MemberProfile> = {}): MemberProfile {
  return {
    member: makeMemberSummary(),
    // Регистрация раньше вступления: так эти две даты и различимы.
    registeredAt: '2026-09-12T10:00:00Z',
    reputation: 0,
    votes: [],
    delegations: [],
    ...overrides,
  };
}
