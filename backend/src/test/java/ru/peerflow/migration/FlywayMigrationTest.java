package ru.peerflow.migration;

import static org.assertj.core.api.Assertions.assertThat;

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
