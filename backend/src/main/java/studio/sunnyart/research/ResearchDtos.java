package studio.sunnyart.research;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ResearchDtos {

    private ResearchDtos() {
    }

    /** Give either {@code question} or {@code questionId}. */
    public record StartResearchRequest(
            @Size(max = 4000) String question,
            UUID questionId,
            UUID parentExecutionId,
            @Valid Limits limits) {
    }

    /** Overrides of the system defaults. Duration and cost are clamped to the hard caps. */
    public record Limits(
            @Min(1) Integer maxIterations,
            @Min(1) Integer maxQueriesPerIteration,
            @Min(1) Integer maxSourcesPerExecution,
            @Min(1) Integer maxSourcesPerIteration,
            @Min(60) Integer maxDurationSeconds,
            @DecimalMin("0.01") BigDecimal maxEstimatedCostUsd,
            @Min(1) Long maxTotalTokens) {
    }

    public record StartResearchResponse(
            @Schema(requiredMode = REQUIRED) UUID researchId,
            @Schema(requiredMode = REQUIRED) UUID questionId,
            @Schema(requiredMode = REQUIRED) ExecutionStatus status) {
    }

    public record QuestionResponse(
            @Schema(requiredMode = REQUIRED) UUID id,
            @Schema(requiredMode = REQUIRED) String text,
            @Schema(requiredMode = REQUIRED) Instant createdAt) {
    }

    /** Status, stage and result of one execution; also the SSE {@code snapshot} event. */
    public record StatusResponse(
            @Schema(requiredMode = REQUIRED) UUID researchId,
            @Schema(requiredMode = REQUIRED) ExecutionStatus status,
            String currentStage,
            String outcome,
            String completionReason,
            String failureCode,
            String failureMessage,
            @Schema(requiredMode = REQUIRED) boolean cancelRequested,
            @Schema(requiredMode = REQUIRED) long version) {
    }

    public record ExecutionResponse(
            @Schema(requiredMode = REQUIRED) UUID researchId,
            @Schema(requiredMode = REQUIRED) UUID projectId,
            @Schema(requiredMode = REQUIRED) UUID questionId,
            @Schema(requiredMode = REQUIRED) String question,
            UUID parentExecutionId,
            @Schema(requiredMode = REQUIRED) StatusResponse state,
            @Schema(requiredMode = REQUIRED) Instant createdAt,
            Instant startedAt,
            Instant finishedAt,
            @Schema(requiredMode = REQUIRED) long inputTokens,
            @Schema(requiredMode = REQUIRED) long outputTokens,
            @Schema(requiredMode = REQUIRED) BigDecimal estimatedCostUsd) {
    }

    /** One USER-audience processing event. Which optional fields are set depends on {@code type}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EventResponse(
            @Schema(requiredMode = REQUIRED) long seq,
            @Schema(requiredMode = REQUIRED) String type,
            @Schema(requiredMode = REQUIRED) Instant occurredAt,
            String stage,
            Integer iterationNo,
            String outcome,
            String completionReason,
            String failureCode,
            String message,
            Boolean resumed) {
    }

    public record EventPage(@Schema(requiredMode = REQUIRED) List<EventResponse> items) {
    }
}
