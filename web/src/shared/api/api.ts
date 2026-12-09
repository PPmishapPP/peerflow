import type { ApiClient } from './client';
import type {
  AuthResponse,
  ClosureState,
  CreateProposalInput,
  JoinRequest,
  LegitimacyBoard,
  MemberProfile,
  MemberSummary,
  MessageSort,
  MyLegitimacy,
  MyOverview,
  Poll,
  Profile,
  Proposal,
  ProposalImage,
  ProposalSort,
  RecognitionSubjectKind,
  RecognitionSupply,
  Report,
  ReportComment,
  ReportEntry,
  Subtask,
  SubtaskReport,
  SubtaskTree,
  Task,
  TaskSort,
  Thread,
} from './types';

/**
 * Точки API сообщества — по одной функции на эндпоинт из `backend/README.md`.
 *
 * <p>Правила здесь не считаются: клиент только передаёт выбор человека и
 * возвращает ответ сервера как есть (`BR-WEB-5`).
 *
 * <p>Адреса задач — от задачи, а не от предложения (`BR-TASK-1`): отчёты,
 * траты, легитимность и закрытие принадлежат задаче. Обсуждение и голосование
 * «делаем / не делаем» остаются у предложения (`BR-LIFE-2`).
 */
export interface Api {
  /**
   * Вход по логину и паролю (`BR-JOIN-1`).
   *
   * @param login    логин
   * @param password пароль
   * @param remember выбор «запомнить меня»: без него токен получает конечный
   *                 срок жизни и не переживает закрытие вкладки (`BR-WEB-4`)
   */
  login(login: string, password: string, remember: boolean): Promise<AuthResponse>;
  register(form: FormData): Promise<AuthResponse>;
  me(): Promise<Profile>;

  /**
   * Сводка профиля одним ответом (`BR-WEB-11`): профиль, репутация, передачи
   * доверия, свои открытые голоса и задачи с мандатом лидера в один момент
   * времени. Отдельные запросы по блокам дали бы разные моменты.
   */
  myOverview(): Promise<MyOverview>;
  /** Правка имени и описания (`BR-JOIN-6`); отсутствующее поле не меняется. */
  updateProfile(input: { displayName?: string; about?: string }): Promise<Profile>;
  /** Замена фото профиля уже обрезанным квадратом (`BR-JOIN-7`). */
  uploadAvatar(file: Blob, fileName: string): Promise<Profile>;
  deleteAvatar(): Promise<Profile>;
  /** Файл фото: скачивается с токеном, а не открывается ссылкой (`BR-PRIV-1`). */
  avatar(userId: string): Promise<Blob>;
  /**
   * Фото из заявки до приёма: профиля ещё нет, поэтому у файла свой адрес
   * (`BR-WEB-12`).
   */
  joinRequestAvatar(requestId: string): Promise<Blob>;

  myJoinRequest(): Promise<JoinRequest | null>;
  submitJoinRequest(form: FormData): Promise<JoinRequest>;
  pendingJoinRequests(): Promise<JoinRequest[]>;
  voteJoinRequest(id: string, accept: boolean): Promise<JoinRequest>;

  /**
   * Действующие члены сообщества (`BR-JOIN-8`): краткие карточки в порядке,
   * присланном сервером. Порядок на экране выбирает человек (`BR-WEB-14`).
   */
  members(): Promise<MemberSummary[]>;
  /**
   * Чужой профиль одним ответом (`BR-JOIN-9`, `BR-WEB-13`): карточка,
   * репутация, голоса и передачи доверия из одного момента времени.
   */
  memberOverview(userId: string): Promise<MemberProfile>;

  proposals(sort: ProposalSort): Promise<Proposal[]>;
  proposal(id: string): Promise<Proposal>;
  createProposal(input: CreateProposalInput): Promise<Proposal>;
  voteProposal(id: string, inFavor: boolean): Promise<Proposal>;
  markProposal(id: string, kind: 'UP' | 'DOWN'): Promise<Proposal>;

