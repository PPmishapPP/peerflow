package ru.peerflow.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import ru.peerflow.community.domain.Community;
import ru.peerflow.community.domain.User;
import ru.peerflow.community.repo.CommunityRepository;
import ru.peerflow.community.repo.UserRepository;
import ru.peerflow.community.service.MembershipRequiredException;
import ru.peerflow.config.StorageProperties;
import ru.peerflow.discussion.repo.MessageRepository;
import ru.peerflow.legitimacy.repo.CandidateRepository;
import ru.peerflow.legitimacy.repo.LeaderMandateRepository;
import ru.peerflow.legitimacy.repo.LegitimacyEventRepository;
import ru.peerflow.legitimacy.service.LegitimacyService;
import ru.peerflow.legitimacy.service.NotLeaderException;
import ru.peerflow.proposal.domain.Proposal;
import ru.peerflow.proposal.repo.ProposalRepository;
import ru.peerflow.proposal.service.ProposalService;
import ru.peerflow.proposal.web.dto.CreateProposalRequest;
import ru.peerflow.report.repo.AttachmentRepository;
import ru.peerflow.report.repo.BudgetExpenseRepository;
import ru.peerflow.report.repo.ReportCommentRepository;
import ru.peerflow.report.repo.ReportRepository;
import ru.peerflow.report.service.AttachmentNotFoundException;
import ru.peerflow.report.service.ReportService;
import ru.peerflow.report.web.dto.BudgetExpenseResponse;
import ru.peerflow.report.web.dto.CommentRequest;
import ru.peerflow.report.web.dto.ReportCommentResponse;
import ru.peerflow.report.web.dto.ReportResponse;
import ru.peerflow.relevance.domain.RelevanceMark;
import ru.peerflow.reputation.repo.ReputationEntryRepository;
import ru.peerflow.support.PostgresTestBase;
import ru.peerflow.task.domain.Task;
import ru.peerflow.task.repo.TaskRepository;
import ru.peerflow.task.service.TaskNotFoundException;

/**
 * Отчёты лидера, вложения и траты бюджета ({@code BR-LIFE-7},
 * {@code BR-REPORT-1}, {@code BR-REPORT-2}, {@code BR-BUDGET-4},
 * {@code BR-BUDGET-5}, {@code BR-BUDGET-7}).
 *
 * <p>Проверяется то, ради чего эти правила существуют: отчёт публикует только
 * лидер задачи, текст и файлы живут в отчёте, а не в обсуждении предложения,
 * файл проверяется по типу и размеру, траты не могут превысить бюджет, а чужое
 * сообщество не видит ни отчётов, ни файлов.
 */
@SpringBootTest
class ReportServiceTest extends PostgresTestBase {

    /** Трое в сообществе: досрочка наступает на двух голосах «за» из трёх. */
    private static final int MEMBERS = 3;

    /** Цена лидера: чуть ниже потолка — бюджет задачи берётся из неё. */
    private static final long BUDGET = 10000L;

    @Autowired
    private ReportService reportService;

    @Autowired
    private ProposalService proposalService;

    @Autowired
    private ru.peerflow.task.service.ClosureService closureService;

    @Autowired
    private LegitimacyService legitimacyService;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private BudgetExpenseRepository expenseRepository;

    @Autowired
    private ReportRepository reportRepository;

    @Autowired
    private ReportCommentRepository reportCommentRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private ProposalRepository proposalRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CommunityRepository communityRepository;

    @Autowired
    private LegitimacyEventRepository eventRepository;

    @Autowired
    private CandidateRepository candidateRepository;

    @Autowired
    private LeaderMandateRepository mandateRepository;

    @Autowired
    private ReputationEntryRepository reputationRepository;

    @Autowired
    private StorageProperties storageProperties;

    private Community community;
    private final List<User> members = new ArrayList<>();
    private UUID proposalId;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        members.clear();
        community = communityRepository.save(Community.create("Маяк"));
        for (int i = 0; i < MEMBERS; i++) {
            members.add(member("member" + i, "Член " + i));
        }
        proposalId = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Печать листовок", "Описание", 12000L)).id();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    @DisplayName("Текст отчёта живёт в отчёте, а не в обсуждении предложения (BR-LIFE-7)")
    void textReportBecomesReportEntry() throws IOException {
        User leader = electLeader();

        ReportResponse report = reportService.post(leader.getId(), taskId(),
                "Листовки напечатаны, 500 штук", null);

        assertThat(report.reports()).hasSize(1);
        assertThat(report.reports().get(0).body()).isEqualTo("Листовки напечатаны, 500 штук");
        assertThat(report.reports().get(0).authorId()).isEqualTo(leader.getId());
        assertThat(report.reports().get(0).files()).isEmpty();
        assertThat(messageRepository.findAllForProposal(proposal()))
                .as("отчёт не попадает в обсуждение предложения")
                .isEmpty();
    }

