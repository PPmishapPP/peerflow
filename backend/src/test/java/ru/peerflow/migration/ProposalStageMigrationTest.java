package ru.peerflow.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import ru.peerflow.support.PostgresTestBase;

/**
 * Переход стадий предложения на базе, где уже есть принятые предложения
 * ({@code BR-LIFE-2}, {@code BR-LIFE-4}, {@code BR-TASK-1}).
 *
 * <p>Зачем отдельный класс. {@link FlywayMigrationTest} накатывает миграции на
 * пустую базу: {@code UPDATE proposal SET stage = 'ACCEPTED'} там обновляет ноль
 * строк, поэтому ошибка «новая строка нарушает ограничение-проверку
 * ck_proposal_stage» не воспроизводится. На рабочей базе, где есть хоть одно
 * принятое предложение, V18 падал: прежнее ограничение знало {@code IN_WORK} и
 * {@code CLOSED}, но не {@code ACCEPTED}, и строка отвергалась до того, как
 * ограничение успевали снять.
 *
 * <p>Поэтому здесь миграции доводятся до V17, вставляются строки в старых
 * стадиях и только потом применяется V18.
 *
 * <p>Отдельная схема, а не {@code public}: общая схема занята контекстом Spring,
 * и дописывать в неё чужие строки нельзя. Имена таблиц пишутся с префиксом
 * схемы, а не через {@code Connection.setSchema}: соединения приходят из пула, и
 * смена схемы на одном из них пережила бы {@code close()}, испортив следующие
 * тесты прогона.
 */
@SpringBootTest
class ProposalStageMigrationTest extends PostgresTestBase {

    /** Отдельная схема: миграции пишут в неё, а не в общую {@code public}. */
    private static final String SCHEMA = "stage_migration";

    @Autowired
    private Flyway flyway;

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("V18 переносит принятые предложения в ACCEPTED на непустой базе (BR-LIFE-2)")
    void acceptedProposalsBecomeAcceptedOnNonEmptyDatabase() throws Exception {
        flywayAt(MigrationVersion.fromVersion("17")).migrate();

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute("insert into " + SCHEMA + ".community (name) values ('Маяк')");
            statement.execute("""
                    insert into %s.app_user (login, password_hash, display_name, community_id)
                    select 'anna', 'hash', 'Анна', id from %s.community
                    """.formatted(SCHEMA, SCHEMA));
            assertThat(insertProposal(statement, "В работе", "IN_WORK"))
                    .as("строка в старой стадии действительно вставлена")
                    .isEqualTo(1);
            assertThat(insertProposal(statement, "Закрыто", "CLOSED")).isEqualTo(1);
            assertThat(insertProposal(statement, "Обсуждается", "DISCUSSION")).isEqualTo(1);
            assertThat(insertProposal(statement, "Отклонено", "REJECTED")).isEqualTo(1);
        }

        flywayAt(MigrationVersion.LATEST).migrate();

        try (Connection connection = dataSource.getConnection()) {
            assertThat(stageOf(connection, "В работе"))
                    .as("принятое предложение — архив решения, а не работа (BR-LIFE-2)")
                    .isEqualTo("ACCEPTED");
            assertThat(stageOf(connection, "Закрыто"))
                    .as("закрытая работа — тоже состоявшееся решение (BR-TASK-1)")
                    .isEqualTo("ACCEPTED");
            assertThat(stageOf(connection, "Обсуждается")).isEqualTo("DISCUSSION");
            assertThat(stageOf(connection, "Отклонено")).isEqualTo("REJECTED");

            assertThat(constraintDefinition(connection))
                    .as("ограничение допускает только три стадии предложения")
                    .contains("DISCUSSION", "ACCEPTED", "REJECTED")
                    .doesNotContain("IN_WORK");
        }
    }

    /**
     * Flyway с той же конфигурацией, что у приложения (адрес, логин, пароль),
     * но в отдельной схеме и с ограничением по версию.
     */
    private Flyway flywayAt(MigrationVersion target) {
        return Flyway.configure()
                .configuration(flyway.getConfiguration())
                .schemas(SCHEMA)
                .defaultSchema(SCHEMA)
                .target(target)
                .load();
    }

    private long insertProposal(Statement statement, String title, String stage) throws Exception {
        return statement.executeUpdate("""
                insert into %s.proposal (author_id, community_id, title, description, budget,
                                         stage, voting_opened_at)
                select anna.id, anna.community_id, '%s', 'Описание', 1000, '%s', now()
                from %s.app_user anna where anna.login = 'anna'
                """.formatted(SCHEMA, title, stage, SCHEMA));
    }

    private String stageOf(Connection connection, String title) throws Exception {
        try (var statement = connection.prepareStatement(
                "select stage from " + SCHEMA + ".proposal where title = ?")) {
            statement.setString(1, title);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next())
                        .as("предложение «%s» должно остаться в базе", title)
                        .isTrue();
                return resultSet.getString(1);
            }
        }
    }

    private String constraintDefinition(Connection connection) throws Exception {
        try (var statement = connection.prepareStatement(
                "select pg_get_constraintdef(oid) from pg_constraint"
                        + " where conrelid = ?::regclass and conname = 'ck_proposal_stage'")) {
            statement.setString(1, SCHEMA + ".proposal");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next())
                        .as("ограничение ck_proposal_stage должно существовать")
                        .isTrue();
                return resultSet.getString(1);
            }
        }
    }
}