  /**
   * Загрузка картинки описания до внесения предложения (`BR-FORMAT-3`).
   *
   * <p>Отдельный шаг, потому что идентификатор выдаёт сервер, а автор вставляет
   * его в текст якорем `[[image:<id>]]` (`design.md`, решение 3). Ответ об
   * отказе приходит здесь же — до отправки, и введённый текст не теряется
   * (`BR-WEB-7`).
   */
  uploadProposalImage(file: Blob, fileName: string): Promise<ProposalImage>;
  /** Файл картинки описания: скачивается с токеном, а не открывается ссылкой. */
  proposalImage(imageId: string): Promise<Blob>;
  /**
   * Ответ на совещательный опрос (`BR-POLL-3`).
   *
   * <p>Отдельный адрес от голосования «делаем / не делаем»: это разные шкалы
   * (`BR-POLL-1`, `BR-VOTE-6`). Ответ — опрос с обновлённым итогом.
   */
  answerPoll(proposalId: string, pollKey: string, optionId: string): Promise<Poll>;

  /**
   * Задачи в работе (`BR-RANK-4`, `BR-RANK-5`): свой раздел и своя сортировка.
   * Прогресс ветки и признаки кнопок уже посчитаны сервером (`BR-SUB-8`).
   */
  tasks(sort: TaskSort): Promise<Task[]>;
  task(id: string): Promise<Task>;

  /**
   * Подписка на постоянную работу (`BR-WORK-3`).
   *
   * <p>Повторный вызов — тот же факт, а не вторая доля: клиент может не
   * различать «подписаться» и «переподписаться» после перезагрузки. Ответ —
   * карточка работы с уже пересчитанными подписками и недобором, чтобы клиент
   * не считал деление сам (`BR-WEB-5`).
   */
  subscribeToTask(taskId: string): Promise<Task>;
  /** Отказ от подписки; работа от этого не заканчивается (`BR-WORK-3`). */
  unsubscribeFromTask(taskId: string): Promise<Task>;
  /** Подтверждение продолжения на текущие сутки; только держатель (`BR-WORK-5`). */
  confirmStandingTask(taskId: string): Promise<Task>;
  /** Претензия к постоянной работе: останавливает оплату (`BR-WORK-6`). */
  complainAboutTask(taskId: string): Promise<Task>;
  /** Голос по претензии: `terminate` — прекратить, иначе продолжать (`BR-VOTE-17`). */
  voteOnComplaint(taskId: string, terminate: boolean): Promise<Task>;

  /** Дерево подзадач плоским списком с глубиной (`BR-SUB-8`). */
  subtasks(taskId: string): Promise<SubtaskTree>;
  subtask(taskId: string, subtaskId: string): Promise<Subtask>;
  /**
   * Создаёт подзадачу (`BR-SUB-1`).
   *
   * <p>`executorId`, равный `null`, — «исполняет лидер задачи»
   * (`BR-SUB-3`), а не «исполнителя нет».
   */
  createSubtask(
    taskId: string,
    input: { parentId?: string | null; title: string; description: string; executorId?: string | null },
  ): Promise<Subtask>;
  /** Назначает или снимает исполнителя (`BR-SUB-2`); `null` — снять. */
  assignSubtaskExecutor(taskId: string, subtaskId: string, executorId: string | null): Promise<Subtask>;
  /** Исполнитель заявляет готовность (`BR-SUB-5`). */
  claimSubtask(taskId: string, subtaskId: string): Promise<Subtask>;
  /** Лидер подтверждает закрытие (`BR-SUB-5`). */
  closeSubtask(taskId: string, subtaskId: string): Promise<Subtask>;
  /** Лидер возвращает подзадачу в работу (`BR-SUB-5`). */
  reopenSubtask(taskId: string, subtaskId: string): Promise<Subtask>;
  /** Отчёты подзадачи (`BR-SUB-4`): бюджета в них нет (`BR-SUB-6`). */
  subtaskReport(taskId: string, subtaskId: string): Promise<SubtaskReport>;
  publishSubtaskReport(taskId: string, subtaskId: string, form: FormData): Promise<unknown>;

