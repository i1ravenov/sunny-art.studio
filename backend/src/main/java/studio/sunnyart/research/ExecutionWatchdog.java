package studio.sunnyart.research;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The only recovery mechanism (ADR-002). All times are compared with the database clock.
 * A run whose latest attempt ended FINISHED is left alone: its final event is waiting
 * for the projector.
 */
@Component
class ExecutionWatchdog {

    private static final Logger LOG = LoggerFactory.getLogger(ExecutionWatchdog.class);

    private static final String NOT_FINISHED = """
             AND coalesce((SELECT r.end_state FROM research.job_run r WHERE r.subject_id = e.id
                           ORDER BY r.attempt DESC LIMIT 1), '') <> 'FINISHED'
            """;

    private record LostRun(int attempt, boolean redispatchDue) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final ExecutionRepository executions;
    private final ExecutionStateMachine stateMachine;
    private final ResearchDispatcher dispatcher;
    private final ResearchProperties properties;

    ExecutionWatchdog(JdbcClient jdbc, TransactionTemplate transaction, ExecutionRepository executions,
            ExecutionStateMachine stateMachine, ResearchDispatcher dispatcher, ResearchProperties properties) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.executions = executions;
        this.stateMachine = stateMachine;
        this.dispatcher = dispatcher;
        this.properties = properties;
    }

    void run() {
        List<UUID> stuck = candidates("""
                e.status = 'PENDING' AND e.created_at < now() - make_interval(secs => ?)
                """, properties.queueTimeout());
        if (!stuck.isEmpty()) {
            LOG.warn("{} executions are still PENDING; is the outbox relay or the queue down?", stuck.size());
        }

        String queueTimedOut = """
                e.status = 'QUEUED' AND e.queued_at < now() - make_interval(secs => ?)
                AND NOT EXISTS (SELECT 1 FROM research.job_run r WHERE r.subject_id = e.id)
                """;
        forEach(queueTimedOut, properties.queueTimeout(), execution -> stateMachine.failed(execution.id(),
                "QUEUE_TIMEOUT", "No worker picked up this research in time. Start it again."));

        String cancelOverdue = "e.status IN ('PENDING', 'QUEUED', 'RUNNING') "
                + "AND e.cancel_requested_at < now() - make_interval(secs => ?)" + NOT_FINISHED;
        forEach(cancelOverdue, properties.cancelGrace(), execution -> stateMachine.cancelled(execution.id()));

        String deadlinePassed = "e.status = 'RUNNING' AND e.deadline_at < now() - make_interval(secs => ?)"
                + NOT_FINISHED;
        forEach(deadlinePassed, properties.deadlineGrace(), execution -> stateMachine.failed(execution.id(),
                "TIMEOUT", "The research did not finish within its time limit."));

        recoverLostRuns();
    }

    private void recoverLostRuns() {
        List<UUID> ids = jdbc.sql("""
                        SELECT e.id FROM app.research_execution e
                        WHERE e.status = 'RUNNING' AND e.cancel_requested_at IS NULL
                        """)
                .query(UUID.class).list();
        for (UUID id : ids) {
            transaction.executeWithoutResult(status -> executions.lockForBackground(id)
                    .filter(e -> e.status() == ExecutionStatus.RUNNING && e.cancelRequestedAt() == null)
                    .ifPresent(this::recover));
        }
    }

    private void recover(Execution execution) {
        LostRun lost = jdbc.sql("""
                        SELECT r.attempt,
                               (e.redispatched_attempt < r.attempt
                                OR e.last_dispatched_at < now() - make_interval(secs => ?))
                               AND NOT EXISTS (SELECT 1 FROM app.outbox_message o
                                               WHERE o.aggregate_id = e.id AND o.published_at IS NULL) AS due
                        FROM app.research_execution e
                        JOIN LATERAL (SELECT * FROM research.job_run WHERE subject_id = e.id
                                      ORDER BY attempt DESC LIMIT 1) r ON true
                        WHERE e.id = ? AND ((r.ended_at IS NULL AND r.lease_expires_at < now())
                                            OR r.end_state IN ('RELEASED', 'LOST'))
                        """)
                .params(seconds(properties.redispatchAfter()), execution.id())
                .query((rs, row) -> new LostRun(rs.getInt("attempt"), rs.getBoolean("due")))
                .optional().orElse(null);
        if (lost == null) {
            return;
        }
        if (lost.attempt() >= properties.maxAttempts()) {
            stateMachine.failed(execution.id(), "WORKER_LOST",
                    "The research was interrupted too many times and was stopped.");
        } else if (lost.redispatchDue()) {
            int dispatchNo = execution.dispatchCount() + 1;
            dispatcher.dispatch(execution.id(), execution.projectId(), execution.ownerId(),
                    execution.correlationId(), dispatchNo);
            jdbc.sql("""
                            UPDATE app.research_execution
                            SET dispatch_count = ?, redispatched_attempt = ?, last_dispatched_at = now()
                            WHERE id = ?
                            """)
                    .params(dispatchNo, lost.attempt(), execution.id()).update();
            LOG.info("Re-dispatched execution {} after attempt {}", execution.id(), lost.attempt());
        }
    }

    private List<UUID> candidates(String condition, Duration age) {
        return jdbc.sql("SELECT e.id FROM app.research_execution e WHERE " + condition)
                .param(seconds(age)).query(UUID.class).list();
    }

    /** Re-checks the condition under the row lock before acting. */
    private void forEach(String condition, Duration age, Consumer<Execution> action) {
        for (UUID id : candidates(condition, age)) {
            transaction.executeWithoutResult(status -> executions.lockForBackground(id).ifPresent(execution -> {
                boolean stillTrue = jdbc.sql("SELECT count(*) FROM app.research_execution e WHERE e.id = ? AND "
                                + condition)
                        .params(id, seconds(age)).query(Integer.class).single() > 0;
                if (stillTrue) {
                    action.accept(execution);
                }
            }));
        }
    }

    private static double seconds(Duration duration) {
        return duration.toMillis() / 1000.0;
    }
}
