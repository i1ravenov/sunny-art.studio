package studio.sunnyart.research;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import studio.sunnyart.research.ResearchDtos.EventResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads {@code research.processing_event}, written by the AI service. */
@Repository
class EventRepository {

    record ProcessingEvent(long seq, String type, String audience, java.time.Instant createdAt, JsonNode payload) {

        /** Only these fields ever reach the browser; the internal schema is never exposed. */
        EventResponse toPublic() {
            return new EventResponse(seq, type, createdAt, text("stage"),
                    payload.hasNonNull("iterationNo") ? payload.get("iterationNo").asInt() : null,
                    text("outcome"), text("completionReason"), text("failureCode"), text("message"),
                    payload.hasNonNull("resumedFromCheckpoint")
                            ? payload.get("resumedFromCheckpoint").asBoolean() : null);
        }

        String text(String field) {
            return payload.hasNonNull(field) ? payload.get(field).asString() : null;
        }
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;

    EventRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    List<ProcessingEvent> after(UUID subjectId, long seq, boolean userOnly, int limit) {
        return jdbc.sql("""
                        SELECT seq, event_type, audience, created_at, payload::text AS payload
                        FROM research.processing_event
                        WHERE subject_id = ? AND seq > ? AND (audience = 'USER' OR NOT ?)
                        ORDER BY seq LIMIT ?
                        """)
                .params(subjectId, seq, userOnly, limit)
                .query((rs, row) -> new ProcessingEvent(rs.getLong("seq"), rs.getString("event_type"),
                        rs.getString("audience"), rs.getTimestamp("created_at").toInstant(),
                        json.readTree(rs.getString("payload"))))
                .list();
    }

    /** Active executions with events the projector has not applied yet. */
    List<UUID> executionsWithNewEvents() {
        return jdbc.sql("""
                        SELECT e.id FROM app.research_execution e
                        WHERE e.status IN ('PENDING', 'QUEUED', 'RUNNING') AND EXISTS (
                            SELECT 1 FROM research.processing_event p
                            WHERE p.subject_id = e.id AND p.seq > e.last_event_seq)
                        """)
                .query(UUID.class).list();
    }
}
