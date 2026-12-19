package studio.sunnyart.messaging;

import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Call inside the transaction of the domain change the message belongs to. */
@Component
public class Outbox {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    Outbox(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void add(UUID id, String aggregateType, UUID aggregateId, String messageType, String destination,
            Map<String, Object> payload, UUID correlationId) {
        jdbc.sql("""
                        INSERT INTO app.outbox_message (id, aggregate_type, aggregate_id, message_type,
                            message_version, destination, payload, correlation_id)
                        VALUES (?, ?, ?, ?, 1, ?, CAST(? AS jsonb), ?)
                        """)
                .params(id, aggregateType, aggregateId, messageType, destination, json.writeValueAsString(payload),
                        correlationId)
                .update();
    }
}
