package ru.peerflow.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import ru.peerflow.support.PostgresTestBase;

/**
 * Интеграционный тест миграций Flyway на настоящем PostgreSQL (Testcontainers).
 *
 * <p>Проверяем то, от чего зависит вся дальнейшая работа со схемой:
 * <ul>
 *   <li>миграции из {@code classpath:db/migration} накатываются при старте;</li>
 *   <li>в истории Flyway нет неуспешных и «зависших» миграций;</li>
 *   <li>служебные объекты базовой миграции действительно созданы —
 *       расширение {@code pgcrypto} и функция {@code gen_random_uuid()},
 *       на которую опираются UUID-ключи всех доменных таблиц.</li>
 * </ul>
 *
 * <p>Тест осознанно опирается на бин {@link Flyway}, а не на ручной вызов
 * {@code Flyway.configure()}: так проверяется та же конфигурация, с которой
 * приложение поднимается в бою ({@code spring.flyway.*}).
 */
@SpringBootTest
class FlywayMigrationTest extends PostgresTestBase {

    @Autowired
    private Flyway flyway;

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("Все миграции применены: нет неуспешных и ожидающих")
    void allMigrationsAreApplied() {
        MigrationInfo[] all = flyway.info().all();
        assertThat(all)
                .as("должна быть хотя бы базовая миграция V1")
                .isNotEmpty();

        assertThat(flyway.info().pending())
                .as("после старта не должно остаться неприменённых миграций")
                .isEmpty();

        assertThat(all)
                .as("ни одна миграция не должна быть в состоянии FAILED")
                .noneMatch(info -> info.getState() == MigrationState.FAILED);

        assertThat(all)
                .extracting(MigrationInfo::getVersion)
                .as("базовая миграция V1 входит в историю")
                .anyMatch(version -> version != null && "1".equals(version.getVersion()));
    }

    @Test
    @DisplayName("Повторный migrate() ничего не делает — миграции идемпотентны")
    void repeatedMigrateAppliesNothing() {
        int appliedBefore = flyway.info().applied().length;

        flyway.migrate();

        assertThat(flyway.info().applied())
                .as("схема уже накатана, повторный запуск не применяет миграций")
                .hasSize(appliedBefore);
    }