  thread(proposalId: string, sort: MessageSort): Promise<Thread>;
  postMessage(proposalId: string, body: string, parentId?: string | null): Promise<unknown>;
  markMessage(messageId: string, kind: 'UP' | 'DOWN'): Promise<unknown>;

  /** Легитимность во время обсуждения — по предложению (`BR-LEGIT-2`). */
  legitimacy(proposalId: string): Promise<LegitimacyBoard>;
  delegate(proposalId: string, candidateId: string): Promise<LegitimacyBoard>;
  revokeLegitimacy(proposalId: string): Promise<LegitimacyBoard>;
  nominate(proposalId: string, price: number | null): Promise<LegitimacyBoard>;
  myLegitimacy(): Promise<MyLegitimacy>;

  /** Легитимность после решения — по задаче (`BR-LEGIT-2`). */
  taskLegitimacy(taskId: string): Promise<LegitimacyBoard>;
  delegateToTask(taskId: string, candidateId: string): Promise<LegitimacyBoard>;
  revokeTaskLegitimacy(taskId: string): Promise<LegitimacyBoard>;
  nominateForTask(taskId: string, price: number | null): Promise<LegitimacyBoard>;

  report(taskId: string): Promise<Report>;
  publishReport(taskId: string, form: FormData): Promise<unknown>;
  spend(taskId: string, amount: number, note: string | null): Promise<unknown>;
  commentReport(reportId: string, body: string, parentId?: string | null): Promise<ReportComment[]>;
  markReport(reportId: string, kind: 'UP' | 'DOWN'): Promise<ReportEntry>;
  markReportComment(
    reportId: string,
    commentId: string,
    kind: 'UP' | 'DOWN',
  ): Promise<ReportComment>;
  /** Файл отчёта: скачивается с токеном, а не открывается ссылкой. */
  attachment(attachmentId: string): Promise<Blob>;

  closure(taskId: string): Promise<ClosureState>;
  openClosure(taskId: string): Promise<ClosureState>;
  voteClosure(taskId: string, completed: boolean): Promise<ClosureState>;

  /**
   * Свой запас признания (`BR-RECOG-2`).
   *
   * <p>Отдельный запрос от профиля: форма благодарности нуждается в остатке
   * на момент показа, а профиль собирает свой ответ из блоков. Остаток читается
   * перед жестом, а не выводится клиентом из числа прошлых благодарностей.
   */
  recognition(): Promise<RecognitionSupply>;
  /**
   * Передать признание за работу (`BR-RECOG-3`).
   *
   * <p>Получателя сервер выводит по работе, поэтому в теле только вид, работа
   * и число единиц. Ответ — новый остаток: он уже уменьшен на жест.
   */
  giveRecognition(input: {
    subjectKind: RecognitionSubjectKind;
    subjectId: string;
    points: number;
  }): Promise<RecognitionSupply>;
}

