package ru.peerflow.proposal.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
import ru.peerflow.config.PeerflowThresholds;
import ru.peerflow.discussion.repo.MessageRepository;
import ru.peerflow.discussion.repo.ProposalParticipant;
import ru.peerflow.legitimacy.domain.Candidacy;
import ru.peerflow.legitimacy.domain.Candidate;
import ru.peerflow.legitimacy.repo.CandidacyRepository;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.proposal.domain.DecisionTally;
import ru.peerflow.proposal.domain.DecisionVote;
import ru.peerflow.proposal.domain.DescriptionAnchors;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.domain.ProposalStage;
import ru.peerflow.proposal.domain.VotingOutcome;
import ru.peerflow.proposal.domain.VotingRules;
import ru.peerflow.proposal.domain.WorkTerms;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.proposal.web.dto.CreatePollRequest;
import ru.peerflow.proposal.web.dto.MemberVoteResponse;
import ru.peerflow.proposal.web.dto.MyOpenVoteResponse;
import ru.peerflow.proposal.web.dto.MyVote;
import ru.peerflow.proposal.web.dto.ProposalResponse;
import ru.peerflow.realtime.EventPublisher;
import ru.peerflow.realtime.EventType;
import ru.peerflow.relevance.domain.Relevance;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.domain.TaskStage;
import ru.peerflow.task.repo.TaskRepository;

/**
 * Предложения и голосование «делаем / не делаем»
 * ({@code BR-OVER-2}, {@code BR-OVER-4}, {@code BR-LIFE-1}–{@code BR-LIFE-6},
 * {@code BR-VOTE-4}, {@code BR-VOTE-7}, {@code BR-VOTE-9}–{@code BR-VOTE-13}).
 *
 * <p>Что здесь, а что в домене: сами правила (вид работы и его стоимость, голос
 * один, когда закрывается голосование) живут в {@link Proposal} и
 * {@link VotingOutcome}. Сервис только загружает данные, подставляет число
 * членов сообщества и применяет вердикт. Поэтому правило закрытия одинаково
 * при чтении списка, при открытии карточки и при голосовании.
 *
 * <p>Решение «делаем» — единственный вход в работу: в той же транзакции
 * создаётся задача ({@code BR-TASK-1}), в неё переносятся кандидатуры, и
 * только после этого выбирается лидер ({@code BR-LEADER-3}). Порядок важен:
 * выборы идут уже по задаче, и мандат может ссылаться на неё.
 *
 * <p>Почему голосование закрывается «при чтении», а не по расписанию: в MVP нет
 * фоновых задач и планировщика, а итог голосования — детерминированная функция
 * от времени и голосов. Достаточно пересчитать его в момент, когда кто-то
 * смотрит на предложение: результат будет тот же, что и при точном срабатывании
 * по часам, но не нужен отдельный процесс, который может упасть.
 */
@Service
@RequiredArgsConstructor
public class ProposalService {

    /** Стадии предложения, которые показываются в разделе «Предложения». */
    private static final Set<ProposalStage> LISTED_STAGES = Set.of(ProposalStage.DISCUSSION);

    /**
     * Все стадии предложения — для чужого профиля: решение не прячет голос
     * ({@code BR-VOTE-16}).
     */
    private static final Set<ProposalStage> ALL_STAGES =
            Set.of(ProposalStage.DISCUSSION, ProposalStage.ACCEPTED, ProposalStage.REJECTED);

    /** Стадии задачи: чужой профиль показывает, где живёт решение. */
    private static final Set<TaskStage> ALL_TASK_STAGES =
            Set.of(TaskStage.IN_WORK, TaskStage.CLOSED);

    private final ProposalRepository proposalRepository;
    private final TaskRepository taskRepository;
    private final CandidacyRepository candidacyRepository;
    private final CandidateRepository candidateRepository;
    private final UserRepository userRepository;
    private final MessageRepository messageRepository;
    private final LegitimacyService legitimacyService;
    private final ProposalFormatService formatService;
    private final EventPublisher events;
    private final PeerflowThresholds thresholds;
    private final Clock clock;

