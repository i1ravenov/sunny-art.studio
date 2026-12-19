package studio.sunnyart.research;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;

/** Snapshot stored with each execution: contracts/config/execution-config.v1. */
record ExecutionConfig(int configSchemaVersion, String domain, Limits limits, ReportReserve reportReserve) {

    record Limits(
            int maxIterations,
            int maxQueriesPerIteration,
            int maxSourcesPerExecution,
            int maxSourcesPerIteration,
            int maxDurationSeconds,
            BigDecimal maxEstimatedCostUsd,
            @JsonInclude(JsonInclude.Include.ALWAYS) Long maxTotalTokens) {
    }

    record ReportReserve(BigDecimal budgetFraction, int seconds) {
    }
}
