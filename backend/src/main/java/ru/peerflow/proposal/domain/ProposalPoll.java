package ru.peerflow.proposal.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import ru.peerflow.community.domain.User;
import ru.peerflow.shared.domain.BaseEntity;

/**
 * Совещательный опрос внутри описания предложения ({@code BR-POLL-1}–
 * {@code BR-POLL-4}).
 *
 * <p>Опрос — это мнение, а не решение. Здесь нет ни срока, ни стадии, ни связи
 * с голосованием «делаем / не делаем»: {@link Proposal#tally()} о нём не знает,
 * значимость его не читает ({@code BR-POLL-1}, {@code BR-VOTE-6},
 * {@code BR-RANK-6}). Правило держится тем, что опрос живёт отдельно от
 * {@link DecisionVote} и {@link ProposalReaction}.
 *
 * <p>Ключ {@code pollKey} приходит из якоря {@code [[poll:<key>]]} в тексте
 * ({@code design.md}, решение 2) и уникален в пределах предложения: иначе один
 * якорь указывал бы на два опроса.
 *
 * <p>Варианты и ответы — часть агрегата: без опроса они не имеют смысла и
 * умирают вместе с ним ({@code cascade = ALL}, {@code orphanRemoval}).
 */
@Entity
@Table(name = "proposal_poll")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProposalPoll extends BaseEntity {

    /** Сколько вариантов ответа обязательно, чтобы опрос имел смысл. */
    public static final int MIN_OPTIONS = 2;

    /** Больше десяти вариантов читатель не выбирает — это уже список, а не выбор. */
    public static final int MAX_OPTIONS = 10;

    /** Предел вопроса: длиннее — это не вопрос, а абзац текста. */
    public static final int MAX_QUESTION_LENGTH = 300;

    /** Предел варианта ответа. */
    public static final int MAX_OPTION_LENGTH = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "proposal_id", nullable = false, updatable = false)
    private Proposal proposal;

    /** Ключ из якоря {@code [[poll:<key>]]}; уникален в пределах предложения. */
    @NotBlank
    @Size(max = 64)
    @Column(name = "poll_key", nullable = false, length = 64, updatable = false)
    private String pollKey;

    @NotBlank
    @Size(max = MAX_QUESTION_LENGTH)
    @Column(name = "question", nullable = false, length = MAX_QUESTION_LENGTH)
    private String question;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "poll", cascade = CascadeType.ALL)
    @OrderBy("sortOrder asc")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private List<ProposalPollOption> options = new ArrayList<>();

    /**
     * Ответы на опрос.
     *
     * <p>Отдельной коллекции нет: ответ принадлежит варианту (см.
     * {@link ProposalPollOption}), и его {@code option_id} объявлен
     * {@code NOT NULL}. Вторая коллекция на ту же строку заставила бы Hibernate
     * обнулять {@code option_id} при удалении, и база справедливо отказывала бы.
     *
     * @return все ответы по вариантам в порядке показа
     */
    public List<ProposalPollVote> votes() {
        List<ProposalPollVote> all = new ArrayList<>();
        for (ProposalPollOption option : options) {
            all.addAll(option.getVotes());
        }
        return all;
    }

    private ProposalPoll(Proposal proposal, String pollKey, String question, Instant now) {
        this.proposal = proposal;
        this.pollKey = pollKey;
        this.question = question;
        this.createdAt = now;
    }

    /**
     * Создаёт опрос ({@code BR-POLL-2}).
     *
     * <p>Проверки вариантов — здесь, а не в контроллере: опрос без вопроса или с
     * одним вариантом не должен сохраниться ни одним путём.
     *
     * @param proposal предложение, в описание которого входит опрос
     * @param pollKey  ключ из якоря
     * @param question вопрос
     * @param labels   варианты ответа по порядку
     * @param now      момент создания
     * @return новый опрос
     * @throws IllegalArgumentException если вопрос пуст, вариантов не от двух
     *                                  до десяти или вариант пуст
     */
    public static ProposalPoll create(Proposal proposal, String pollKey, String question,
                                      List<String> labels, Instant now) {
        Objects.requireNonNull(proposal, "предложение обязательно");
        Objects.requireNonNull(now, "момент создания обязателен");
        String key = requireKey(pollKey);
        String text = requireQuestion(question);
        List<String> answers = requireLabels(labels);

        ProposalPoll poll = new ProposalPoll(proposal, key, text, now);
        for (int position = 0; position < answers.size(); position++) {
            poll.options.add(new ProposalPollOption(poll, answers.get(position), position));
        }
        return poll;
    }

    /**
     * Ответ или смена ответа на опрос ({@code BR-POLL-3}).
     *
     * <p>Один человек — один ответ: повторный выбор двигает ту же строку в
     * другой вариант, а не добавляет вторую. Ответить может только действующий
     * член сообщества предложения, и только пока идёт обсуждение — общее правило
     * {@code BR-LIFE-2}, которое применяется здесь же, чтобы его нельзя было
     * обойти новым эндпоинтом ({@code BR-POLL-5}).
     *
     * <p>Строка принадлежит варианту: при смене выбора её надо убрать из
     * прежнего варианта и положить в новый — иначе коллекции вариантов
     * разойдутся, и подсчёт итогов соврёт.
     *
     * @param member   отвечающий
     * @param optionId выбранный вариант
     * @param now      момент ответа
     * @throws IllegalStateException    если обсуждение закрыто или отвечает не
     *                                  член сообщества
     * @throws IllegalArgumentException если варианта нет в этом опросе
     */
    public void answer(User member, UUID optionId, Instant now) {
        Objects.requireNonNull(member, "отвечающий обязателен");
        Objects.requireNonNull(optionId, "вариант обязателен");
        Objects.requireNonNull(now, "момент ответа обязателен");
        proposal.requireDiscussionOpen("ответить на опрос нельзя");
        if (!member.isActiveMember()
                || !Objects.equals(member.getCommunity(), proposal.getCommunity())) {
            throw new IllegalStateException("отвечать может только член сообщества");
        }
        ProposalPollOption option = optionOf(optionId);
        if (option == null) {
            throw new IllegalArgumentException("в этом опросе нет такого варианта");
        }
        ProposalPollVote existing = voteOf(member);
        if (existing == null) {
            option.addVote(new ProposalPollVote(this, member, option, now));
        } else {
            ProposalPollOption previous = existing.getOption();
            existing.changeTo(option, now);
            if (!Objects.equals(previous, option)) {
                previous.removeVote(existing);
                option.addVote(existing);
            }
        }
    }

    /**
     * Выбор этого человека, если он отвечал.
     *
     * @param candidate член сообщества
     * @return ответ или {@code null}
     */
    public ProposalPollVote voteOf(User candidate) {
        return votes().stream()
                .filter(vote -> vote.isCastBy(candidate))
                .findFirst()
                .orElse(null);
    }

    /**
     * Число ответов на вариант ({@code BR-POLL-4}).
     *
     * @param option вариант
     * @return сколько человек выбрали его
     */
    public long countFor(ProposalPollOption option) {
        return option.voteCount();
    }

    /**
     * Сколько человек ответили на опрос.
     *
     * @return число ответивших
     */
    public long answers() {
        return votes().size();
    }

    /**
     * Вариант по идентификатору.
     *
     * @param optionId идентификатор
     * @return вариант или {@code null}, если он из другого опроса
     */
    public ProposalPollOption optionOf(UUID optionId) {
        return options.stream()
                .filter(option -> Objects.equals(option.getId(), optionId))
                .findFirst()
                .orElse(null);
    }

    /**
     * Варианты по порядку — только для чтения.
     *
     * @return неизменяемый список вариантов
     */
    public List<ProposalPollOption> getOptions() {
        return Collections.unmodifiableList(options);
    }

    /**
     * Строка итога: вариант и сколько человек его выбрали ({@code BR-POLL-4}).
     *
     * @param option вариант
     * @return итог по варианту
     */
    public OptionTally tallyOf(ProposalPollOption option) {
        return new OptionTally(option, countFor(option));
    }

    /**
     * Итог опроса по вариантам в порядке показа.
     *
     * @return итоги по каждому варианту
     */
    public List<OptionTally> tally() {
        return options.stream().map(this::tallyOf).toList();
    }

    private static String requireKey(String pollKey) {
        String key = pollKey == null ? "" : pollKey.trim();
        if (key.isEmpty()) {
            throw new IllegalArgumentException("у опроса должен быть ключ");
        }
        if (key.length() > 64) {
            throw new IllegalArgumentException("ключ опроса длиннее 64 символов");
        }
        return key;
    }

    private static String requireQuestion(String question) {
        String text = question == null ? "" : question.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("у опроса должен быть вопрос");
        }
        if (text.length() > MAX_QUESTION_LENGTH) {
            throw new IllegalArgumentException(
                    "вопрос опроса длиннее " + MAX_QUESTION_LENGTH + " символов");
        }
        return text;
    }

    private static List<String> requireLabels(List<String> labels) {
        if (labels == null) {
            throw new IllegalArgumentException("у опроса должны быть варианты ответа");
        }
        List<String> answers = new ArrayList<>();
        for (String label : labels) {
            String text = label == null ? "" : label.trim();
            if (text.isEmpty()) {
                throw new IllegalArgumentException("вариант ответа не может быть пустым");
            }
            if (text.length() > MAX_OPTION_LENGTH) {
                throw new IllegalArgumentException(
                        "вариант ответа длиннее " + MAX_OPTION_LENGTH + " символов");
            }
            answers.add(text);
        }
        if (answers.size() < MIN_OPTIONS) {
            throw new IllegalArgumentException(
                    "у опроса должно быть не меньше " + MIN_OPTIONS + " вариантов");
        }
        if (answers.size() > MAX_OPTIONS) {
            throw new IllegalArgumentException(
                    "у опроса должно быть не больше " + MAX_OPTIONS + " вариантов");
        }
        return answers;
    }

    @Override
    public String toString() {
        return "ProposalPoll{id=" + id + ", key=" + pollKey + "}";
    }

    /**
     * Итог по одному варианту ({@code BR-POLL-4}).
     *
     * @param option вариант
     * @param votes  сколько человек его выбрали
     */
    public record OptionTally(ProposalPollOption option, long votes) {
    }
}