    /**
     * Вносит предложение ({@code BR-OVER-2}, {@code BR-LIFE-1},
     * {@code BR-WORK-1}).
     *
     * <p>Вид работы и стоимость проверяет {@link WorkTerms}: у разовой работы
     * потолок необязателен, у постоянной — ставка и обязанности, а денежный
     * бюджет на месяц необязателен ({@code BR-BUDGET-11},
     * {@code BR-BUDGET-13}). Здесь только сборка из запроса, чтобы правило
     * жило в одном месте с доменом.
     *
     * @param authorId аккаунт из токена
     * @param request  тема, описание и стоимость работы
     * @return созданное предложение в стадии «На обсуждении»
     * @throws MembershipRequiredException если автор не действующий член
     * @throws IllegalArgumentException    если условия работы противоречивы
     */
    @Transactional
    public ProposalResponse create(UUID authorId, CreateProposalRequest request) {
        User author = loadActiveMember(authorId);
        Instant now = clock.instant();
        String description = request.description().trim();
        Proposal proposal = Proposal.create(
                author,
                author.getCommunity(),
                request.title().trim(),
                description,
                WorkTerms.of(request.kind(), request.budget(), request.monthlyBudget(),
                        request.rate(), request.duties(), request.termEnd()),
                now);

        // Порядок важен: сначала якоря описания, потом сохранение. Ошибка в
        // якоре или опросе — это отказ в создании, а не предложение с дырой в
        // описании (BR-FORMAT-3, BR-POLL-2).
        attachPolls(proposal, request);
        formatService.attachImages(proposal, author, description);

        Proposal saved = proposalRepository.save(proposal);
        return response(saved, author, countMembers(author.getCommunity()), Set.of(),
                clock.instant(), null, true);
    }

    /**
     * Переносит опросы из запроса в предложение ({@code BR-POLL-2}).
     *
     * <p>Проверка якорей идёт здесь же: опрос, которого нет в тексте, —
     * «висячий», а якорь без опроса показал бы читателю пустое место. Обе
     * ошибки отсекаются до сохранения.
     */
    private void attachPolls(Proposal proposal, CreateProposalRequest request) {
        DescriptionAnchors anchors = DescriptionAnchors.parse(request.description());
        List<CreatePollRequest> polls = request.polls() == null ? List.of() : request.polls();

        Set<String> keys = new LinkedHashSet<>();
        for (CreatePollRequest poll : polls) {
            if (!keys.add(poll.key())) {
                throw new IllegalArgumentException(
                        "опрос с ключом " + poll.key() + " прислан дважды");
            }
        }
        anchors.requirePollsKnown(keys);
        anchors.requirePollsMentioned(keys);

        Instant now = clock.instant();
        for (CreatePollRequest poll : polls) {
            proposal.addPoll(poll.key(), poll.question(), poll.options(), now);
        }
    }

    /**
     * Предложения без решения ({@code BR-RANK-5}), в порядке выбранной
     * сортировки ({@code BR-RANK-4}).
     *
     * <p>Истёкшие голосования закрываются здесь же: иначе предложение
     * показывалось бы как «на обсуждении» ещё сутки после дедлайна, пока
     * кто-нибудь не откроет его карточку. Принятое предложение в этом же
     * запросе создаёт задачу и из раздела уходит: его место — «Задачи»
     * ({@code BR-RANK-5}).
     *
     * <p>Задачи в ответ не входят: «Задачи» и «Предложения» — разные страницы
     * со своими адресами и сортировками ({@code design.md}, решение 8).
     *
     * @param memberId аккаунт из токена
     * @param sort     сортировка предложений
     * @return предложения в порядке, посчитанном сервером
     * @throws MembershipRequiredException если аккаунт не действующий член
     */
    @Transactional
    public List<ProposalResponse> list(UUID memberId, ProposalSort sort) {
        User member = loadActiveMember(memberId);
        Community community = member.getCommunity();

        List<Proposal> proposals =
                new ArrayList<>(proposalRepository.findAllForCommunity(community, LISTED_STAGES));

        // Число членов одно на весь список: иначе на каждое предложение
        // выполнялся бы отдельный count — ровно тот N+1, от которого мы
        // избавлялись в запросе.
        long members = countMembers(community);
        closeExpired(proposals, members);

        // Авторы сообщений — тоже участники ({@code BR-RANK-6}), и берём их
        // одним запросом на весь список: обходить сообщения каждого
        // предложения — это тот же N+1, только по другой таблице.
        Map<UUID, Set<UUID>> messageAuthors = messageAuthors(proposals);
        Map<UUID, UUID> taskByProposal = tasksByProposal(
                taskRepository.findAllForCommunity(
                        community, List.of(TaskStage.IN_WORK, TaskStage.CLOSED)));

        // Момент чтения один на весь список: иначе два предложения, чьё окно
        // ожидания истекает в эту секунду, попали бы в разные блоки, и
        // порядок «поехал» бы между запросами (BR-REL-3).
        Instant now = clock.instant();
        Comparator<Proposal> order = comparatorFor(sort, now);

        // Принятое в этом запросе предложение уже не обсуждение: его место —
        // в разделе задач. Поэтому фильтруем по стадии ещё раз, а не по
        // списку, прочитанному до закрытия голосований.
        return proposals.stream()
                .filter(proposal -> proposal.getStage() == ProposalStage.DISCUSSION)
                .sorted(order)
                .map(proposal -> response(
                        proposal, member, members, authorsOf(proposal, messageAuthors),
                        now, taskByProposal.get(proposal.getId()), false))
                .toList();
    }

