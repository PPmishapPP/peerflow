package ru.peerflow.legitimacy.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.peerflow.auth.service.AccountNotFoundException;
import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.domain.UserStatus;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MemberNotFoundException;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.legitimacy.domain.Candidacy;
import ru.peerflow.legitimacy.domain.Candidate;
import ru.peerflow.legitimacy.domain.LeaderElection;
import ru.peerflow.legitimacy.domain.LeaderMandate;
import ru.peerflow.legitimacy.domain.LegitimacyEvent;
import ru.peerflow.legitimacy.domain.LegitimacyStanding;
import ru.peerflow.legitimacy.domain.MandateEndReason;
import ru.peerflow.legitimacy.repo.CandidacyRepository;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.legitimacy.web.dto.CandidateResponse;
import ru.peerflow.legitimacy.web.dto.DelegationResponse;
import ru.peerflow.legitimacy.web.dto.LeaderResponse;
import ru.peerflow.legitimacy.web.dto.LegitimacyBoardResponse;
import ru.peerflow.legitimacy.web.dto.MyLegitimacyResponse;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.domain.ProposalStage;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalNotFoundException;
import ru.peerflow.reputation.service.ReputationService;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Легитимность, кандидаты и мандат лидера ({@code BR-LEGIT-1}–
 * {@code BR-LEGIT-6}, {@code BR-LEADER-1}–{@code BR-LEADER-11}).
 *
 * <p>Сервис ничего не «пересчитывает назад»: он только дописывает событие в
 * журнал и сворачивает журнал в текущее состояние
 * ({@link LegitimacyStanding}). Поэтому отзыв никогда не стирает историю, а
 * вопрос «почему у лидера больше нет мандата» всегда имеет ответ.
 *
 * <p>Единица состояния — пара «член + предложение» ({@code BR-LEGIT-3}). Задача
 * ровно одна на предложение ({@code UNIQUE (proposal_id)} в {@code task}),
 * поэтому журнал предложения и есть журнал задачи: перепривязывать события при
 * создании задачи не нужно, и независимость по задачам сохраняется
 * ({@code BR-LEADER-8}).
 *
 * <p>Повторение того же действия событий не плодит: если доверие уже у этого
 * кандидата, журнал не растёт. Это важно для клиента, где двойное нажатие —
 * обычное дело.
 *
 * <p><strong>Когда выбирается лидер и когда кончается мандат.</strong> Ни
 * планировщика, ни фоновых задач в MVP нет, поэтому выбор лидера, обгон и конец
 * поддержки происходят при чтении карточки задачи ({@link #reconcile(Task)}).
 * Это то же решение, что и у закрытия голосования: итог — детерминированная
 * функция от журнала доверия, и пересчитать его в момент, когда кто-то смотрит,
 * достаточно.
 */
@Service
@RequiredArgsConstructor
public class LegitimacyService {

    private final LegitimacyEventRepository eventRepository;
    private final CandidacyRepository candidacyRepository;
    private final CandidateRepository candidateRepository;
    private final LeaderMandateRepository mandateRepository;
    private final ProposalRepository proposalRepository;
    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final ReputationService reputationService;
    private final java.time.Clock clock;

    // ---------------------------------------------------------------
    // Доверие: одинаково работает по предложению и по задаче
    // ---------------------------------------------------------------

    /**
     * Передаёт легитимность кандидату по предложению ({@code BR-LEGIT-2}).
     *
     * @param memberId    аккаунт из токена
     * @param proposalId  предложение
     * @param candidateId кандидат
     * @return доска предложения после передачи
     */
    @Transactional
    public LegitimacyBoardResponse delegate(UUID memberId, UUID proposalId, UUID candidateId) {
        User member = loadActiveMember(memberId);
        Proposal proposal = loadProposal(member, proposalId);
        return delegateTo(member, proposal, candidateId, null);
    }

    /**
     * Передаёт легитимность кандидату по задаче ({@code BR-LEGIT-2}).
     *
     * @param memberId    аккаунт из токена
     * @param taskId      задача
     * @param candidateId кандидат
     * @return доска задачи после передачи
     */
    @Transactional
    public LegitimacyBoardResponse delegateToTask(UUID memberId, UUID taskId, UUID candidateId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        return delegateTo(member, task.getProposal(), candidateId, task);
    }

    /**
     * Возвращает свою легитимность себе по предложению ({@code BR-LEGIT-5}).
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение
     * @return доска предложения после отзыва
     */
    @Transactional
    public LegitimacyBoardResponse revoke(UUID memberId, UUID proposalId) {
        User member = loadActiveMember(memberId);
        Proposal proposal = loadProposal(member, proposalId);
        return revokeFrom(member, proposal, null);
    }

    /**
     * Возвращает свою легитимность себе по задаче ({@code BR-LEGIT-5}).
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @return доска задачи после отзыва
     */
    @Transactional
    public LegitimacyBoardResponse revokeFromTask(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        return revokeFrom(member, task.getProposal(), task);
    }

    // ---------------------------------------------------------------
    // Выдвижение
    // ---------------------------------------------------------------

    /**
     * Выдвигает себя кандидатом по предложению с ценой ({@code BR-LEADER-1}).
     *
     * <p>Повторное выдвижение безопасно: кандидатура одна, второй строки не
     * появляется. Если человек выдвигается повторно с другой ценой, цена
     * меняется — это то же действие «сколько я за это возьму».
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение
     * @param price      цена; больше нуля
     * @return доска предложения после выдвижения
     */
    @Transactional
    public LegitimacyBoardResponse nominate(UUID memberId, UUID proposalId, long price) {
        User member = loadActiveMember(memberId);
        Proposal proposal = loadProposal(member, proposalId);

        Optional<Candidacy> existing = candidacyRepository.findForProposalAndMember(
                proposal, member.getId());
        if (existing.isPresent()) {
            existing.get().reprice(price);
        } else {
            candidacyRepository.save(
                    Candidacy.nominate(proposal, member, price, clock.instant()));
        }
        return refresh(proposal, null, member);
    }

    /**
     * Выдвигает себя кандидатом по задаче с ценой ({@code BR-LEADER-1}).
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @param price    цена; больше нуля и не выше потолка
     * @return доска задачи после выдвижения
     */
    @Transactional
    public LegitimacyBoardResponse nominateForTask(UUID memberId, UUID taskId, long price) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);

        Optional<Candidate> existing = candidateRepository.findForTaskAndMember(
                task, member.getId());
        if (existing.isPresent()) {
            existing.get().reprice(price);
        } else {
            candidateRepository.save(
                    Candidate.nominate(task, member, price, clock.instant()));
        }
        return refresh(task.getProposal(), task, member);
    }

    // ---------------------------------------------------------------
    // Доска
    // ---------------------------------------------------------------

    /**
     * Кандидаты и доверие по предложению ({@code BR-LEGIT-2},
     * {@code BR-LEADER-1}).
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение
     * @return доска предложения
     */
    @Transactional
    public LegitimacyBoardResponse board(UUID memberId, UUID proposalId) {
        User member = loadActiveMember(memberId);
        Proposal proposal = loadProposal(member, proposalId);
        return refresh(proposal, null, member);
    }

    /**
     * Кандидаты, лидер и доверие по задаче ({@code BR-LEGIT-2},
     * {@code BR-LEADER-3}, {@code BR-LEADER-9}).
     *
     * @param memberId аккаунт из токена
     * @param taskId   задача
     * @return доска задачи
     */
    @Transactional
    public LegitimacyBoardResponse boardForTask(UUID memberId, UUID taskId) {
        User member = loadActiveMember(memberId);
        Task task = loadTask(member, taskId);
        return refresh(task.getProposal(), task, member);
    }

    /**
     * Кому текущий человек передал легитимность и какая у него репутация
     * ({@code BR-LEGIT-3}, {@code BR-REP-2}).
     *
     * <p>Показываем задачи в работе и предложения на обсуждении: передача
     * доверия по отклонённому предложению или закрытой задаче ничего не значит
     * и только путала бы профиль. Задачи без переданного доверия тоже попадают в
     * список: «доверие у себя» — состояние, а не отсутствие данных
     * ({@code BR-LEGIT-5}).
     *
     * @param memberId аккаунт из токена
     * @return репутация и передачи по активным задачам и обсуждениям
     */
    @Transactional(readOnly = true)
    public MyLegitimacyResponse myLegitimacy(UUID memberId) {
        User member = loadActiveMember(memberId);
        return legitimacyOf(member, member);
    }

    /**
     * Кому другой член передал доверие и какая у него репутация
     * ({@code BR-LEGIT-8}).
     *
     * <p>Тот же ответ, что {@link #myLegitimacy(UUID)}, но про названного
     * человека: сообщество видит участие друг друга, а не только своё
     * ({@code BR-LEGIT-8}). Отдельный метод, а не параметр у «своего»: у двух
     * вопросов разные права доступа — свой профиль доступен и непринятому, а
     * чужой только действующему члену этого же сообщества.
     *
     * @param memberId       аккаунт из токена
     * @param targetMemberId чей профиль смотрят
     * @return репутация и передачи по активным задачам и обсуждениям
     * @throws MembershipRequiredException если спрашивающий не действующий член
     * @throws ru.peerflow.community.service.MemberNotFoundException если названный
     *                                     аккаунт не действующий член этого
     *                                     сообщества
     */
    @Transactional(readOnly = true)
    public MyLegitimacyResponse legitimacyOf(UUID memberId, UUID targetMemberId) {
        User member = loadActiveMember(memberId);
        return legitimacyOf(member, loadVisibleMember(member, targetMemberId));
    }

    private MyLegitimacyResponse legitimacyOf(User viewer, User member) {
        List<Proposal> proposals = proposalRepository.findAllForCommunity(
                member.getCommunity(), List.of(ProposalStage.DISCUSSION));
        List<Task> tasks = taskRepository.findAllForCommunity(
                member.getCommunity(), List.of(TaskStage.IN_WORK));

        // Один запрос на журнал всех предложений вместо одного на каждое:
        // профиль открывается часто, и N+1 здесь заметен.
        List<Proposal> subjects = new ArrayList<>(tasks.stream().map(Task::getProposal).toList());
        subjects.addAll(proposals);
        Map<UUID, List<LegitimacyEvent>> eventsByProposal = new HashMap<>();
        for (LegitimacyEvent event : eventRepository.findAllForProposals(subjects)) {
            eventsByProposal
                    .computeIfAbsent(event.getProposal().getId(), id -> new ArrayList<>())
                    .add(event);
        }

        Set<UUID> recipientIds = new HashSet<>();
        Map<UUID, UUID> recipients = new LinkedHashMap<>();
        for (Proposal proposal : subjects) {
            LegitimacyStanding standing = LegitimacyStanding.of(
                    eventsByProposal.getOrDefault(proposal.getId(), List.of()));
            UUID recipientId = standing.recipientOf(member.getId());
            recipients.put(proposal.getId(), recipientId);
            if (recipientId != null) {
                recipientIds.add(recipientId);
            }
        }

        Map<UUID, User> recipientsById = usersOf(recipientIds);

        List<DelegationResponse> delegations = new ArrayList<>();
        for (Task task : tasks) {
            // BR-LEGIT-7: строка про задачу несёт стадию задачи и признак
            // идущего закрытия. Стадия берётся у задачи, а не у предложения:
            // после решения предложение навсегда «принято», и по нему нельзя
            // ответить, идёт ли ещё работа.
            delegations.add(delegation(task.getId(), null, task.getProposal(),
                    task.getStage().label(), task.isClosureOpen(),
                    recipients, recipientsById));
        }
        for (Proposal proposal : proposals) {
            // BR-LEGIT-7: по предложению на обсуждении стадия своя —
            // ProposalStage. Закрытия у предложения нет.
            delegations.add(delegation(null, proposal.getId(), proposal,
                    proposal.getStage().label(), false,
                    recipients, recipientsById));
        }

        return new MyLegitimacyResponse(
                reputationService.reputationOf(member.getId()),
                delegations);
    }

    // ---------------------------------------------------------------
    // Мандат
    // ---------------------------------------------------------------

    /**
     * Текущее распределение легитимности по предложению ({@code BR-LEGIT-3}).
     *
     * @param proposal предложение (оно же — владелец журнала задачи)
     * @return свёртка журнала
     */
    @Transactional(readOnly = true)
    public LegitimacyStanding standing(Proposal proposal) {
        return LegitimacyStanding.of(eventRepository.findAllForProposal(proposal));
    }

    /**
     * Сколько членов поддерживают кандидата сейчас.
     *
     * @param proposal    предложение
     * @param candidateId кандидат
     * @return число переданных единиц доверия
     */
    @Transactional(readOnly = true)
    public long supporters(Proposal proposal, UUID candidateId) {
        return standing(proposal).supportersOf(candidateId);
    }

    /**
     * Применяет правила мандата к задаче ({@code BR-LEADER-3},
     * {@code BR-LEADER-9}, {@code BR-LEADER-10}).
     *
     * <p>Три исхода, все — чистые функции от журнала доверия:
     * <ol>
     *   <li>лидера обошли — прежний мандат завершается с {@code OVERTAKEN},
     *       выдаётся новый, бюджет задачи пересчитывается, начатое закрытие
     *       снимается;</li>
     *   <li>у лидера не осталось поддержки — мандат завершается с
     *       {@code UNSUPPORTED}, задача остаётся в работе без лидера;</li>
     *   <li>лидера нет, но кто-то поддержан — он получает мандат.</li>
     * </ol>
     *
     * @param task задача
     * @return та же задача после применения правил
     */
    @Transactional
    public Task reconcile(Task task) {
        if (task.getStage() != TaskStage.IN_WORK) {
            // У закрытой задачи мандат завершает закрытие (BR-LIFE-9): выборы
            // и обгон здесь не применяются, иначе закрытая задача «ожила» бы.
            return task;
        }
        Instant now = clock.instant();
        LegitimacyStanding standing = standing(task.getProposal());
        List<Candidate> candidates = candidateRepository.findAllForTask(task);
        Optional<LeaderMandate> active = mandateRepository.findActive(task);

        if (active.isPresent()) {
            LeaderMandate mandate = active.get();
            long leaderSupport = standing.supportersOf(mandate.getLeader().getId());
            Optional<Candidate> overtaker = overtakerOf(
                    candidates, standing, mandate.getLeader().getId(), leaderSupport);
            if (overtaker.isPresent()) {
                Candidate winner = overtaker.get();
                mandate.end(MandateEndReason.OVERTAKEN, now);
                // Сначала фиксируем конец прежнего мандата: частичный уникальный
                // индекс «один действующий мандат на задачу» иначе увидит две
                // активные строки в одной транзакции и отклонит вставку.
                mandateRepository.saveAndFlush(mandate);
                // BR-LEADER-9: голосование закрытия вёл прежний лидер, и оно
                // не должно закрыть задачу за него.
                task.abortClosure();
                grantMandate(task, winner, now);
                return task;
            }
            if (leaderSupport == 0) {
                // BR-LEADER-10: отчитываться и тратить некому, но задача
                // остаётся в работе и ждёт поддержанного кандидата (BR-TASK-4).
                mandate.end(MandateEndReason.UNSUPPORTED, now);
                task.clearTaskBudget();
            }
            return task;
        }

        electLeader(task, candidates, standing, now);
        return task;
    }

    /**
     * Переназначает бюджет задачи после смены лидера ({@code BR-BUDGET-7}).
     *
     * @param task задача
     * @return бюджет; {@code null}, если лидера нет
     */
    public Long taskBudgetOf(Task task) {
        return mandateRepository.findActive(task).isPresent()
                ? task.getTaskBudget()
                : null;
    }

    /**
     * Завершает мандат при закрытии задачи ({@code BR-LIFE-9}).
     *
     * @param task задача
     * @return действующий мандат, если он был
     */
    @Transactional
    public Optional<LeaderMandate> endMandateOnClose(Task task) {
        Optional<LeaderMandate> active = mandateRepository.findActive(task);
        active.ifPresent(mandate ->
                mandate.end(MandateEndReason.TASK_CLOSED, clock.instant()));
        return active;
    }

    private LegitimacyBoardResponse delegateTo(User member, Proposal proposal,
                                             UUID candidateId, Task task) {
        User candidate = loadCandidate(member, candidateId);
        LegitimacyStanding standing = standing(proposal);
        if (!Objects.equals(standing.recipientOf(member.getId()), candidate.getId())) {
            eventRepository.save(
                    LegitimacyEvent.delegate(proposal, member, candidate, clock.instant()));
        }
        return refresh(proposal, task, member);
    }

    private LegitimacyBoardResponse revokeFrom(User member, Proposal proposal, Task task) {
        LegitimacyStanding standing = standing(proposal);
        if (standing.isDelegated(member.getId())) {
            eventRepository.save(LegitimacyEvent.revoke(proposal, member, clock.instant()));
        }
        return refresh(proposal, task, member);
    }

    private Optional<Candidate> overtakerOf(List<Candidate> candidates,
                                            LegitimacyStanding standing,
                                            UUID leaderId, long leaderSupport) {
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        List<UUID> ids = candidates.stream().map(candidate -> candidate.getMember().getId()).toList();
        Map<UUID, Long> reputation = reputationService.reputationOf(ids);
        List<LeaderElection.CandidateScore> scores = candidates.stream()
                .map(candidate -> score(candidate, standing, reputation))
                .toList();
        return LeaderElection.overtaker(scores, leaderId, leaderSupport)
                .flatMap(winner -> candidates.stream()
                        .filter(candidate -> candidate.isOf(winner.candidateId()))
                        .findFirst());
    }

    private void electLeader(Task task, List<Candidate> candidates,
                             LegitimacyStanding standing, Instant now) {
        if (candidates.isEmpty()) {
            return;
        }
        List<UUID> ids = candidates.stream().map(candidate -> candidate.getMember().getId()).toList();
        Map<UUID, Long> reputation = reputationService.reputationOf(ids);
        List<LeaderElection.CandidateScore> scores = candidates.stream()
                .map(candidate -> score(candidate, standing, reputation))
                .toList();

        LeaderElection.elect(scores).ifPresent(winner -> candidates.stream()
                .filter(candidate -> candidate.isOf(winner.candidateId()))
                .findFirst()
                .ifPresent(elected -> grantMandate(task, elected, now)));
    }

    private void grantMandate(Task task, Candidate elected, Instant now) {
        // BR-BUDGET-3: потолок утверждён решением «делаем», а лидер работает
        // за свою цену внутри него. Проверяем здесь, потому что менять цену
        // можно было до выборов, а потолок — нет.
        elected.requirePriceWithin(task.getCeiling());
        // BR-BUDGET-3, BR-BUDGET-7: бюджет задачи — цена действующего лидера;
        // другого источника у него нет, поэтому меняется он вместе с мандатом.
        task.assignTaskBudget(elected.getPrice());
        mandateRepository.save(LeaderMandate.grant(
                task, elected.getMember(), supportOf(elected), now));
    }

    /**
     * Сколько поддержки у кандидата сейчас — снимок на момент выдачи мандата.
     *
     * <p>Считается из журнала, а не берётся из {@link Candidate}: кандидатура
     * хранит цену, а поддержка — свойство журнала доверия.
     */
    private long supportOf(Candidate candidate) {
        return standing(candidate.getTask().getProposal())
                .supportersOf(candidate.getMember().getId());
    }

    private LeaderElection.CandidateScore score(Candidate candidate,
                                                LegitimacyStanding standing,
                                                Map<UUID, Long> reputation) {
        UUID memberId = candidate.getMember().getId();
        return new LeaderElection.CandidateScore(
                memberId,
                candidate.getMember().getDisplayName(),
                standing.supportersOf(memberId),
                reputation.getOrDefault(memberId, 0L),
                candidate.getMember().getJoinedAt());
    }

    /**
     * Пересобирает ответ и заодно применяет правила мандата.
     */
    private LegitimacyBoardResponse refresh(Proposal proposal, Task task, User viewer) {
        if (task != null) {
            reconcile(task);
        }
        return boardResponse(proposal, task, viewer);
    }

    private LegitimacyBoardResponse boardResponse(Proposal proposal, Task task, User viewer) {
        LegitimacyStanding standing = standing(proposal);
        List<UUID> ids;
        long total;
        List<CandidateResponse> responses;

        if (task == null) {
            // Обсуждение: кандидатов ещё нет среди задач, они в candidacy.
            List<Candidacy> candidacies = candidacyRepository.findAllForProposal(proposal);
            ids = candidacies.stream().map(candidacy -> candidacy.getMember().getId()).toList();
            Map<UUID, Long> reputation = reputationService.reputationOf(ids);
            responses = new ArrayList<>(candidacies.stream()
                    .map(candidacy -> new CandidateResponse(
                            candidacy.getMember().getId(),
                            candidacy.getMember().getDisplayName(),
                            candidacy.getMember().hasAvatar(),
                            standing.supportersOf(candidacy.getMember().getId()),
                            reputation.getOrDefault(candidacy.getMember().getId(), 0L),
                            candidacy.getPrice(),
                            Objects.equals(candidacy.getMember().getId(), viewer.getId())))
                    .toList());
        } else {
            List<Candidate> candidates = candidateRepository.findAllForTask(task);
            ids = candidates.stream().map(candidate -> candidate.getMember().getId()).toList();
            Map<UUID, Long> reputation = reputationService.reputationOf(ids);
            responses = new ArrayList<>(candidates.stream()
                    .map(candidate -> new CandidateResponse(
                            candidate.getMember().getId(),
                            candidate.getMember().getDisplayName(),
                            candidate.getMember().hasAvatar(),
                            standing.supportersOf(candidate.getMember().getId()),
                            reputation.getOrDefault(candidate.getMember().getId(), 0L),
                            candidate.getPrice(),
                            Objects.equals(candidate.getMember().getId(), viewer.getId())))
                    .toList());
        }

        // Порядок задаёт домен, а не SQL: тай-брейкеры — правило сообщества
        // ({@code BR-LEADER-4}), и клиент показывает список как есть.
        responses.sort(Comparator
                .comparingLong(CandidateResponse::support).reversed()
                .thenComparing(Comparator.comparingLong(CandidateResponse::reputation).reversed())
                .thenComparing(CandidateResponse::displayName));

        LeaderResponse leader = task == null
                ? null
                : mandateRepository.findActive(task)
                        .map(mandate -> leaderResponse(mandate, standing, task))
                        .orElseGet(() -> lastEndedMandate(task, standing));

        return new LegitimacyBoardResponse(
                proposal.getId(),
                task == null ? null : task.getId(),
                responses,
                leader,
                standing.recipientOf(viewer.getId()),
                standing.totalDelegated(),
                countMembers(proposal.getCommunity()));
    }

    /**
     * Завершённый мандат — чтобы клиент мог объяснить, что лидер был и почему
     * его больше нет ({@code BR-LEADER-6}).
     */
    private LeaderResponse lastEndedMandate(Task task, LegitimacyStanding standing) {
        List<LeaderMandate> history = mandateRepository.findAllForTask(task);
        if (history.isEmpty()) {
            return null;
        }
        LeaderMandate last = history.get(history.size() - 1);
        return leaderResponse(last, standing, task);
    }

    private LeaderResponse leaderResponse(LeaderMandate mandate, LegitimacyStanding standing,
                                          Task task) {
        long support = standing.supportersOf(mandate.getLeader().getId());
        Long budget = mandate.isActive() ? task.getTaskBudget() : null;
        return new LeaderResponse(
                mandate.getLeader().getId(),
                mandate.getLeader().getDisplayName(),
                mandate.getLeader().hasAvatar(),
                support,
                mandate.getInitialSupport(),
                budget == null ? 0 : budget,
                mandate.getStartedAt(),
                mandate.isActive(),
                mandate.getEndReason());
    }

    private DelegationResponse delegation(UUID taskId, UUID proposalId, Proposal proposal,
                                          String stage, boolean closureOpen,
                                          Map<UUID, UUID> recipients,
                                          Map<UUID, User> recipientsById) {
        UUID recipientId = recipients.get(proposal.getId());
        User recipient = recipientId == null ? null : recipientsById.get(recipientId);
        return new DelegationResponse(
                taskId,
                proposalId,
                proposal.getTitle(),
                recipientId,
                recipient == null ? null : recipient.getDisplayName(),
                recipient != null && recipient.hasAvatar(),
                stage,
                closureOpen);
    }

    private Map<UUID, User> usersOf(Set<UUID> memberIds) {
        if (memberIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, User> users = new HashMap<>();
        for (User user : userRepository.findAllById(memberIds)) {
            users.put(user.getId(), user);
        }
        return users;
    }

    private long countMembers(Community community) {
        return userRepository.countByCommunityAndStatus(community, UserStatus.ACTIVE);
    }

    private User loadCandidate(User member, UUID candidateId) {
        Objects.requireNonNull(candidateId, "кандидат обязателен");
        if (Objects.equals(candidateId, member.getId())) {
            // Не «кандидат не найден»: человек найден, но действие бессмысленно.
            // Так клиент получает понятную причину, а не намёк на опечатку.
            throw new IllegalArgumentException(
                    "передать легитимность себе нельзя: она уже своя");
        }
        return userRepository.findById(candidateId)
                // Кандидат из другого сообщества не должен даже подтверждать
                // своё существование ({@code BR-PRIV-1}).
                .filter(found -> Objects.equals(found.getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new CandidateNotFoundException(candidateId));
    }

    private Proposal loadProposal(User member, UUID proposalId) {
        Objects.requireNonNull(proposalId, "предложение обязательно");
        return proposalRepository.findById(proposalId)
                .filter(proposal -> Objects.equals(proposal.getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new ProposalNotFoundException(proposalId));
    }

    private Task loadTask(User member, UUID taskId) {
        Objects.requireNonNull(taskId, "задача обязательна");
        return taskRepository.findById(taskId)
                .filter(task -> Objects.equals(task.getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new TaskNotFoundException(taskId));
    }

    private User loadActiveMember(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountNotFoundException(userId));
        if (!user.isActiveMember()) {
            throw new MembershipRequiredException(
                    "действие доступно только действующему члену сообщества");
        }
        return user;
    }

    /**
     * Аккаунт, о котором можно рассказывать: только действующий член этого же
     * сообщества ({@code BR-JOIN-8}, {@code BR-LEGIT-8}).
     *
     * <p>Непринятый, удалённый и чужой неотличимы от несуществующего: сервер не
     * подтверждает даже существование человека из другого сообщества
     * ({@code BR-PRIV-1}).
     */
    private User loadVisibleMember(User viewer, UUID targetId) {
        Objects.requireNonNull(targetId, "член сообщества обязателен");
        return userRepository.findById(targetId)
                .filter(target -> target.isActiveMember()
                        && Objects.equals(target.getCommunity(), viewer.getCommunity()))
                .orElseThrow(() -> new MemberNotFoundException(targetId));
    }
}
