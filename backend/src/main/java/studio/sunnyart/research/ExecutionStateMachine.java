package studio.sunnyart.research;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The transition table of messaging.md §8.3. Every change is a conditional update, so
 * applying it twice, or too late, changes nothing. An invalid transition is logged and
 * ignored, never thrown into the projector loop.
 */
@Component
class ExecutionStateMachine {

    private static final Logger LOG = LoggerFactory.getLogger(ExecutionStateMachine.class);

    static final Map<ExecutionStatus, Set<ExecutionStatus>> SOURCES = Map.of(
            ExecutionStatus.PENDING, EnumSet.noneOf(ExecutionStatus.class),
            ExecutionStatus.QUEUED, EnumSet.of(ExecutionStatus.PENDING),
            // RUNNING -> RUNNING: a new attempt after a lost or released one.
            ExecutionStatus.RUNNING,
            EnumSet.of(ExecutionStatus.PENDING, ExecutionStatus.QUEUED, ExecutionStatus.RUNNING),
            ExecutionStatus.COMPLETED, EnumSet.of(ExecutionStatus.RUNNING),
            ExecutionStatus.FAILED,
            EnumSet.of(ExecutionStatus.PENDING, ExecutionStatus.QUEUED, ExecutionStatus.RUNNING),
            ExecutionStatus.CANCELLED,
            EnumSet.of(ExecutionStatus.PENDING, ExecutionStatus.QUEUED, ExecutionStatus.RUNNING));

    private final JdbcClient jdbc;

    ExecutionStateMachine(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void queued(UUID id) {
        // Never overwrites a faster RUNNING (messaging.md §8.5 rule 7).
        apply(id, ExecutionStatus.QUEUED, "queued_at = now()", Map.of());
    }

    void running(UUID id, Instant startedAt, Instant deadlineAt, String workflowVersion) {
        apply(id, ExecutionStatus.RUNNING, """
                started_at = coalesce(started_at, :startedAt), deadline_at = coalesce(deadline_at, :deadlineAt),
                workflow_version = :workflow""",
                Map.of("startedAt", Timestamp.from(startedAt), "deadlineAt", Timestamp.from(deadlineAt),
                        "workflow", workflowVersion));
    }

    void completed(UUID id, String outcome, String completionReason) {
        apply(id, ExecutionStatus.COMPLETED,
                "outcome = :outcome, completion_reason = :reason, finished_at = now()",
                Map.of("outcome", outcome, "reason", completionReason));
    }

    void failed(UUID id, String failureCode, String safeMessage) {
        apply(id, ExecutionStatus.FAILED,
                "failure_code = :code, failure_message = :message, finished_at = now()",
                Map.of("code", failureCode, "message", safeMessage));
    }

    void cancelled(UUID id) {
        apply(id, ExecutionStatus.CANCELLED,
                "finished_at = now(), cancel_requested_at = coalesce(cancel_requested_at, now())", Map.of());
    }

    void stage(UUID id, String stage) {
        jdbc.sql("""
                        UPDATE app.research_execution SET current_stage = :stage, version = version + 1
                        WHERE id = :id AND status = 'RUNNING' AND current_stage IS DISTINCT FROM :stage
                        """)
                .param("id", id).param("stage", stage).update();
    }

    void totals(UUID id, long inputTokens, long outputTokens, BigDecimal cost, int searches, int sources) {
        jdbc.sql("""
                        UPDATE app.research_execution SET input_tokens = ?, output_tokens = ?,
                            estimated_cost_usd = ?, search_calls = ?, sources_collected = ?, version = version + 1
                        WHERE id = ?
                        """)
                .params(inputTokens, outputTokens, cost, searches, sources, id).update();
    }

    private void apply(UUID id, ExecutionStatus target, String assignments, Map<String, Object> values) {
        int changed = jdbc.sql("UPDATE app.research_execution SET status = :target, version = version + 1, "
                        + assignments + " WHERE id = :id AND status IN (:sources)")
                .params(values)
                .param("target", target.name())
                .param("id", id)
                .param("sources", SOURCES.get(target).stream().map(Enum::name).toList())
                .update();
        if (changed == 0 && target != ExecutionStatus.QUEUED) {
            LOG.info("Ignored transition of execution {} to {}", id, target);
        }
    }
}
