package studio.sunnyart.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import studio.sunnyart.support.IntegrationTest;
import studio.sunnyart.support.PostgresTestContainer;

/** SEC-05 / ADR-004: database grants enforce one writing service per schema. */
class DatabaseRolesIT extends IntegrationTest {

    @Test
    void backendWritesAppButCannotWriteResearch() throws Exception {
        try (Connection backend = connect("sunny_backend", PostgresTestContainer.BACKEND_PASSWORD)) {
            assertThat(privilege(backend, "sunny_backend", "app.project", "INSERT")).isTrue();
            assertThat(privilege(backend, "sunny_backend", "app.project", "DELETE")).isTrue();
            assertThatThrownBy(() -> execute(backend, "CREATE TABLE research.x (id int)"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> execute(backend, "CREATE TABLE app.x (id int)"))
                    .isInstanceOf(SQLException.class);
        }
    }

    @Test
    void aiServiceCannotReadAppTablesButCanReadFlywayHistory() throws Exception {
        try (Connection ai = connect("sunny_ai", PostgresTestContainer.AI_PASSWORD)) {
            assertThatThrownBy(() -> execute(ai, "SELECT 1 FROM app.project"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
            assertThatThrownBy(() -> execute(ai, "SELECT 1 FROM app.app_user"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
            try (Statement statement = ai.createStatement();
                 ResultSet rs = statement.executeQuery(
                         "SELECT max(version::int) FROM app.flyway_schema_history WHERE success")) {
                rs.next();
                assertThat(rs.getInt(1)).isGreaterThanOrEqualTo(1);
            }
        }
    }

    @Test
    void aiServiceReadsOnlyTheWorkerViewAndOwnsTheCheckpointSchema() throws Exception {
        try (Connection ai = connect("sunny_ai", PostgresTestContainer.AI_PASSWORD);
             Connection backend = connect("sunny_backend", PostgresTestContainer.BACKEND_PASSWORD)) {
            execute(ai, "SELECT * FROM app.worker_execution_v");
            for (String sql : new String[] {"SELECT 1 FROM app.research_execution",
                    "SELECT 1 FROM app.outbox_message", "SELECT 1 FROM app.research_question"}) {
                assertThatThrownBy(() -> execute(ai, sql))
                        .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
            }
            assertThatThrownBy(() -> execute(backend, "INSERT INTO research.job_run DEFAULT VALUES"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
            assertThatThrownBy(() -> execute(backend, "CREATE TABLE langgraph.x (id int)"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
            execute(ai, "CREATE TABLE IF NOT EXISTS langgraph.probe (id int)");
            execute(ai, "DROP TABLE langgraph.probe");
        }
    }

    /**
     * ADR-004 rule 6: deleting a project cascades into research rows, although sunny_backend
     * has no DELETE grant on research tables (referential actions run as the table owner).
     */
    @Test
    void projectDeletionCascadesIntoResearchWithoutABackendDeleteGrant() throws Exception {
        String table = "research.cascade_probe_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection migrator = connect("sunny_migrator", PostgresTestContainer.MIGRATOR_PASSWORD)) {
            execute(migrator, "CREATE TABLE " + table
                    + " (id uuid PRIMARY KEY, project_id uuid NOT NULL REFERENCES app.project (id) ON DELETE CASCADE)");
        }
        try {
            TestUser owner = newUser();
            UUID projectId = UUID.randomUUID();
            try (Connection backend = connect("sunny_backend", PostgresTestContainer.BACKEND_PASSWORD);
                 Connection ai = connect("sunny_ai", PostgresTestContainer.AI_PASSWORD)) {
                execute(backend, "INSERT INTO app.project (id, owner_id, title, created_at, updated_at) VALUES ('"
                        + projectId + "', '" + owner.id() + "', 'P', now(), now())");
                execute(ai, "INSERT INTO " + table + " VALUES ('" + UUID.randomUUID() + "', '" + projectId + "')");

                assertThat(privilege(backend, "sunny_backend", table, "SELECT")).isTrue();
                assertThat(privilege(backend, "sunny_backend", table, "DELETE")).isFalse();
                assertThat(privilege(backend, "sunny_backend", table, "INSERT")).isFalse();
                assertThatThrownBy(() -> execute(backend, "DELETE FROM " + table))
                        .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");

                execute(backend, "DELETE FROM app.project WHERE id = '" + projectId + "'");
                try (Statement statement = backend.createStatement();
                     ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + table)) {
                    rs.next();
                    assertThat(rs.getInt(1)).isZero();
                }
            }
        } finally {
            try (Connection migrator = connect("sunny_migrator", PostgresTestContainer.MIGRATOR_PASSWORD)) {
                execute(migrator, "DROP TABLE " + table);
            }
        }
    }

    private static Connection connect(String user, String password) throws SQLException {
        return DriverManager.getConnection(PostgresTestContainer.POSTGRES.getJdbcUrl(), user, password);
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static boolean privilege(Connection connection, String role, String table, String privilege)
            throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT has_table_privilege('" + role + "', '" + table + "', '" + privilege + "')")) {
            rs.next();
            return rs.getBoolean(1);
        }
    }
}
