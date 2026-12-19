package studio.sunnyart.messaging;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;

/**
 * Copies committed outbox rows to SQS. It may send a message twice (crash after the send,
 * before the commit), so consumers are idempotent. A failed send is retried with backoff.
 */
@Component
public class OutboxRelay {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH = 20;

    private record Message(UUID id, String aggregateType, UUID aggregateId, String type, int version,
            String destination, String payload, UUID correlationId, int attempts) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final SqsClient sqs;
    private final List<OutboxListener> listeners;
    private final Map<String, String> queueUrls = new ConcurrentHashMap<>();

    OutboxRelay(JdbcClient jdbc, TransactionTemplate transaction, SqsClient sqs, List<OutboxListener> listeners) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.sqs = sqs;
        this.listeners = listeners;
    }

    public void publishDue() {
        transaction.executeWithoutResult(status -> {
            for (Message message : due()) {
                if (!publish(message)) {
                    break; // the queue is unavailable; don't try the rest of the batch now
                }
            }
        });
    }

    private List<Message> due() {
        return jdbc.sql("""
                        SELECT id, aggregate_type, aggregate_id, message_type, message_version, destination,
                               payload::text AS payload, correlation_id, attempts
                        FROM app.outbox_message
                        WHERE published_at IS NULL AND next_attempt_at <= now()
                        ORDER BY created_at LIMIT ? FOR UPDATE SKIP LOCKED
                        """)
                .param(BATCH)
                .query((rs, row) -> new Message(rs.getObject("id", UUID.class), rs.getString("aggregate_type"),
                        rs.getObject("aggregate_id", UUID.class), rs.getString("message_type"),
                        rs.getInt("message_version"), rs.getString("destination"), rs.getString("payload"),
                        rs.getObject("correlation_id", UUID.class), rs.getInt("attempts")))
                .list();
    }

    private boolean publish(Message message) {
        try {
            sqs.sendMessage(request -> request
                    .queueUrl(queueUrl(message.destination()))
                    .messageBody(message.payload())
                    .messageAttributes(Map.of(
                            "messageType", attribute(message.type()),
                            "messageVersion", attribute(Integer.toString(message.version())),
                            "correlationId", attribute(message.correlationId().toString()))));
        } catch (RuntimeException ex) {
            queueUrls.remove(message.destination());
            long backoffSeconds = Math.min(60, 1L << Math.min(message.attempts(), 6));
            jdbc.sql("""
                            UPDATE app.outbox_message SET attempts = attempts + 1, last_error = ?,
                                next_attempt_at = now() + make_interval(secs => ?) WHERE id = ?
                            """)
                    .params(ex.getClass().getSimpleName(), (double) backoffSeconds, message.id()).update();
            LOG.warn("Could not send outbox message {} (attempt {}): {}", message.id(), message.attempts() + 1,
                    ex.getClass().getSimpleName());
            return false;
        }
        jdbc.sql("UPDATE app.outbox_message SET published_at = now(), attempts = attempts + 1 WHERE id = ?")
                .param(message.id()).update();
        listeners.forEach(listener -> listener.published(message.aggregateType(), message.aggregateId()));
        return true;
    }

    private String queueUrl(String name) {
        return queueUrls.computeIfAbsent(name, queue -> sqs.getQueueUrl(r -> r.queueName(queue)).queueUrl());
    }

    private static MessageAttributeValue attribute(String value) {
        return MessageAttributeValue.builder().dataType("String").stringValue(value).build();
    }
}
