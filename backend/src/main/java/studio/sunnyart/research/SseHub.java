package studio.sunnyart.research;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import studio.sunnyart.common.LimitExceededException;
import studio.sunnyart.research.EventRepository.ProcessingEvent;

/**
 * Live progress from the database, so any backend instance can serve any execution. Each
 * subscriber has its own virtual thread: a slow client delays only itself. A {@code
 * snapshot} is sent on connect and whenever the execution row changes, which covers the
 * transitions the backend makes itself (messaging.md §8.8).
 */
@Component
class SseHub {

    private static final Logger LOG = LoggerFactory.getLogger(SseHub.class);
    private static final Duration POLL = Duration.ofSeconds(1);
    private static final Duration HEARTBEAT = Duration.ofSeconds(15);
    private static final Duration MAX_STREAM = Duration.ofMinutes(30); // the client reconnects
    private static final int MAX_STREAMS_PER_USER = 20;

    private final ExecutionRepository executions;
    private final EventRepository events;
    private final Map<UUID, Integer> streams = new ConcurrentHashMap<>();

    SseHub(ExecutionRepository executions, EventRepository events) {
        this.executions = executions;
        this.events = events;
    }

    SseEmitter subscribe(UUID ownerId, UUID executionId, long lastEventId) {
        if (streams.merge(ownerId, 1, Integer::sum) > MAX_STREAMS_PER_USER) {
            release(ownerId);
            throw new LimitExceededException("Too many open progress streams.");
        }
        SseEmitter emitter = new SseEmitter(MAX_STREAM.toMillis());
        AtomicBoolean closed = new AtomicBoolean();
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> closed.set(true));
        emitter.onError(error -> closed.set(true));
        Thread.ofVirtual().name("sse-" + executionId).start(() -> {
            try {
                stream(emitter, closed, ownerId, executionId, lastEventId);
            } finally {
                release(ownerId);
            }
        });
        return emitter;
    }

    private void release(UUID ownerId) {
        streams.computeIfPresent(ownerId, (id, count) -> count > 1 ? count - 1 : null);
    }

    private void stream(SseEmitter emitter, AtomicBoolean closed, UUID ownerId, UUID id, long lastEventId) {
        long lastSeq = lastEventId;
        long version = -1;
        long sinceSend = 0;
        try {
            while (!closed.get()) {
                // Read the row before the events: a terminal row then implies all events are readable.
                Execution execution = executions.findOwned(ownerId, id).orElse(null);
                if (execution == null) {
                    break;
                }
                boolean sent = false;
                if (version == -1) {
                    version = sendSnapshot(emitter, execution);
                    sent = true;
                }
                for (ProcessingEvent event : events.after(id, lastSeq, true, 500)) {
                    emitter.send(SseEmitter.event().id(Long.toString(event.seq())).name(event.type())
                            .data(event.toPublic()));
                    lastSeq = event.seq();
                    sent = true;
                }
                if (execution.version() != version) {
                    version = sendSnapshot(emitter, execution);
                    sent = true;
                }
                if (execution.status().terminal()) {
                    break;
                }
                sinceSend = sent ? 0 : sinceSend + POLL.toMillis();
                if (sinceSend >= HEARTBEAT.toMillis()) {
                    emitter.send(SseEmitter.event().comment("heartbeat"));
                    sinceSend = 0;
                }
                Thread.sleep(POLL);
            }
            emitter.complete();
        } catch (IOException | IllegalStateException ex) {
            LOG.debug("Progress stream of {} closed by the client", id);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException ex) {
            LOG.warn("Progress stream of {} failed", id, ex);
            emitter.completeWithError(ex);
        }
    }

    private long sendSnapshot(SseEmitter emitter, Execution execution) throws IOException {
        emitter.send(SseEmitter.event().name("snapshot").data(execution.toStatus()));
        return execution.version();
    }
}