    @Test
    @DisplayName("Файл отчёта сохраняется на диск и описывается в ответе (BR-LIFE-7)")
    void fileReportIsStored() throws IOException {
        User leader = electLeader();

        ReportResponse report = reportService.post(leader.getId(), taskId(),
                null, pdf("листовки.pdf"));

        assertThat(report.reports()).hasSize(1);
        var files = report.reports().get(0).files();
        assertThat(files).hasSize(1);
        assertThat(files.get(0).fileName()).isEqualTo("листовки.pdf");
        assertThat(files.get(0).contentType()).isEqualTo("application/pdf");
        assertThat(files.get(0).authorId()).isEqualTo(leader.getId());
        assertThat(files.get(0).url())
                .isEqualTo("/api/attachments/" + files.get(0).id());

        // Файл действительно лежит на диске: описание без файла — битая ссылка.
        assertThat(Files.exists(pathOf(files.get(0).id()))).isTrue();
    }

    @Test
    @DisplayName("Текст и файл в одном отчёте — одна запись (BR-LIFE-7)")
    void textAndFileInOneReport() throws IOException {
        User leader = electLeader();

        ReportResponse report = reportService.post(leader.getId(), taskId(),
                "Подробности в файле", pdf("отчёт.pdf"));

        assertThat(report.reports()).hasSize(1);
        assertThat(report.reports().get(0).body()).isEqualTo("Подробности в файле");
        assertThat(report.reports().get(0).files()).hasSize(1);
    }