    /**
     * Свои голоса по предложениям, которые ещё не решены ({@code BR-VOTE-14},
     * {@code BR-VOTE-15}).
     *
     * <p>Истёкшие голосования закрываются здесь же: решённое предложение не
     * должно висеть в профиле как «жду решения». Это та же сверка, что и в
     * списке, — иначе профиль показывал бы вчерашний день.
     *
     * <p>Строка есть только там, где человек голосовал: профиль отвечает на
     * вопрос «за что я голосовал», а не «какие есть обсуждения».
     *
     * @param memberId аккаунт из токена
     * @return голоса по открытым обсуждениям в порядке, прочитанном из базы
     * @throws MembershipRequiredException если аккаунт не действующий член
     */
    @Transactional
    public List<MyOpenVoteResponse> myOpenVotes(UUID memberId) {
        User member = loadActiveMember(memberId);
        List<Proposal> proposals = new ArrayList<>(
                proposalRepository.findAllForCommunity(
                        member.getCommunity(), LISTED_STAGES));

        long members = countMembers(member.getCommunity());
        closeExpired(proposals, members);

        Instant now = clock.instant();
        VotingRules rules = rules();
        List<MyOpenVoteResponse> votes = new ArrayList<>();
        for (Proposal proposal : proposals) {
            // Решённое в этом запросе предложение уже не обсуждение: его
            // голос ушёл вместе с решением (BR-VOTE-14).
            if (proposal.getStage() != ProposalStage.DISCUSSION) {
                continue;
            }
            DecisionVote mine = proposal.voteOf(member);
            if (mine == null) {
                continue;
            }
            DecisionTally tally = proposal.tally();
            // BR-VOTE-9: срок считается от открытия голосования, а не от
            // создания предложения — иначе после переноса данных дедлайн
            // «поехал» бы, а вместе с ним и весь оставшийся срок.
            Instant decideAt = rules.deadlineFor(proposal.getVotingOpenedAt());
            // BR-VOTE-15: отрицательного остатка не бывает. Ноль означает
            // «ждём ближайшего чтения» — сервер закроет голосование сам.
            long secondsRemaining =
                    Math.max(0, Duration.between(now, decideAt).toSeconds());
            votes.add(new MyOpenVoteResponse(
                    proposal.getId(),
                    proposal.getTitle(),
                    proposal.getStage().label(),
                    mine.isInFavor(),
                    mine.getUpdatedAt(),
                    tally.votesFor(),
                    tally.votesAgainst(),
                    // BR-WEB-5: причина исхода — текст сервера, клиент его не
                    // выводит из счётчиков сам.
                    VotingOutcome.evaluate(tally, rules, members,
                            proposal.getVotingOpenedAt(), now).reason(),
                    decideAt,
                    secondsRemaining));
        }
        return votes;
    }

