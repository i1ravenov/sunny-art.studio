package studio.sunnyart.research;

/** Spec §15.1. Allowed transitions: {@link ExecutionStateMachine}. */
public enum ExecutionStatus {
    PENDING, QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED;

    public boolean terminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }
}