    @Test
    @DisplayName("Пустой отчёт не принимается (BR-LIFE-7)")
    void emptyReportIsRejected() {
        User leader = electLeader();

        assertThatThrownBy(() -> reportService.post(leader.getId(), taskId(), "  ", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("пустым");
        assertThat(reportRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Недопустимый тип файла не принимается (BR-LIFE-7)")
    void forbiddenFileTypeIsRejected() {
        User leader = electLeader();
        MultipartFile exe = new MockMultipartFile(
                "file", "virus.exe", "application/octet-stream", new byte[]{1, 2, 3});

        assertThatThrownBy(() -> reportService.post(leader.getId(), taskId(), null, exe))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("тип файла");
        assertThat(attachmentRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Слишком большой файл не принимается (BR-LIFE-7)")
    void tooLargeFileIsRejected() {
        User leader = electLeader();
        MultipartFile huge = new MockMultipartFile(
                "file", "отчёт.pdf", "application/pdf", new byte[11 * 1024 * 1024]);

        assertThatThrownBy(() -> reportService.post(leader.getId(), taskId(), null, huge))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("МБ");
        assertThat(attachmentRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Отчёт публикует только лидер задачи (BR-LIFE-6, BR-LIFE-7)")
    void onlyLeaderCanReport() {
        electLeader();
        User notLeader = members.get(0);

        assertThatThrownBy(() -> reportService.post(
                notLeader.getId(), taskId(), "Отчёт от лица лидера", null))
                .isInstanceOf(NotLeaderException.class);
    }

    @Test
    @DisplayName("Отчёт закрыт для того, кто ещё не член сообщества (BR-PRIV-1)")
    void nonMemberCannotReport() {
        User leader = electLeader();
        User waiting = User.register("waiting", "hash", "Ожидающий");
        userRepository.save(waiting);

        assertThatThrownBy(() -> reportService.post(waiting.getId(), taskId(), "текст", null))
                .isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    @DisplayName("Чужое сообщество не видит отчёт: 404 (BR-PRIV-1)")
    void otherCommunityCannotReadReport() throws IOException {
        User leader = electLeader();
        reportService.post(leader.getId(), taskId(), "текст", null);
        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);

        assertThatThrownBy(() -> reportService.report(stranger.getId(), taskId()))
                .isInstanceOf(TaskNotFoundException.class);
    }

    @Test
    @DisplayName("Чужой файл отчёта недоступен (BR-PRIV-1)")
    void otherCommunityCannotDownloadAttachment() throws IOException {
        User leader = electLeader();
        UUID attachmentId = reportService.post(leader.getId(), taskId(), null, pdf("файл.pdf"))
                .reports().get(0).files().get(0).id();

        Community other = communityRepository.save(Community.create("Другой"));
        User stranger = User.register("stranger", "hash", "Чужой");
        stranger.join(other);
        userRepository.save(stranger);

        assertThatThrownBy(() -> reportService.file(stranger.getId(), attachmentId))
                .isInstanceOf(AttachmentNotFoundException.class);
    }

    @Test
    @DisplayName("Трата уменьшает остаток бюджета (BR-BUDGET-4)")
    void spendReducesRemaining() {
        User leader = electLeader();

        ReportResponse report = reportService.spend(leader.getId(), taskId(), 2000L, "Печать");

        assertThat(report.budget())
                .as("бюджет задачи — цена лидера, а не потолок 12000")
                .isEqualTo(BUDGET);
        assertThat(report.spent()).isEqualTo(2000L);
        assertThat(report.remaining()).isEqualTo(8000L);
        assertThat(report.expenses()).hasSize(1);
        assertThat(report.expenses().get(0).amount()).isEqualTo(2000L);
        assertThat(report.expenses().get(0).note()).isEqualTo("Печать");
    }

    @Test
    @DisplayName("Трата больше остатка не записывается (BR-BUDGET-4)")
    void cannotSpendMoreThanRemaining() {
        User leader = electLeader();
        reportService.spend(leader.getId(), taskId(), 9000L, "Первая трата");

        assertThatThrownBy(() -> reportService.spend(
                leader.getId(), taskId(), 2000L, "Вторая трата"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("остатка бюджета");
        assertThat(expenseRepository.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("Новый лидер начинает счёт трат заново, прошлые остаются в журнале (BR-BUDGET-7)")
    void newLeaderStartsWithCleanSlate() {
        User first = electLeader();
        reportService.spend(first.getId(), taskId(), 6000L, "Печать листовок");

        // Обгон: член 0 собирает больше поддержки, чем у первого лидера, и
        // называет свою цену. Задача остаётся в работе — переголосования нет
        // (BR-LEADER-9), меняется только мандат и бюджет задачи.
        User next = members.get(0);
        legitimacyService.delegate(members.get(1).getId(), proposalId, next.getId());
        legitimacyService.delegate(members.get(2).getId(), proposalId, next.getId());
        legitimacyService.nominateForTask(next.getId(), taskId(), 8000L);

        ReportResponse report = reportService.report(next.getId(), taskId());
        assertThat(task().getStage()).isEqualTo(ru.peerflow.task.domain.TaskStage.IN_WORK);
        assertThat(report.budget())
                .as("бюджет — цена нового лидера")
                .isEqualTo(8000L);
        assertThat(report.spent())
                .as("счёт трат новой попытки пуст: чужие траты её не уменьшают")
                .isZero();
        assertThat(report.remaining()).isEqualTo(8000L);
        assertThat(report.expenses())
                .as("прошлые траты видны как история задачи")
                .hasSize(1)
                .first()
                .extracting(BudgetExpenseResponse::amount)
                .isEqualTo(6000L);
    }

    @Test
    @DisplayName("Без лидера виден потолок как ожидаемый бюджет (BR-BUDGET-2)")
    void showsCeilingWhileNoLeader() {
        // Задачу приняли «делаем», но кандидатов не было: лидера нет.
        proposalService.vote(members.get(0).getId(), proposalId, true);
        proposalService.vote(members.get(1).getId(), proposalId, true);

        ReportResponse report = reportService.report(members.get(0).getId(), taskId());

        assertThat(report.budget())
                .as("пока исполнителя нет, сообщество видит утверждённый потолок")
                .isEqualTo(12000L);
        assertThat(report.spent()).isZero();
        assertThat(report.remaining()).isEqualTo(12000L);
        assertThat(report.canReport()).isFalse();
    }

    @Test
    @DisplayName("Работа без денег: бюджета и остатка нет, тратить нечего (BR-BUDGET-12, BR-WEB-15)")
    void workWithoutMoneyHasNoBudgetFields() {
        UUID noBudgetProposal = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Субботник", "Описание", (Long) null)).id();
        User leader = members.get(2);
        legitimacyService.nominate(leader.getId(), noBudgetProposal, null);
        legitimacyService.delegate(members.get(0).getId(), noBudgetProposal, leader.getId());
        legitimacyService.delegate(members.get(1).getId(), noBudgetProposal, leader.getId());
        proposalService.vote(members.get(0).getId(), noBudgetProposal, true);
        proposalService.vote(members.get(1).getId(), noBudgetProposal, true);
        UUID noBudgetTask = taskRepository.findByProposalId(noBudgetProposal)
                .orElseThrow().getId();

        ReportResponse report = reportService.report(leader.getId(), noBudgetTask);

        assertThat(report.budget())
                .as("у работы без денег бюджета нет, а не ноль")
                .isNull();
        assertThat(report.remaining()).as("остаток отсутствует вместе с бюджетом").isNull();
        assertThat(report.spent()).isZero();
        assertThat(report.canReport()).as("отчитываться о ходе работы можно").isTrue();
        assertThat(report.canSpend()).as("тратить не из чего").isFalse();

        assertThatThrownBy(() -> reportService.spend(
                leader.getId(), noBudgetTask, 100L, "Чай"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("нет денежного бюджета");
        assertThat(expenseRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Без лидера и без потолка ожидаемого бюджета нет (BR-BUDGET-10)")
    void showsNoExpectedBudgetWithoutCeiling() {
        UUID freeProposal = proposalService.create(members.get(0).getId(),
                new CreateProposalRequest("Субботник", "Описание", (Long) null)).id();
        proposalService.vote(members.get(0).getId(), freeProposal, true);
        proposalService.vote(members.get(1).getId(), freeProposal, true);
        UUID freeTask = taskRepository.findByProposalId(freeProposal).orElseThrow().getId();

        ReportResponse report = reportService.report(members.get(0).getId(), freeTask);

        assertThat(report.budget())
                .as("потолка нет — и ожидаемого бюджета нет")
                .isNull();
        assertThat(report.remaining()).isNull();
        assertThat(report.canSpend()).isFalse();
    }

    @Test
    @DisplayName("Тратить бюджет может только лидер (BR-BUDGET-4)")
    void onlyLeaderCanSpend() {
        electLeader();

        assertThatThrownBy(() -> reportService.spend(
                members.get(0).getId(), taskId(), 1000L, "Чужая трата"))
                .isInstanceOf(NotLeaderException.class);
        assertThat(expenseRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Закрытая задача только читается (BR-TASK-5)")
    void closedTaskIsReadOnly() throws IOException {
        User leader = electLeader();
        reportService.post(leader.getId(), taskId(), "Работа идёт", null);
        // Закрываем задачу голосами сообщества.
        closeTask();

        ReportResponse report = reportService.report(leader.getId(), taskId());
        assertThat(report.reports())
                .as("отчёты закрытой задачи остаются читаемыми")
                .hasSize(1);
        assertThat(report.canReport()).isFalse();

        assertThatThrownBy(() -> reportService.post(leader.getId(), taskId(), "Ещё отчёт", null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reportService.spend(leader.getId(), taskId(), 100L, "Трата"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Метки не двигают отчёты: порядок остаётся по дате создания (BR-REPORT-1, BR-REL-4)")
    void marksDoNotMoveReports() throws IOException {
        User leader = electLeader();
        UUID first = reportId(reportService.post(leader.getId(), taskId(), "Первый", null), 0);
        UUID second = reportId(reportService.post(leader.getId(), taskId(), "Второй", null), 1);

        // Второму отчёту ставим «вверх», первому — «вниз»: если бы метки
        // участвовали в порядке, блоки поменялись бы местами.
        reportService.markReport(members.get(0).getId(), second, RelevanceMark.UP);
        reportService.markReport(members.get(1).getId(), second, RelevanceMark.UP);
        reportService.markReport(members.get(0).getId(), first, RelevanceMark.DOWN);

        ReportResponse after = reportService.report(members.get(2).getId(), taskId());
        assertThat(reportBodies(after)).containsExactly("Первый", "Второй");
        assertThat(after.reports().get(0).down()).isEqualTo(1);
        assertThat(after.reports().get(1).up()).isEqualTo(2);
    }

    @Test
    @DisplayName("Свой отчёт оценивать нельзя (BR-REL-1)")
    void authorCannotMarkOwnReport() throws IOException {
        User leader = electLeader();
        UUID reportId = reportId(reportService.post(leader.getId(), taskId(), "Отчёт", null), 0);

        assertThatThrownBy(() -> reportService.markReport(
                leader.getId(), reportId, RelevanceMark.UP))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("свой отчёт");
    }

    @Test
    @DisplayName("Комментировать отчёт может любой член (BR-REPORT-2)")
    void anyMemberCanComment() throws IOException {
        User leader = electLeader();
        UUID reportId = reportId(reportService.post(leader.getId(), taskId(), "Отчёт", null), 0);

        var comments = reportService.comment(members.get(0).getId(), reportId,
                new CommentRequest("А где фото?", null));

        assertThat(comments).hasSize(1);
        assertThat(comments.get(0).body()).isEqualTo("А где фото?");
        assertThat(comments.get(0).authorId()).isEqualTo(members.get(0).getId());
        assertThat(comments.get(0).reply()).isNull();
    }

    @Test
    @DisplayName("Пустой комментарий не создаётся (BR-REPORT-2)")
    void emptyCommentIsRejected() throws IOException {
        User leader = electLeader();
        UUID reportId = reportId(reportService.post(leader.getId(), taskId(), "Отчёт", null), 0);

        assertThatThrownBy(() -> reportService.comment(members.get(0).getId(), reportId,
                new CommentRequest("   ", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(reportCommentRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Ответ на комментарий даёт только лидер и одним уровнем (BR-DISC-8)")
    void onlyLeaderRepliesAndOnlyOneLevel() throws IOException {
        User leader = electLeader();
        UUID reportId = reportId(reportService.post(leader.getId(), taskId(), "Отчёт", null), 0);
        UUID rootId = reportService.comment(members.get(0).getId(), reportId,
                new CommentRequest("Где фото?", null)).get(0).id();

        assertThatThrownBy(() -> reportService.comment(members.get(1).getId(), reportId,
                new CommentRequest("Я тоже отвечу", rootId.toString())))
                .as("отвечать может только ведущий отчёта")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("только ведущий");

        var withReply = reportService.comment(leader.getId(), reportId,
                new CommentRequest("Фото в файле отчёта", rootId.toString()));
        UUID replyId = withReply.get(0).reply().id();
        assertThat(withReply.get(0).reply().body()).isEqualTo("Фото в файле отчёта");

        assertThatThrownBy(() -> reportService.comment(leader.getId(), reportId,
                new CommentRequest("Ещё глубже", replyId.toString())))
                .as("второго уровня вложенности нет")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("верхнего уровня");
    }

    @Test
    @DisplayName("Комментарии к отчёту упорядочены по значимости (BR-DISC-6, BR-DISC-7)")
    void commentsAreOrderedByRelevance() throws IOException {
        User leader = electLeader();
        UUID reportId = reportId(reportService.post(leader.getId(), taskId(), "Отчёт", null), 0);
        UUID first = reportService.comment(members.get(0).getId(), reportId,
                new CommentRequest("Первый", null)).get(0).id();
        reportService.comment(members.get(0).getId(), reportId,
                new CommentRequest("Второй", null));

        // Неоценённый «Второй» стоит выше оценённого «Первого»: блок ожидания.
        var before = reportService.report(members.get(2).getId(), taskId())
                .reports().get(0).comments();
        assertThat(before).extracting(ReportCommentResponse::body)
                .containsExactly("Первый", "Второй");

        // Как только у «Первого» появляется метка, порядок значения не меняет:
        // он остаётся в общем порядке по значимости, а «Второй» — в ожидании.
        // Оценивает другой член: свой комментарий оценивать нельзя ({@code BR-REL-1}).
        reportService.markComment(members.get(1).getId(), reportId, first, RelevanceMark.UP);
        var after = reportService.report(members.get(2).getId(), taskId())
                .reports().get(0).comments();
        assertThat(after).extracting(ReportCommentResponse::body)
                .as("неоценённое по-прежнему выше оценённого")
                .containsExactly("Второй", "Первый");
    }

    @Test
    @DisplayName("В закрытой задаче комментарии и метки не принимаются (BR-TASK-5)")
    void closedTaskRejectsCommentsAndMarks() throws IOException {
        User leader = electLeader();
        UUID reportId = reportId(reportService.post(leader.getId(), taskId(), "Отчёт", null), 0);
        UUID commentId = reportService.comment(members.get(0).getId(), reportId,
                new CommentRequest("Вопрос", null)).get(0).id();
        closeTask();

        assertThatThrownBy(() -> reportService.comment(members.get(0).getId(), reportId,
                new CommentRequest("Поздно", null)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reportService.markReport(
                members.get(0).getId(), reportId, RelevanceMark.UP))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reportService.markComment(
                members.get(1).getId(), reportId, commentId, RelevanceMark.UP))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Ответ прежнего лидера остаётся после смены лидера (BR-DISC-8)")
    void replyOfPreviousLeaderRemains() throws IOException {
        User first = electLeader();
        UUID reportId = reportId(reportService.post(first.getId(), taskId(), "Отчёт", null), 0);
        UUID rootId = reportService.comment(members.get(0).getId(), reportId,
                new CommentRequest("Где фото?", null)).get(0).id();
        reportService.comment(first.getId(), reportId,
                new CommentRequest("Фото ниже", rootId.toString()));

        // Обгон: член 1 собирает больше поддержки и становится лидером.
        User next = members.get(1);
        legitimacyService.delegate(members.get(2).getId(), proposalId, next.getId());
        legitimacyService.delegate(first.getId(), proposalId, next.getId());
        legitimacyService.nominateForTask(next.getId(), taskId(), 9000L);
        reportService.report(next.getId(), taskId());

        var comments = reportService.report(next.getId(), taskId()).reports().get(0).comments();
        assertThat(comments.get(0).reply())
                .as("ответ прежнего лидера сохранился")
                .isNotNull();
        assertThat(comments.get(0).reply().authorId()).isEqualTo(first.getId());
    }

    /**
     * Проводит задачу в работу и выбирает лидером третьего члена: два голоса
     * «за» из трёх дают досрочное решение, поддержка двух — мандат.
     */
    private User electLeader() {
        User leader = members.get(2);
        legitimacyService.nominate(leader.getId(), proposalId, BUDGET);
        legitimacyService.delegate(members.get(0).getId(), proposalId, leader.getId());
        legitimacyService.delegate(members.get(1).getId(), proposalId, leader.getId());
        proposalService.vote(members.get(0).getId(), proposalId, true);
        proposalService.vote(members.get(1).getId(), proposalId, true);
        return leader;
    }

    private void closeTask() {
        // Закрытие идёт правилами домена: лидер запускает процедуру, сообщество
        // голосует. Обходить их здесь незачем — итог должен быть настоящим.
        User leader = mandateRepository.findActive(task()).orElseThrow().getLeader();
        closureService.open(leader.getId(), taskId());
        closureService.vote(members.get(0).getId(), taskId(), true);
        closureService.vote(members.get(1).getId(), taskId(), true);
    }

    private Proposal proposal() {
        return proposalRepository.findById(proposalId).orElseThrow();
    }

    private Task task() {
        return taskRepository.findByProposalId(proposalId).orElseThrow();
    }

    private UUID taskId() {
        return task().getId();
    }

    private Path pathOf(UUID attachmentId) {
        String relative = attachmentRepository.findById(attachmentId).orElseThrow().getPath();
        return storageProperties.rootPath().resolve(relative);
    }

    private UUID reportId(ReportResponse response, int index) {
        return response.reports().get(index).id();
    }

    private List<String> reportBodies(ReportResponse response) {
        return response.reports().stream().map(entry -> entry.body()).toList();
    }

    private MultipartFile pdf(String name) {
        return new MockMultipartFile("file", name, "application/pdf",
                "%PDF-1.4 тест".getBytes(StandardCharsets.UTF_8));
    }

    private User member(String login, String displayName) {
        User user = User.register(login, "hash", displayName);
        user.join(community);
        return userRepository.save(user);
    }

    private void cleanDatabase() {
        // Файлы убираем вместе с описаниями: иначе следующий тест видел бы
        // вложения прошлого.
        for (var attachment : attachmentRepository.findAll()) {
            Path path = storageProperties.rootPath().resolve(attachment.getPath());
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // Файла может уже не быть — это не повод ронять тест.
            }
        }
        expenseRepository.deleteAll();
        attachmentRepository.deleteAll();
        reportCommentRepository.deleteAll();
        reportRepository.deleteAll();
        messageRepository.deleteAll();
        reputationRepository.deleteAll();
        mandateRepository.deleteAll();
        candidateRepository.deleteAll();
        eventRepository.deleteAll();
        taskRepository.deleteAll();
        proposalRepository.deleteAll();
        userRepository.deleteAll();
        communityRepository.deleteAll();
    }
}