export function createApi(client: ApiClient): Api {
  return {
    login: (login, password, remember) =>
      client.post<AuthResponse>('/api/auth/login', { login, password, rememberMe: remember }),
    register: (form) => client.postForm<AuthResponse>('/api/auth/register', form),
    me: () => client.get<Profile>('/api/auth/me'),

    // Один запрос на весь экран профиля: блоки должны относиться к одному
    // моменту времени (`BR-WEB-11`), а не к четырём разным.
    myOverview: () => client.get<MyOverview>('/api/me/overview'),
    // Тело частичное: сервер меняет только присланные поля (`BR-JOIN-6`).
    updateProfile: (input) => client.patch<Profile>('/api/auth/me', input),
    uploadAvatar: (file, fileName) => {
      const form = new FormData();
      // Имя важно: сервер берёт из него расширение и отдаёт файл с типом.
      form.append('avatar', file, fileName);
      return client.postForm<Profile>('/api/me/avatar', form);
    },
    deleteAvatar: () => client.delete<Profile>('/api/me/avatar'),
    avatar: (userId) => client.blob(`/api/avatars/${userId}`),
    joinRequestAvatar: (requestId) =>
      client.blob(`/api/join-requests/${requestId}/avatar`),

    // Сервер отвечает `204` без тела, когда заявок не было (`BR-JOIN-4`).
    myJoinRequest: () =>
      client
        .get<JoinRequest | null>('/api/join-requests/mine')
        .then((request) => request ?? null),
    submitJoinRequest: (form) => client.postForm<JoinRequest>('/api/join-requests', form),
    pendingJoinRequests: () => client.get<JoinRequest[]>('/api/join-requests'),
    voteJoinRequest: (id, accept) =>
      client.post<JoinRequest>(`/api/join-requests/${id}/votes`, { accept }),

    // Состав сообщества и чужой профиль (`BR-JOIN-8`, `BR-JOIN-9`). Порядок
    // списка выбирает человек на клиенте (`BR-WEB-14`), а значения считает
    // сервер (`BR-WEB-5`).
    members: () => client.get<MemberSummary[]>('/api/members'),
    memberOverview: (userId) =>
      client.get<MemberProfile>(`/api/members/${userId}/overview`),

    // Два раздела — два адреса и две сортировки (`BR-RANK-5`, `BR-WEB-8`):
    // сервер считает каждый список отдельно, и клиент не смешивает их.
    proposals: (sort) => client.get<Proposal[]>(`/api/proposals?sort=${sort}`),
    proposal: (id) => client.get<Proposal>(`/api/proposals/${id}`),
    createProposal: (input) => client.post<Proposal>('/api/proposals', input),
    voteProposal: (id, inFavor) =>
      client.post<Proposal>(`/api/proposals/${id}/votes`, { inFavor }),
    markProposal: (id, kind) =>
      client.post<Proposal>(`/api/proposals/${id}/marks`, { kind }),

    // Картинки описания (`BR-FORMAT-3`): файл кладётся до внесения, а автор
    // вставляет полученный id якорем в текст. Скачивается с токеном, как фото.
    uploadProposalImage: (file, fileName) => {
      const form = new FormData();
      // Имя важно: сервер берёт из него расширение и по нему судит о типе.
      form.append('file', file, fileName);
      return client.postForm<ProposalImage>('/api/proposals/images', form);
    },
    proposalImage: (imageId) => client.blob(`/api/proposals/images/${imageId}`),
    // Опросы (`BR-POLL-3`): свой адрес, чтобы шкала мнения не смешалась с
    // голосованием «делаем / не делаем» (`BR-POLL-1`).
    answerPoll: (proposalId, pollKey, optionId) =>
      client.post<Poll>(`/api/proposals/${proposalId}/polls/${pollKey}/votes`, { optionId }),

    tasks: (sort) => client.get<Task[]>(`/api/tasks?sort=${sort}`),
    task: (id) => client.get<Task>(`/api/tasks/${id}`),

    // Постоянная работа (`BR-WORK-3` – `BR-WORK-6`, `BR-VOTE-17`). Каждый
    // ответ — карточка работы с уже пересчитанными числами: клиент не выводит
    // доли и недобор сам (`BR-WEB-5`).
    subscribeToTask: (taskId) =>
      client.post<Task>(`/api/tasks/${taskId}/subscription`),
    unsubscribeFromTask: (taskId) =>
      client.delete<Task>(`/api/tasks/${taskId}/subscription`),
    confirmStandingTask: (taskId) =>
      client.post<Task>(`/api/tasks/${taskId}/confirm`),
    complainAboutTask: (taskId) =>
      client.post<Task>(`/api/tasks/${taskId}/complaints`),
    voteOnComplaint: (taskId, terminate) =>
      client.post<Task>(`/api/tasks/${taskId}/complaints/votes`, { terminate }),

    // Подзадачи живут по адресу задачи: отдельного «подзадачи без задачи» нет
    // (`BR-SUB-1`). Порядок и глубина приходят с сервера (`BR-SUB-8`).
    subtasks: (taskId) => client.get<SubtaskTree>(`/api/tasks/${taskId}/subtasks`),
    subtask: (taskId, subtaskId) =>
      client.get<Subtask>(`/api/tasks/${taskId}/subtasks/${subtaskId}`),
    createSubtask: (taskId, input) =>
      client.post<Subtask>(`/api/tasks/${taskId}/subtasks`, input),
    assignSubtaskExecutor: (taskId, subtaskId, executorId) =>
      client.put<Subtask>(`/api/tasks/${taskId}/subtasks/${subtaskId}/executor`, { executorId }),
    claimSubtask: (taskId, subtaskId) =>
      client.post<Subtask>(`/api/tasks/${taskId}/subtasks/${subtaskId}/claim`),
    closeSubtask: (taskId, subtaskId) =>
      client.post<Subtask>(`/api/tasks/${taskId}/subtasks/${subtaskId}/close`),
    reopenSubtask: (taskId, subtaskId) =>
      client.post<Subtask>(`/api/tasks/${taskId}/subtasks/${subtaskId}/reopen`),
    subtaskReport: (taskId, subtaskId) =>
      client.get<SubtaskReport>(`/api/tasks/${taskId}/subtasks/${subtaskId}/report`),
    publishSubtaskReport: (taskId, subtaskId, form) =>
      client.postForm(`/api/tasks/${taskId}/subtasks/${subtaskId}/reports`, form),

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

    taskLegitimacy: (taskId) => client.get<LegitimacyBoard>(`/api/tasks/${taskId}/legitimacy`),
    delegateToTask: (taskId, candidateId) =>
      client.post<LegitimacyBoard>(`/api/tasks/${taskId}/legitimacy/${candidateId}`),
    revokeTaskLegitimacy: (taskId) =>
      client.delete<LegitimacyBoard>(`/api/tasks/${taskId}/legitimacy`),
    nominateForTask: (taskId, price) =>
      client.post<LegitimacyBoard>(`/api/tasks/${taskId}/legitimacy/candidates`, { price }),

    report: (taskId) => client.get<Report>(`/api/tasks/${taskId}/report`),
    publishReport: (taskId, form) => client.postForm(`/api/tasks/${taskId}/reports`, form),
    spend: (taskId, amount, note) =>
      client.post(`/api/tasks/${taskId}/expenses`, { amount, note }),
    commentReport: (reportId, body, parentId) =>
      client.post<ReportComment[]>(`/api/reports/${reportId}/comments`, {
        body,
        parentId: parentId ?? null,
      }),
    markReport: (reportId, kind) =>
      client.post<ReportEntry>(`/api/reports/${reportId}/marks`, { kind }),
    markReportComment: (reportId, commentId, kind) =>
      client.post<ReportComment>(
        `/api/reports/${reportId}/comments/${commentId}/marks`,
        { kind },
      ),
    // Адрес файла сервер прислал в `url`, но открывать его ссылкой нельзя:
    // браузер не передаст токен. Идём тем же клиентом с `Authorization`.
    attachment: (attachmentId) => client.blob(`/api/attachments/${attachmentId}`),

    closure: (taskId) => client.get<ClosureState>(`/api/tasks/${taskId}/closure`),
    openClosure: (taskId) => client.post<ClosureState>(`/api/tasks/${taskId}/closure`),
    voteClosure: (taskId, completed) =>
      client.post<ClosureState>(`/api/tasks/${taskId}/closure/votes`, { completed }),

    // Признание (`BR-RECOG-2`, `BR-RECOG-3`). Свой запас читается отдельно от
    // профиля; ответ на жест — уже уменьшенный остаток.
    recognition: () => client.get<RecognitionSupply>('/api/recognition'),
    giveRecognition: (input) => client.post<RecognitionSupply>('/api/recognition', input),
  };
}