    /**
     * Голоса другого человека по предложениям сообщества ({@code BR-VOTE-16}).
     *
     * <p>Отличие от {@link #myOpenVotes(UUID)}: здесь спрашивают о чужом участии и
     * показывают его целиком — и по предложениям на обсуждении, и по уже
     * решённым ({@code BR-VOTE-16}). Строка есть только там, где человек
     * голосовал: профиль отвечает на вопрос «за что он голосовал», а не
     * «какие есть обсуждения».
     *
     * <p>Истёкшие голосования закрываются здесь же: иначе профиль показывал бы
     * предложение открытым, а его карточка — уже решённым
     * ({@code BR-VOTE-9}).
     *
     * <p>Голоса по заявкам и по закрытию задачи сюда не попадают: этим
     * требованием открываются только голоса по предложениям
     * ({@code BR-VOTE-16}).
     *
     * @param memberId       аккаунт из токена
     * @param targetMemberId чей профиль смотрят
     * @return голоса, сначала последние по времени
     * @throws MembershipRequiredException если спрашивающий не действующий член
     * @throws ru.peerflow.community.service.MemberNotFoundException если названный
     *                                     аккаунт не действующий член этого
     *                                     сообщества
     */
    @Transactional
    public List<MemberVoteResponse> memberVotes(UUID memberId, UUID targetMemberId) {
        User member = loadActiveMember(memberId);
        User target = loadVisibleMember(member, targetMemberId);
        Community community = member.getCommunity();

        List<Proposal> proposals = new ArrayList<>(
                proposalRepository.findAllForCommunity(community, ALL_STAGES));
        long members = countMembers(community);
        closeExpired(proposals, members);

        // Задачи нужны, чтобы строка вела туда, где решение живёт дальше
        // (BR-TASK-1): у принятого предложения это задача, у отклонённого —
        // сама карточка предложения.
        Map<UUID, UUID> taskByProposal = tasksByProposal(
                taskRepository.findAllForCommunity(community, ALL_TASK_STAGES));

        Instant now = clock.instant();
        VotingRules rules = rules();
        List<MemberVoteResponse> votes = new ArrayList<>();
        for (Proposal proposal : proposals) {
            DecisionVote vote = proposal.voteOf(target);
            if (vote == null) {
                continue;
            }
            DecisionTally tally = proposal.tally();
            boolean open = proposal.getStage() == ProposalStage.DISCUSSION;
            votes.add(new MemberVoteResponse(
                    proposal.getId(),
                    proposal.getTitle(),
                    proposal.getStage().label(),
                    vote.isInFavor(),
                    vote.getUpdatedAt(),
                    tally.votesFor(),
                    tally.votesAgainst(),
                    // BR-WEB-5: состояние голосования — текст сервера, а не
                    // вывод клиента из счётчиков.
                    open
                            ? VotingOutcome.evaluate(tally, rules, members,
                                    proposal.getVotingOpenedAt(), now).reason()
                            : closedReason(proposal.getStage()),
                    taskByProposal.get(proposal.getId())));
        }

        // Порядок задаёт сервер (BR-WEB-5): свежие голоса выше старых, при
        // равенстве — по названию, чтобы список не «прыгал» между запросами.
        votes.sort(Comparator
                .comparing(MemberVoteResponse::castAt).reversed()
                .thenComparing(MemberVoteResponse::title));
        return votes;
    }

    /**
     * Одно предложение с голосами ({@code BR-PRIV-1}).
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение
     * @return предложение глазами клиента
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws ProposalNotFoundException   если предложения нет в этом сообществе
     */
    @Transactional
    public ProposalResponse get(UUID memberId, UUID proposalId) {
        User member = loadActiveMember(memberId);
        Proposal proposal = loadProposal(member, proposalId);
        long members = countMembers(member.getCommunity());
        closeIfExpired(proposal, members);
        UUID taskId = taskRepository.findByProposalId(proposal.getId())
                .map(Task::getId)
                .orElse(null);
        return response(proposal, member, members, messageAuthors(proposal),
                clock.instant(), taskId, true);
    }

