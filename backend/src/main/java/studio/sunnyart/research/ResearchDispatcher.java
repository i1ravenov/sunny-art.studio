package studio.sunnyart.research;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import studio.sunnyart.common.Ids;
import studio.sunnyart.messaging.Outbox;
import studio.sunnyart.messaging.SqsProperties;

/** Writes a {@code research.execution.requested} v1 message into the outbox. */
@Component
class ResearchDispatcher {

    static final String MESSAGE_TYPE = "research.execution.requested";

    private final Outbox outbox;
    private final SqsProperties sqs;
    private final Clock clock;

    ResearchDispatcher(Outbox outbox, SqsProperties sqs, Clock clock) {
        this.outbox = outbox;
        this.sqs = sqs;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void dispatch(UUID executionId, UUID projectId, UUID ownerId, UUID correlationId, int dispatchNo) {
        UUID messageId = Ids.newId();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("messageId", messageId);
        payload.put("messageType", MESSAGE_TYPE);
        payload.put("messageVersion", 1);
        payload.put("correlationId", correlationId);
        payload.put("occurredAt", clock.instant().truncatedTo(ChronoUnit.MILLIS).toString());
        payload.put("projectId", projectId);
        payload.put("ownerId", ownerId);
        payload.put("executionId", executionId);
        payload.put("dispatchNo", dispatchNo);
        outbox.add(messageId, "EXECUTION", executionId, MESSAGE_TYPE, sqs.researchQueue(), payload, correlationId);
    }
}