    @Test
    @DisplayName("Базовая миграция создала gen_random_uuid(), ключи UUID работают")
    void baselineCreatesUuidGenerator() throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet resultSet = statement.executeQuery(
                        "select gen_random_uuid(), gen_random_uuid()")) {
            assertThat(resultSet.next()).isTrue();

            UUID first = resultSet.getObject(1, UUID.class);
            UUID second = resultSet.getObject(2, UUID.class);

            assertThat(first).isNotNull();
            assertThat(second).isNotNull();
            assertThat(first).as("генератор не должен повторять значения").isNotEqualTo(second);
        }
    }

    @Test
    @DisplayName("История Flyway доступна и содержит успешную запись о V1")
    void flywayHistoryTableIsAvailable() throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet resultSet = statement.executeQuery(
                        "select version, success from flyway_schema_history where version = '1'")) {
            assertThat(resultSet.next()).as("в истории должна быть запись о миграции V1").isTrue();
            assertThat(resultSet.getBoolean("success")).isTrue();
        }
    }

    @Test
    @DisplayName("Владение работой переехало на задачу, старых колонок нет (BR-TASK-1)")
    void ownershipMovedToTask() throws Exception {
        assertThat(columnsOf("task"))
                .contains("id", "proposal_id", "community_id", "stage", "task_budget",
                        "created_at", "decided_at", "closure_opened_at");

        assertThat(columnsOf("candidacy"))
                .as("кандидатура по предложению — отдельная таблица (BR-LEADER-1)")
                .contains("proposal_id", "member_id", "price")
                .doesNotContain("task_id");

        for (String table : new String[] {
                "candidate", "leader_mandate", "closure_vote", "budget_expense",
                "reputation_ledger" }) {
            assertThat(columnsOf(table))
                    .as("%s принадлежит задаче, а не предложению (BR-TASK-1)", table)
                    .contains("task_id")
                    .doesNotContain("proposal_id");
        }

        assertThat(columnsOf("proposal"))
                .as("потолок остался у предложения, бюджет задачи уехал в task (BR-BUDGET-3)")
                .contains("budget")
                .doesNotContain("task_budget", "closure_opened_at");
    }

    @Test
    @DisplayName("Схема держит «одно решение — одна задача» и один действующий мандат (BR-TASK-1)")
    void schemaKeepsOneTaskPerProposal() throws Exception {
        assertThat(indexDefinition("uk_task_proposal"))
                .as("уникальность proposal_id — само правило, а не проверка в сервисе")
                .isNotNull()
                .contains("UNIQUE");

        assertThat(indexDefinition("uk_leader_mandate_active"))
                .as("действующий мандат у задачи ровно один (BR-LEGIT-4)")
                .isNotNull()
                .contains("WHERE (ended_at IS NULL)");

        assertThat(checkConstraint("leader_mandate", "ck_leader_mandate_reason"))
                .as("порога удержания больше нет: обгон и конец поддержки (BR-LEADER-9, BR-LEADER-10)")
                .contains("OVERTAKEN", "UNSUPPORTED", "TASK_CLOSED")
                .doesNotContain("MANDATE_LOST");

        assertThat(checkConstraint("proposal", "ck_proposal_stage"))
                .as("у предложения остались только обсуждение и решение (BR-LIFE-2)")
                .contains("DISCUSSION", "ACCEPTED", "REJECTED")
                .doesNotContain("IN_WORK");

        assertThat(checkConstraint("task", "ck_task_stage"))
                .contains("IN_WORK", "CLOSED");
    }

    @Test
    @DisplayName("Схема подзадач: дерево, стадии и исполнитель (BR-SUB-1, BR-SUB-5)")
    void subtaskSchemaCarriesTreeAndStages() throws Exception {
        assertThat(columnsOf("subtask"))
                .as("подзадача знает корень, родителя, исполнителя и свои моменты")
                .contains("id", "task_id", "parent_id", "title", "description",
                        "executor_id", "stage", "created_at", "claimed_at", "closed_at");

        assertThat(checkConstraint("subtask", "ck_subtask_stage"))
                .as("стадии подзадачи: в работе, на проверке, закрыта (BR-SUB-5)")
                .contains("IN_WORK", "ON_REVIEW", "CLOSED");

        assertThat(checkConstraint("subtask", "ck_subtask_title_not_blank"))
                .as("подзадача без заголовка не создаётся (BR-SUB-1)")
                .isNotNull();
        assertThat(checkConstraint("subtask", "ck_subtask_description_not_blank"))
                .as("подзадача без описания не создаётся (BR-SUB-1)")
                .isNotNull();

        assertThat(indexDefinition("idx_subtask_task_parent_created_at"))
                .as("дерево задачи читается одним запросом (BR-SUB-8)")
                .isNotNull()
                .contains("task_id", "parent_id", "created_at");
        assertThat(indexDefinition("idx_subtask_executor_id"))
                .as("профиль ищет подзадачи исполнителя (BR-SUB-11)")
                .isNotNull();
    }

    @Test
    @DisplayName("Схема отчёта: ровно один владелец — задача или подзадача (BR-SUB-4)")
    void reportHasExactlyOneOwner() throws Exception {
        assertThat(columnsOf("report"))
                .as("отчёт ссылается на задачу или подзадачу и помнит роль автора")
                .contains("task_id", "subtask_id", "author_role");

        assertThat(checkConstraint("report", "ck_report_owner"))
                .as("отчёт без владельца и отчёт с двумя владельцами отклоняются базой")
                .isNotNull()
                .contains("task_id IS NULL", "subtask_id IS NULL")
                .contains("<>");

        assertThat(checkConstraint("report", "ck_report_author_role"))
                .as("роль автора — лидер или исполнитель (BR-SUB-4)")
                .contains("LEADER", "EXECUTOR");

        assertThat(indexDefinition("idx_report_subtask_created_at"))
                .as("отчёты подзадачи упорядочены по времени (BR-REPORT-1)")
                .isNotNull()
                .contains("subtask_id", "created_at");
    }

    @Test
    @DisplayName("Схема отчёта не даёт оставить отчёт без владельца (BR-SUB-4)")
    void reportOwnerConstraintIsExclusive() throws Exception {
        // Ограничение проверяется по определению в базе: вставить настоящий
        // отчёт без владельца в тесте схемы нечем — у тестовой базы нет ни
        // пользователя, ни задачи. `<>` в определении и есть «ровно один».
        String definition = checkConstraint("report", "ck_report_owner");
        assertThat(definition)
                .as("либо задача, либо подзадача — не оба и не ни одного")
                .contains("task_id IS NULL")
                .contains("subtask_id IS NULL")
                .contains("<>");
    }

    @Test
    @DisplayName("Схема признания: жест, запас и источник репутации (BR-RECOG-1, BR-RECOG-3)")
    void recognitionSchemaCarriesGiftsAndSupply() throws Exception {
        assertThat(columnsOf("recognition_gift"))
                .as("жест хранит дающего, получателя, работу и число (BR-RECOG-3)")
                .contains("id", "from_member_id", "to_member_id", "subject_kind",
                        "subject_id", "points", "created_at");

        assertThat(checkConstraint("recognition_gift", "ck_recognition_gift_subject_kind"))
                .as("предмет жеста — задача или подзадача (BR-RECOG-3)")
                .contains("TASK", "SUBTASK");
        assertThat(checkConstraint("recognition_gift", "ck_recognition_gift_points_positive"))
                .as("жест передаёт признание, а не забирает его (BR-RECOG-3)")
                .contains("points > 0");
        assertThat(checkConstraint("recognition_gift", "ck_recognition_gift_not_self"))
                .as("признать себя нельзя — это правило базы, а не сервиса (BR-RECOG-3)")
                .contains("from_member_id")
                .contains("<>");

        assertThat(columnsOf("recognition_account"))
                .as("запас — остаток и момент, к которому он относится (BR-RECOG-2)")
                .contains("id", "member_id", "balance", "topped_up_at");
        assertThat(indexDefinition("uk_recognition_account_member"))
                .as("у человека один запас (BR-RECOG-1)")
                .isNotNull()
                .contains("UNIQUE");

        assertThat(columnsOf("reputation_ledger"))
                .as("запись репутации ссылается на жест и остаётся без задачи у подзадач")
                .contains("recognition_gift_id")
                .contains("task_id");
        assertThat(checkConstraint("reputation_ledger", "ck_reputation_reason"))
                .as("источник репутации — признание; старые строки остаются историей (BR-REP-1)")
                .contains("TASK_CLOSED", "RECOGNITION");
        assertThat(checkConstraint("reputation_ledger", "ck_reputation_work"))
                .as("у записи есть работа: задача или жест (BR-REP-1)")
                .contains("task_id IS NOT NULL", "recognition_gift_id IS NOT NULL");
        assertThat(indexDefinition("uk_reputation_ledger_task"))
                .as("ограничения «одна запись на задачу» больше нет (BR-REP-1)")
                .isNull();
        assertThat(indexDefinition("uk_reputation_ledger_gift"))
                .as("один жест даёт ровно одну запись (BR-REP-1)")
                .isNotNull()
                .contains("UNIQUE");
    }

    @Test
    @DisplayName("Схема постоянной работы: вид, ставка, срок и обязанности (BR-WORK-1, BR-WORK-2)")
    void standingWorkSchemaLivesOnProposal() throws Exception {
        assertThat(columnsOf("proposal"))
                .as("вид работы, обязанности, срок и ставка живут у предложения (BR-TASK-6)")
                .contains("kind", "duties", "term_end", "rate");

        assertThat(checkConstraint("proposal", "ck_proposal_kind"))
                .as("работа бывает разовой или постоянной (BR-WORK-1)")
                .contains("ONE_OFF", "STANDING");

        assertThat(checkConstraint("proposal", "ck_proposal_work"))
                .as("постоянная работа не бывает с потолком, а разовая — со ставкой (BR-BUDGET-11)")
                .contains("ONE_OFF", "STANDING")
                .contains("rate IS NULL", "rate IS NOT NULL");

        assertThat(checkConstraint("proposal", "ck_proposal_rate"))
                .as("ставка положительна, а у разовой работы её нет (BR-WORK-2)")
                .contains("rate > 0");

        assertThat(checkConstraint("proposal", "ck_proposal_budget_positive"))
                .as("потолок необязателен, но положителен, если указан (BR-BUDGET-2)")
                .contains("budget IS NULL")
                .contains("budget > 0");

        assertThat(columnsOf("proposal"))
                .as("у постоянной работы есть денежный бюджет на месяц (BR-BUDGET-13)")
                .contains("monthly_budget");
        assertThat(nullableColumnsOf("proposal"))
                .as("месячный бюджет необязателен (BR-BUDGET-13)")
                .contains("monthly_budget");
        assertThat(checkConstraint("proposal", "ck_proposal_monthly_budget_positive"))
                .as("месячный бюджет положителен, если указан (BR-BUDGET-13)")
                .contains("monthly_budget > 0");
    }

    @Test
    @DisplayName("Бюджет разовой работы может быть пустым, но не нулевым (BR-BUDGET-2, BR-BUDGET-12)")
    void oneOffBudgetIsNullableButNotZero() throws Exception {
        assertThat(nullableColumnsOf("proposal"))
                .as("работа без денег хранится как NULL, а не как ноль (BR-BUDGET-12)")
                .contains("budget");

        UUID author = insertRow(
                "insert into app_user (login, password_hash, display_name)"
                        + " values ('budget-author-" + UUID.randomUUID() + "', 'hash', 'Автор')"
                        + " returning id");
        UUID community = insertRow(
                "insert into community (name) values ('Бюджет-" + UUID.randomUUID() + "')"
                        + " returning id");
        String insert = "insert into proposal (id, author_id, community_id, title, description,"
                + " kind, stage, created_at, voting_opened_at, budget)"
                + " values (gen_random_uuid(), ?, ?, ?, 'Описание', 'ONE_OFF', 'DISCUSSION',"
                + " now(), now(), ?)";

        execute(insert, author, community, "Без денег", null);

        assertThatThrownBy(() -> execute(insert, author, community, "Ноль", 0L))
                .as("ноль — не «без потолка» (BR-BUDGET-2)")
                .isInstanceOf(java.sql.SQLException.class);
    }

    private UUID insertRow(String sql, Object... params) throws Exception {
        try (Connection connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getObject(1, UUID.class);
            }
        }
    }

    private void execute(String sql, Object... params) throws Exception {
        try (Connection connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            statement.executeUpdate();
        }
    }

    private static void bind(java.sql.PreparedStatement statement, Object... params)
            throws Exception {
        for (int index = 0; index < params.length; index++) {
            statement.setObject(index + 1, params[index]);
        }
    }

    @Test
    @DisplayName("Схема причины окончания задачи (BR-TASK-7)")
    void taskRemembersWhyItEnded() throws Exception {
        assertThat(columnsOf("task"))
                .as("задача помнит, почему закончилась (BR-TASK-7)")
                .contains("end_reason");

        assertThat(checkConstraint("task", "ck_task_end_reason"))
                .as("причины: выполнена, прекращена, срок истёк (BR-TASK-7)")
                .contains("COMPLETED", "TERMINATED", "TERM_EXPIRED");

        assertThat(checkConstraint("task", "ck_task_end_reason_closed"))
                .as("причина есть ровно у законченной задачи (BR-TASK-7)")
                .contains("CLOSED", "end_reason IS NOT NULL");
    }

    @Test
    @DisplayName("Схема подписки, периода и претензии (BR-WORK-3 – BR-WORK-6)")
    void standingSubscriptionSchema() throws Exception {
        assertThat(columnsOf("standing_subscription"))
                .as("подписка хранит работу, члена и момент (BR-WORK-3)")
                .contains("task_id", "member_id", "created_at");
        assertThat(indexDefinition("uk_standing_subscription_task_member"))
                .as("одна подписка человека на работу (BR-WORK-3)")
                .isNotNull()
                .contains("UNIQUE");

        assertThat(columnsOf("standing_period"))
                .as("период хранит сутки, держателя и подтверждение (BR-WORK-4)")
                .contains("task_id", "period_start", "period_end", "holder_id", "confirmed_at");
        assertThat(indexDefinition("uk_standing_period_task_start"))
                .as("один период оплачивается один раз (BR-WORK-4)")
                .isNotNull()
                .contains("UNIQUE");
        assertThat(checkConstraint("standing_period", "ck_standing_period_order"))
                .as("период не может быть пустым (BR-RECOG-2)")
                .contains("period_start < period_end");
        assertThat(checkConstraint("standing_period", "ck_standing_period_day"))
                .as("период — календарные сутки UTC (BR-RECOG-2)")
                .contains("date_trunc");

        assertThat(columnsOf("standing_complaint"))
                .as("претензия хранит работу, жалующегося и разрешение (BR-WORK-6)")
                .contains("task_id", "member_id", "opened_at", "resolved_at");
        assertThat(indexDefinition("uk_standing_complaint_open"))
                .as("открытая претензия у работы одна (BR-WORK-6)")
                .isNotNull()
                .contains("WHERE (resolved_at IS NULL)");

        assertThat(columnsOf("standing_complaint_vote"))
                .as("голос по претензии не переиспользуется от других голосований (BR-VOTE-17)")
                .contains("complaint_id", "member_id", "terminate", "updated_at");
        assertThat(indexDefinition("uk_standing_complaint_vote_member"))
                .as("один голос на человека по претензии (BR-VOTE-17)")
                .isNotNull()
                .contains("UNIQUE");
    }

    @Test
    @DisplayName("Схема оплаты по подписке: период в журнале признания (BR-WORK-4)")
    void standingPaymentIsARecognitionGiftWithPeriod() throws Exception {
        assertThat(columnsOf("recognition_gift"))
                .as("перевод по подписке помнит сутки, за которые он сделан (BR-WORK-4)")
                .contains("period_start");
        assertThat(indexDefinition("uk_recognition_gift_period"))
                .as("один подписчик оплачивает один период один раз (BR-WORK-4)")
                .isNotNull()
                .contains("UNIQUE")
                .contains("WHERE (period_start IS NOT NULL)");
    }

    @Test
    @DisplayName("Цена кандидата у постоянной работы не обязательна (BR-BUDGET-11, BR-BUDGET-12)")
    void candidatePriceIsOptional() throws Exception {
        assertThat(nullableColumnsOf("candidate"))
                .as("у постоянной работы цены кандидата нет (BR-BUDGET-11)")
                .contains("price");
        assertThat(nullableColumnsOf("candidacy"))
                .as("то же для кандидатуры по предложению (BR-BUDGET-11)")
                .contains("price");
        assertThat(checkConstraint("candidate", "ck_candidate_price"))
                .as("цена бывает пустой или нулевой, но не отрицательной (BR-BUDGET-12)")
                .contains("price IS NULL")
                .contains("price >= 0");
        assertThat(checkConstraint("candidacy", "ck_candidacy_price"))
                .as("то же для кандидатуры по предложению (BR-BUDGET-12)")
                .contains("price IS NULL")
                .contains("price >= 0");
    }

    // ---------------------------------------------------------------- формат описания

    @Test
    @DisplayName("Схема оформления: картинки, опросы и их варианты (BR-FORMAT-3, BR-POLL-2)")
    void formatSchemaCarriesImagesAndPolls() throws Exception {
        assertThat(columnsOf("proposal_image"))
                .as("картинка помнит владельца, путь, тип и размер (BR-FORMAT-3)")
                .contains("proposal_id", "uploaded_by", "path", "content_type", "size_bytes");
        assertThat(nullableColumnsOf("proposal_image"))
                .as("до внесения предложения картинка ещё ни к кому не привязана")
                .contains("proposal_id");
        assertThat(checkConstraint("proposal_image", "ck_proposal_image_size_positive"))
                .as("пустой файл не хранится (BR-FORMAT-3)")
                .contains("size_bytes > 0");

        assertThat(columnsOf("proposal_poll"))
                .as("опрос помнит ключ из якоря и вопрос (BR-POLL-2)")
                .contains("proposal_id", "poll_key", "question");
        assertThat(indexDefinition("uk_proposal_poll_key"))
                .as("один якорь указывает на один опрос (BR-POLL-2)")
                .isNotNull()
                .contains("UNIQUE");

        assertThat(columnsOf("proposal_poll_option"))
                .as("вариант помнит опрос, текст и порядок (BR-POLL-2)")
                .contains("poll_id", "label", "sort_order");
        assertThat(indexDefinition("uk_poll_option_sort_order"))
                .as("два варианта на одном месте сделали бы порядок неоднозначным")
                .isNotNull()
                .contains("UNIQUE");
    }

    @Test
    @DisplayName("Схема опроса не даёт второй ответ и вариант чужого опроса (BR-POLL-3)")
    void pollVoteSchemaProtectsOneAnswerAndOwnOption() throws Exception {
        UUID community = insertRow("insert into community (name) values ('Опрос-"
                + UUID.randomUUID() + "') returning id");
        UUID author = insertRow("insert into app_user (login, password_hash, display_name,"
                + " community_id) values ('poll-author-" + UUID.randomUUID() + "', 'hash',"
                + " 'Автор', ?) returning id", community);
        UUID member = insertRow("insert into app_user (login, password_hash, display_name,"
                + " community_id) values ('poll-member-" + UUID.randomUUID() + "', 'hash',"
                + " 'Член', ?) returning id", community);
        UUID proposal = insertRow("insert into proposal (id, author_id, community_id, title,"
                + " description, kind, stage, created_at, voting_opened_at)"
                + " values (gen_random_uuid(), ?, ?, 'Кофе', 'Описание', 'ONE_OFF',"
                + " 'DISCUSSION', now(), now()) returning id", author, community);

        UUID coffee = insertRow("insert into proposal_poll (proposal_id, poll_key, question)"
                + " values (?, 'coffee', 'Какую машину?') returning id", proposal);
        UUID fridge = insertRow("insert into proposal_poll (proposal_id, poll_key, question)"
                + " values (?, 'fridge', 'Нужен холодильник?') returning id", proposal);
        UUID coffeeOption = insertRow("insert into proposal_poll_option (poll_id, label,"
                + " sort_order) values (?, 'Weissgauff', 0) returning id", coffee);
        UUID fridgeOption = insertRow("insert into proposal_poll_option (poll_id, label,"
                + " sort_order) values (?, 'Да', 0) returning id", fridge);

        // Первый ответ сохраняется.
        execute("insert into proposal_poll_vote (poll_id, member_id, option_id)"
                + " values (?, ?, ?)", coffee, member, coffeeOption);

        // Второй ответ того же человека на тот же опрос — отказ базы, а не кода.
        assertThatThrownBy(() -> execute("insert into proposal_poll_vote"
                + " (poll_id, member_id, option_id) values (?, ?, ?)",
                coffee, member, coffeeOption))
                .as("один человек — один ответ (BR-POLL-3)")
                .isInstanceOf(java.sql.SQLException.class);

        // Вариант чужого опроса не принимается составным внешним ключом.
        UUID otherMember = insertRow("insert into app_user (login, password_hash, display_name,"
                + " community_id) values ('poll-other-" + UUID.randomUUID() + "', 'hash',"
                + " 'Другой', ?) returning id", community);
        assertThatThrownBy(() -> execute("insert into proposal_poll_vote"
                + " (poll_id, member_id, option_id) values (?, ?, ?)",
                coffee, otherMember, fridgeOption))
                .as("вариант должен принадлежать тому же опросу (BR-POLL-3)")
                .isInstanceOf(java.sql.SQLException.class);
    }

    private java.util.Set<String> nullableColumnsOf(String table) throws Exception {
        try (Connection connection = dataSource.getConnection();
                var statement = connection.prepareStatement(
                        "select column_name from information_schema.columns"
                                + " where table_schema = 'public' and table_name = ?"
                                + " and is_nullable = 'YES'")) {
            statement.setString(1, table);
            try (ResultSet resultSet = statement.executeQuery()) {
                java.util.Set<String> columns = new java.util.HashSet<>();
                while (resultSet.next()) {
                    columns.add(resultSet.getString(1));
                }
                return columns;
            }
        }
    }

    private java.util.Set<String> columnsOf(String table) throws Exception {
        try (Connection connection = dataSource.getConnection();
                var statement = connection.prepareStatement(
                        "select column_name from information_schema.columns"
                                + " where table_schema = 'public' and table_name = ?")) {
            statement.setString(1, table);
            try (ResultSet resultSet = statement.executeQuery()) {
                java.util.Set<String> columns = new java.util.HashSet<>();
                while (resultSet.next()) {
                    columns.add(resultSet.getString(1));
                }
                assertThat(columns).as("таблица %s должна существовать", table).isNotEmpty();
                return columns;
            }
        }
    }

    private String indexDefinition(String index) throws Exception {
        try (Connection connection = dataSource.getConnection();
                var statement = connection.prepareStatement(
                        "select indexdef from pg_indexes"
                                + " where schemaname = 'public' and indexname = ?")) {
            statement.setString(1, index);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getString(1) : null;
            }
        }
    }

    private String checkConstraint(String table, String constraint) throws Exception {
        try (Connection connection = dataSource.getConnection();
                var statement = connection.prepareStatement(
                        "select pg_get_constraintdef(oid) from pg_constraint"
                                + " where conrelid = ?::regclass and conname = ?")) {
            statement.setString(1, table);
            statement.setString(2, constraint);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next())
                        .as("ограничение %s.%s должно существовать", table, constraint)
                        .isTrue();
                return resultSet.getString(1);
            }
        }
    }
}
