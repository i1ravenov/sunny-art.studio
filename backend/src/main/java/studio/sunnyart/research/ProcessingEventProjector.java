package studio.sunnyart.research;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import studio.sunnyart.research.EventRepository.ProcessingEvent;
import tools.jackson.databind.JsonNode;

/** Applies the worker's events to the execution row (messaging.md §8.8). */
@Component
class ProcessingEventProjector {

    private static final Logger LOG = LoggerFactory.getLogger(ProcessingEventProjector.class);

    private final ExecutionRepository executions;
    private final EventRepository events;
    private final ExecutionStateMachine stateMachine;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;

    ProcessingEventProjector(ExecutionRepository executions, EventRepository events,
            ExecutionStateMachine stateMachine, JdbcClient jdbc, TransactionTemplate transaction) {
        this.executions = executions;
        this.events = events;
        this.stateMachine = stateMachine;
        this.jdbc = jdbc;
        this.transaction = transaction;
    }

    void projectPending() {
        for (UUID id : events.executionsWithNewEvents()) {
            try {
                transaction.executeWithoutResult(status -> project(id));
            } catch (RuntimeException ex) {
                LOG.error("Could not apply events of execution {}", id, ex);
            }
        }
    }

    private void project(UUID id) {
        executions.lockForBackground(id).ifPresent(execution -> {
            long last = execution.lastEventSeq();
            for (ProcessingEvent event : events.after(id, last, false, 500)) {
                apply(id, event);
                last = event.seq();
            }
            jdbc.sql("UPDATE app.research_execution SET last_event_seq = ? WHERE id = ?")
                    .params(last, id).update();
        });
    }

    private void apply(UUID id, ProcessingEvent event) {
        JsonNode payload = event.payload();
        switch (event.type()) {
            case "EXECUTION_STARTED" -> stateMachine.running(id, Instant.parse(event.text("startedAt")),
                    Instant.parse(event.text("deadlineAt")), event.text("workflowVersion"));
            case "STAGE_CHANGED" -> stateMachine.stage(id, event.text("stage"));
            case "USAGE_UPDATED" -> totals(id, payload.get("totals"));
            case "EXECUTION_COMPLETED" -> {
                totals(id, payload.get("totals"));
                stateMachine.completed(id, event.text("outcome"), event.text("completionReason"));
            }
            case "EXECUTION_FAILED" -> {
                totals(id, payload.get("totals"));
                stateMachine.failed(id, event.text("failureCode"), event.text("message"));
            }
            case "EXECUTION_CANCELLED" -> {
                totals(id, payload.get("totals"));
                stateMachine.cancelled(id);
            }
            default -> { // progress only
            }
        }
    }

    private void totals(UUID id, JsonNode totals) {
        if (totals == null || totals.isNull()) {
            return;
        }
        stateMachine.totals(id, totals.get("inputTokens").asLong(), totals.get("outputTokens").asLong(),
                new BigDecimal(totals.get("estimatedCostUsd").asString()),
                totals.get("searchCalls").asInt(), totals.get("sourcesCollected").asInt());
    }
}
