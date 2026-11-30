import type { ApiClient } from './client';
import type {
  AuthResponse,
  ClosureState,
  JoinRequest,
  LegitimacyBoard,
  MessageSort,
  MyLegitimacy,
  Profile,
  Proposal,
  ProposalList,
  ProposalSort,
  Report,
  Thread,
} from './types';

/**
 * Точки API сообщества — по одной функции на эндпоинт из `backend/README.md`.
 *
 * <p>Правила здесь не считаются: клиент только передаёт выбор человека и
 * возвращает ответ сервера как есть (`BR-WEB-5`).
 */
export interface Api {
  login(login: string, password: string): Promise<AuthResponse>;
  register(form: FormData): Promise<AuthResponse>;
  me(): Promise<Profile>;

  myJoinRequest(): Promise<JoinRequest | null>;
  submitJoinRequest(form: FormData): Promise<JoinRequest>;
  pendingJoinRequests(): Promise<JoinRequest[]>;
  voteJoinRequest(id: string, accept: boolean): Promise<JoinRequest>;

  proposals(sort: ProposalSort): Promise<ProposalList>;
  proposal(id: string): Promise<Proposal>;
  createProposal(input: { title: string; description: string; budget: number }): Promise<Proposal>;
  voteProposal(id: string, inFavor: boolean): Promise<Proposal>;
  markProposal(id: string, kind: 'UP' | 'DOWN'): Promise<Proposal>;

  thread(proposalId: string, sort: MessageSort): Promise<Thread>;
  postMessage(proposalId: string, body: string, parentId?: string | null): Promise<unknown>;
  markMessage(messageId: string, kind: 'UP' | 'DOWN'): Promise<unknown>;

  legitimacy(proposalId: string): Promise<LegitimacyBoard>;
  delegate(proposalId: string, candidateId: string): Promise<LegitimacyBoard>;
  revokeLegitimacy(proposalId: string): Promise<LegitimacyBoard>;
  nominate(proposalId: string, price: number): Promise<LegitimacyBoard>;
  myLegitimacy(): Promise<MyLegitimacy>;

  report(proposalId: string): Promise<Report>;
  publishReport(proposalId: string, form: FormData): Promise<unknown>;
  spend(proposalId: string, amount: number, note: string | null): Promise<unknown>;
  /** Файл отчёта: скачивается с токеном, а не открывается ссылкой. */
  attachment(attachmentId: string): Promise<Blob>;

  closure(proposalId: string): Promise<ClosureState>;
  openClosure(proposalId: string): Promise<ClosureState>;
  voteClosure(proposalId: string, completed: boolean): Promise<ClosureState>;
}

export function createApi(client: ApiClient): Api {
  return {
    login: (login, password) => client.post<AuthResponse>('/api/auth/login', { login, password }),
    register: (form) => client.postForm<AuthResponse>('/api/auth/register', form),
    me: () => client.get<Profile>('/api/auth/me'),

    // Сервер отвечает `204` без тела, когда заявок не было (`BR-JOIN-4`).
    myJoinRequest: () =>
      client
        .get<JoinRequest | null>('/api/join-requests/mine')
        .then((request) => request ?? null),
    submitJoinRequest: (form) => client.postForm<JoinRequest>('/api/join-requests', form),
    pendingJoinRequests: () => client.get<JoinRequest[]>('/api/join-requests'),
    voteJoinRequest: (id, accept) =>
      client.post<JoinRequest>(`/api/join-requests/${id}/votes`, { accept }),

    proposals: (sort) => client.get<ProposalList>(`/api/proposals?sort=${sort}`),
    proposal: (id) => client.get<Proposal>(`/api/proposals/${id}`),
    createProposal: (input) => client.post<Proposal>('/api/proposals', input),
    voteProposal: (id, inFavor) =>
      client.post<Proposal>(`/api/proposals/${id}/votes`, { inFavor }),
    markProposal: (id, kind) =>
      client.post<Proposal>(`/api/proposals/${id}/marks`, { kind }),

    thread: (proposalId, sort) =>
      client.get<Thread>(`/api/proposals/${proposalId}/messages?sort=${sort}`),
    postMessage: (proposalId, body, parentId) =>
      client.post(`/api/proposals/${proposalId}/messages`, { body, parentId: parentId ?? null }),
    markMessage: (messageId, kind) =>
      client.post(`/api/messages/${messageId}/reactions`, { kind }),

    legitimacy: (proposalId) =>
      client.get<LegitimacyBoard>(`/api/proposals/${proposalId}/legitimacy`),
    delegate: (proposalId, candidateId) =>
      client.post<LegitimacyBoard>(`/api/proposals/${proposalId}/legitimacy/${candidateId}`),
    revokeLegitimacy: (proposalId) =>
      client.delete<LegitimacyBoard>(`/api/proposals/${proposalId}/legitimacy`),
    nominate: (proposalId, price) =>
      client.post<LegitimacyBoard>(`/api/proposals/${proposalId}/legitimacy/candidates`, { price }),
    myLegitimacy: () => client.get<MyLegitimacy>('/api/me/legitimacy'),

    report: (proposalId) => client.get<Report>(`/api/proposals/${proposalId}/report`),
    publishReport: (proposalId, form) =>
      client.postForm(`/api/proposals/${proposalId}/reports`, form),
    spend: (proposalId, amount, note) =>
      client.post(`/api/proposals/${proposalId}/expenses`, { amount, note }),
    // Адрес файла сервер прислал в `url`, но открывать его ссылкой нельзя:
    // браузер не передаст токен. Идём тем же клиентом с `Authorization`.
    attachment: (attachmentId) => client.blob(`/api/attachments/${attachmentId}`),

    closure: (proposalId) => client.get<ClosureState>(`/api/proposals/${proposalId}/closure`),
    openClosure: (proposalId) =>
      client.post<ClosureState>(`/api/proposals/${proposalId}/closure`),
    voteClosure: (proposalId, completed) =>
      client.post<ClosureState>(`/api/proposals/${proposalId}/closure/votes`, { completed }),
  };
}
