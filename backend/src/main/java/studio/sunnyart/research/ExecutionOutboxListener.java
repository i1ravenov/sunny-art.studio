package studio.sunnyart.research;

import java.util.UUID;
import org.springframework.stereotype.Component;
import studio.sunnyart.messaging.OutboxListener;

@Component
class ExecutionOutboxListener implements OutboxListener {

    private final ExecutionStateMachine stateMachine;

    ExecutionOutboxListener(ExecutionStateMachine stateMachine) {
        this.stateMachine = stateMachine;
    }

    @Override
    public void published(String aggregateType, UUID aggregateId) {
        if ("EXECUTION".equals(aggregateType)) {
            stateMachine.queued(aggregateId);
        }
    }
}
