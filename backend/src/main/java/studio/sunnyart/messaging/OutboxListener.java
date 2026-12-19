package studio.sunnyart.messaging;

import java.util.UUID;

/** Told, in the relay's transaction, that a message reached the queue. */
public interface OutboxListener {

    void published(String aggregateType, UUID aggregateId);
}
