package studio.sunnyart.research;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Explicit SQL: the lifecycle relies on conditional updates and row locks. Lookups for
 * requests are keyed by owner (SEC-02); the unscoped ones serve background tasks only.
 */
@Repository
class ExecutionRepository {

    private static final String SELECT = """
            SELECT e.*, q.text AS question_text
            FROM app.research_execution e
            JOIN app.research_question q ON q.id = e.question_id
            """;

    private final JdbcClient jdbc;

    ExecutionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Execution> findOwned(UUID ownerId, UUID id) {
        return jdbc.sql(SELECT + " WHERE e.id = ? AND e.owner_id = ?")
                .params(id, ownerId).query(ExecutionRepository::map).optional();
    }

    Optional<Execution> lockOwned(UUID ownerId, UUID id) {
        return jdbc.sql(SELECT + " WHERE e.id = ? AND e.owner_id = ? FOR UPDATE OF e")
                .params(id, ownerId).query(ExecutionRepository::map).optional();
    }

    /** Skips a row another instance is working on. */
    Optional<Execution> lockForBackground(UUID id) {
        return jdbc.sql(SELECT + " WHERE e.id = ? FOR UPDATE OF e SKIP LOCKED")
                .param(id).query(ExecutionRepository::map).optional();
    }

    List<Execution> listOwned(UUID ownerId, UUID projectId, int size, int offset) {
        return jdbc.sql(SELECT + """
                        WHERE e.project_id = ? AND e.owner_id = ?
                        ORDER BY e.created_at DESC, e.id DESC LIMIT ? OFFSET ?
                        """)
                .params(projectId, ownerId, size, offset).query(ExecutionRepository::map).list();
    }

    long countOwned(UUID ownerId, UUID projectId) {
        return jdbc.sql("SELECT count(*) FROM app.research_execution WHERE project_id = ? AND owner_id = ?")
                .params(projectId, ownerId).query(Long.class).single();
    }

    /** Serializes concurrent starts of one user, so the limit can't be passed by racing. */
    int lockUserAndCountActive(UUID ownerId) {
        jdbc.sql("SELECT id FROM app.app_user WHERE id = ? FOR UPDATE").param(ownerId).query(UUID.class).single();
        return jdbc.sql("""
                        SELECT count(*) FROM app.research_execution
                        WHERE owner_id = ? AND status IN ('PENDING', 'QUEUED', 'RUNNING')
                        """)
                .param(ownerId).query(Integer.class).single();
    }

    boolean existsInProject(UUID id, UUID projectId) {
        return jdbc.sql("SELECT count(*) FROM app.research_execution WHERE id = ? AND project_id = ?")
                .params(id, projectId).query(Integer.class).single() > 0;
    }

    void insert(UUID id, UUID projectId, UUID questionId, UUID ownerId, String configJson,
            UUID parentExecutionId, UUID correlationId) {
        jdbc.sql("""
                        INSERT INTO app.research_execution (id, project_id, question_id, owner_id, domain, status,
                            config, config_schema_version, parent_execution_id, correlation_id)
                        VALUES (:id, :project, :question, :owner, 'GENERAL_RESEARCH', 'PENDING',
                            CAST(:config AS jsonb), 1, :parent, :correlation)
                        """)
                .param("id", id).param("project", projectId).param("question", questionId).param("owner", ownerId)
                .param("config", configJson).param("parent", parentExecutionId).param("correlation", correlationId)
                .update();
    }

    boolean hasOpenRun(UUID id) {
        return jdbc.sql("SELECT count(*) FROM research.job_run WHERE subject_id = ? AND ended_at IS NULL")
                .param(id).query(Integer.class).single() > 0;
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Execution map(ResultSet rs, int row) throws SQLException {
        return new Execution(
                rs.getObject("id", UUID.class),
                rs.getObject("project_id", UUID.class),
                rs.getObject("question_id", UUID.class),
                rs.getString("question_text"),
                rs.getObject("owner_id", UUID.class),
                rs.getObject("parent_execution_id", UUID.class),
                ExecutionStatus.valueOf(rs.getString("status")),
                rs.getString("current_stage"),
                rs.getString("outcome"),
                rs.getString("completion_reason"),
                rs.getString("failure_code"),
                rs.getString("failure_message"),
                rs.getObject("correlation_id", UUID.class),
                instant(rs, "cancel_requested_at"),
                rs.getInt("dispatch_count"),
                instant(rs, "created_at"),
                instant(rs, "started_at"),
                instant(rs, "finished_at"),
                rs.getLong("input_tokens"),
                rs.getLong("output_tokens"),
                rs.getBigDecimal("estimated_cost_usd"),
                rs.getLong("last_event_seq"),
                rs.getLong("version"));
    }
}