    /**
     * Голосует «делаем / не делаем» или меняет свой голос ({@code BR-VOTE-4},
     * {@code BR-VOTE-13}).
     *
     * <p>После голоса сразу проверяется, не пора ли закрыть голосование:
     * если человек стал последним, кого не хватало до досрочки, — предложение
     * переходит в работу или отклоняется в этом же запросе, а не «когда-нибудь
     * потом».
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение
     * @param inFavor    {@code true} — «делаем»
     * @return предложение после голосования
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws ProposalNotFoundException   если предложения нет в этом сообществе
     * @throws IllegalStateException       если голосование уже закрыто
     */
    @Transactional
    public ProposalResponse vote(UUID memberId, UUID proposalId, boolean inFavor) {
        User member = loadActiveMember(memberId);
        Proposal proposal = loadProposal(member, proposalId);
        long members = countMembers(member.getCommunity());

        // Сначала фиксируем то, что уже истекло: голос в закрытое голосование
        // не должен проходить только потому, что никто не открывал список.
        closeIfExpired(proposal, members);

        proposal.castVote(member, inFavor);
        closeIfExpired(proposal, members);
        // BR-VOTE-4: счётчики голосов — «горячая» поверхность. Событие уходит
        // после коммита: голос, ещё не зафиксированный, клиенту не виден.
        events.publishAfterCommit(
                member.getCommunity(), EventType.VOTE_CHANGED, proposal.getId());

        UUID taskId = taskRepository.findByProposalId(proposal.getId())
                .map(Task::getId)
                .orElse(null);
        return response(proposal, member, members, messageAuthors(proposal),
                clock.instant(), taskId, true);
    }

    /**
     * Ставит или меняет метку «по делу» на предложении ({@code BR-REL-1},
     * {@code BR-RANK-6}).
     *
     * <p>Метка не является голосом «делаем / не делаем»: это разные шкалы
     * ({@code BR-VOTE-6}), и предложение поднимается по меткам, а не по
     * голосам.
     *
     * @param memberId   аккаунт из токена
     * @param proposalId предложение
     * @param mark       вид метки
     * @return предложение после метки
     * @throws MembershipRequiredException если аккаунт не действующий член
     * @throws ProposalNotFoundException   если предложения нет в этом сообществе
     * @throws IllegalStateException       если это своё предложение или решение
     *                                     уже принято
     */
    @Transactional
    public ProposalResponse react(UUID memberId, UUID proposalId, RelevanceMark mark) {
        User member = loadActiveMember(memberId);
        Proposal proposal = loadProposal(member, proposalId);
        long members = countMembers(member.getCommunity());

        proposal.react(member, mark);
        // BR-RANK-6: метки меняют порядок списка — «горячая» поверхность.
        events.publishAfterCommit(
                member.getCommunity(), EventType.VOTE_CHANGED, proposal.getId());

        UUID taskId = taskRepository.findByProposalId(proposal.getId())
                .map(Task::getId)
                .orElse(null);
        return response(proposal, member, members, messageAuthors(proposal),
                clock.instant(), taskId, true);
    }

