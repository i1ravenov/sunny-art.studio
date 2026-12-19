package studio.sunnyart.research;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One row of {@code app.research_execution} with its question text. */
record Execution(
        UUID id,
        UUID projectId,
        UUID questionId,
        String question,
        UUID ownerId,
        UUID parentExecutionId,
        ExecutionStatus status,
        String currentStage,
        String outcome,
        String completionReason,
        String failureCode,
        String failureMessage,
        UUID correlationId,
        Instant cancelRequestedAt,
        int dispatchCount,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt,
        long inputTokens,
        long outputTokens,
        BigDecimal estimatedCostUsd,
        long lastEventSeq,
        long version) {

    ResearchDtos.StatusResponse toStatus() {
        return new ResearchDtos.StatusResponse(id, status, currentStage, outcome, completionReason,
                failureCode, failureMessage, cancelRequestedAt != null, version);
    }

    ResearchDtos.ExecutionResponse toResponse() {
        return new ResearchDtos.ExecutionResponse(id, projectId, questionId, question, parentExecutionId,
                toStatus(), createdAt, startedAt, finishedAt, inputTokens, outputTokens, estimatedCostUsd);
    }
}