    /**
     * Порядок сортировки предложений ({@code BR-RANK-4}).
     *
     * <p>Формула порядка «по делу» живёт в правиле значимости
     * ({@link Relevance#ORDER}) и одна для сообщений и предложений. Сортировки
     * по бюджету и новизне о метках не знают вовсе: иначе «по бюджету»
     * перестала бы быть бюджетной.
     *
     * <p>При равенстве метрики порядок добивается по времени создания: иначе
     * два одинаковых предложения «прыгали» бы между запросами.
     */
    private Comparator<Proposal> comparatorFor(ProposalSort sort, Instant now) {
        Comparator<Proposal> byNewest =
                Comparator.comparing(Proposal::getCreatedAt).reversed();
        return switch (sort) {
            case RELEVANT -> {
                Duration window = thresholds.relevanceWindow();
                yield Comparator.comparing(
                        (Proposal proposal) -> proposal.relevance(now, window),
                        Relevance.ORDER);
            }
            case BUDGET -> Comparator
                    .comparing(Proposal::getBudget,
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(byNewest);
            case NEW -> byNewest;
        };
    }

    /**
     * Применяет правила задачи при чтении списка предложений не нужно: задач в
     * ответе больше нет ({@code design.md}, решение 8). Здесь остаётся только
     * карта «предложение → задача», чтобы строка предложения вела туда, где
     * решение живёт дальше ({@code BR-TASK-1}).
     */
    private Map<UUID, UUID> tasksByProposal(List<Task> tasks) {
        Map<UUID, UUID> byProposal = new HashMap<>();
        for (Task task : tasks) {
            byProposal.put(task.getProposal().getId(), task.getId());
        }
        return byProposal;
    }

    /**
     * Авторы сообщений по предложениям — одним запросом.
     *
     * <p>Возвращаем множество идентификаторов, а не число: уникальность
     * участников считает домен вместе с автором и голосовавшими, иначе одна и
     * та же формула жила бы в двух местах. На порядок эти данные не влияют:
     * {@code participants} — справка о задаче ({@code BR-RANK-6}).
     */
    private Map<UUID, Set<UUID>> messageAuthors(List<Proposal> proposals) {
        if (proposals.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Set<UUID>> authors = new HashMap<>();
        for (ProposalParticipant participant : messageRepository.findParticipants(proposals)) {
            authors.computeIfAbsent(participant.proposalId(), id -> new HashSet<>())
                    .add(participant.authorId());
        }
        return authors;
    }

    private Set<UUID> messageAuthors(Proposal proposal) {
        return authorsOf(proposal, messageAuthors(List.of(proposal)));
    }

    private Set<UUID> authorsOf(Proposal proposal, Map<UUID, Set<UUID>> messageAuthors) {
        return messageAuthors.getOrDefault(proposal.getId(), Set.of());
    }

    /**
     * Закрывает голосования, у которых истёк срок, — для всего списка сразу.
     */
    private void closeExpired(List<Proposal> proposals, long members) {
        VotingRules rules = rules();
        Instant now = clock.instant();
        for (Proposal proposal : proposals) {
            if (proposal.getStage() != ProposalStage.DISCUSSION) {
                continue;
            }
            VotingOutcome outcome = VotingOutcome.evaluate(
                    proposal.tally(), rules, members, proposal.getVotingOpenedAt(), now);
            apply(proposal, outcome, now);
        }
    }

    private void closeIfExpired(Proposal proposal, long members) {
        if (proposal.getStage() != ProposalStage.DISCUSSION) {
            return;
        }
        Instant now = clock.instant();
        VotingOutcome outcome = VotingOutcome.evaluate(
                proposal.tally(), rules(), members, proposal.getVotingOpenedAt(), now);
        apply(proposal, outcome, now);
    }

    /**
     * Применяет решение сообщества ({@code BR-LIFE-4}, {@code BR-TASK-1}).
     *
     * <p>«Делаем» — это и есть создание задачи: одно действие, одна
     * транзакция. Кандидатуры переезжают из предложения в задачу до выборов,
     * иначе {@code reconcile} искал бы лидера среди пустой доски. Повторное
     * применение невозможно: стадия уже не {@code DISCUSSION}, и метод
     * выходит раньше — а вторую строку задачи не даст создать уникальный
     * индекс ({@code UNIQUE (proposal_id)}).
     */
    private void apply(Proposal proposal, VotingOutcome outcome, Instant now) {
        if (!outcome.isFinal()) {
            return;
        }
        switch (outcome.decision()) {
            case ACCEPT -> {
                proposal.accept(now);
                Task task = taskRepository.findByProposalId(proposal.getId())
                        .orElseGet(() -> createTask(proposal, now));
                legitimacyService.reconcile(task);
            }
            case REJECT -> proposal.reject(now);
            case KEEP_OPEN -> {
                // Ничего не делаем: голосование продолжается.
            }
        }
    }

    /**
     * Создаёт задачу и переносит в неё кандидатуры ({@code BR-TASK-1},
     * {@code BR-LEADER-1}).
     *
     * <p>Кандидатуры копируются, а не перепривязываются: {@code candidacy}
     * принадлежит предложению и после решения становится архивом. Кандидаты
     * по предложению и по задаче — разные таблицы, потому что у строки не
     * может быть двух владельцев.
     */
    private Task createTask(Proposal proposal, Instant now) {
        Task task = taskRepository.save(Task.create(proposal, now));
        for (Candidacy candidacy : candidacyRepository.findAllForProposal(proposal)) {
            candidateRepository.save(Candidate.nominate(
                    task, candidacy.getMember(), candidacy.getPrice(), now));
        }
        return task;
    }

    private long countMembers(Community community) {
        return userRepository.countByCommunityAndStatus(community, UserStatus.ACTIVE);
    }

    private VotingRules rules() {
        return new VotingRules(
                thresholds.proposalVotingWindow(),
                thresholds.proposalEarlyCloseRatio(),
                thresholds.proposalEarlyCloseLead());
    }

    private ProposalResponse response(Proposal proposal, User viewer, long members,
                                      Collection<UUID> messageAuthors, Instant now,
                                      UUID taskId, boolean withFormat) {
        DecisionTally tally = proposal.tally();
        boolean open = proposal.getStage() == ProposalStage.DISCUSSION;
        var relevance = proposal.relevance(now, thresholds.relevanceWindow());

        // Итог считаем только для открытого голосования: у решённого
        // предложения стадия — уже состоявшееся решение, и пересчитывать его
        // заново значило бы показывать человеку другую причину, чем та, по
        // которой решение приняли.
        String votingStatus = open
                ? VotingOutcome.evaluate(tally, rules(), members,
                        proposal.getCreatedAt(), now).reason()
                : closedReason(proposal.getStage());

        DecisionVote mine = proposal.voteOf(viewer);
        var myReaction = proposal.reactionOf(viewer);
        // BR-FORMAT-4, BR-POLL-4: картинки и опросы нужны только карточке.
        // Список их не рисует, и тянуть их на каждую строку было бы N+1.
        var images = withFormat
                ? formatService.images(proposal.getId())
                : List.<ru.peerflow.proposal.web.dto.ProposalImageResponse>of();
        var polls = withFormat
                ? formatService.polls(proposal.getId(), viewer, open)
                : List.<ru.peerflow.proposal.web.dto.PollResponse>of();
        return new ProposalResponse(
                proposal.getId(),
                proposal.getTitle(),
                proposal.getDescription(),
                proposal.getAuthor().getId(),
                proposal.getAuthor().getDisplayName(),
                proposal.getAuthor().hasAvatar(),
                proposal.getBudget(),
                proposal.getMonthlyBudget(),
                proposal.getKind(),
                proposal.getRate(),
                proposal.getDuties(),
                proposal.getTermEnd(),
                proposal.getStage(),
                tally.votesFor(),
                tally.votesAgainst(),
                proposal.participants(messageAuthors),
                proposal.upCount(),
                proposal.downCount(),
                relevance.score(),
                relevance.waitingForReview(),
                myReaction == null ? null : myReaction.getKind(),
                // BR-REL-1: своё предложение оценивать нельзя, и кнопки должны
                // быть недоступны, а не отклонять нажатие после отправки.
                !Objects.equals(proposal.getAuthor(), viewer),
                proposal.getCreatedAt(),
                proposal.getDecidedAt(),
                rules().deadlineFor(proposal.getCreatedAt()),
                !open,
                votingStatus,
                taskId,
                mine == null ? null : new MyVote(mine.isInFavor(), mine.getUpdatedAt()),
                images,
                polls);
    }

    /**
     * Пояснение к уже закрытому голосованию.
     *
     * <p>Не пересчитываем итог заново: стадия — это состоявшееся решение, и
     * «почему» должно описывать его, а не текущую арифметику голосов.
     */
    private String closedReason(ProposalStage stage) {
        return switch (stage) {
            case ACCEPTED -> "сообщество решило: делаем";
            case REJECTED -> "сообщество решило: не делаем";
            case DISCUSSION -> throw new IllegalStateException(
                    "обсуждение ещё идёт: " + stage);
        };
    }

    private Proposal loadProposal(User member, UUID proposalId) {
        Objects.requireNonNull(proposalId, "предложение обязательно");
        // Ищем только в своём сообществе: чужое предложение не должно даже
        // подтверждать своё существование ({@code BR-PRIV-1}).
        return proposalRepository.findByIdWithVotes(proposalId)
                .filter(proposal -> Objects.equals(proposal.getCommunity(), member.getCommunity()))
                .orElseThrow(() -> new ProposalNotFoundException(proposalId));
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
     * сообщества ({@code BR-JOIN-8}, {@code BR-PRIV-1}).
     *
     * <p>Непринятый, удалённый и чужой аккаунт дают один ответ: сервер не
     * подтверждает даже существование человека из другого сообщества.
     */
    private User loadVisibleMember(User viewer, UUID targetId) {
        Objects.requireNonNull(targetId, "член сообщества обязателен");
        return userRepository.findById(targetId)
                .filter(target -> target.isActiveMember()
                        && Objects.equals(target.getCommunity(), viewer.getCommunity()))
                .orElseThrow(() -> new MemberNotFoundException(targetId));
    }
}
