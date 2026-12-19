package studio.sunnyart.research;

import java.math.BigDecimal;
import org.springframework.stereotype.Component;
import studio.sunnyart.research.ResearchDtos.Limits;

/** System defaults (D-18 i), then user overrides, then the hard caps. */
@Component
class ExecutionConfigFactory {

    private final ResearchProperties properties;

    ExecutionConfigFactory(ResearchProperties properties) {
        this.properties = properties;
    }

    ExecutionConfig create(Limits overrides) {
        Limits o = overrides == null ? new Limits(null, null, null, null, null, null, null) : overrides;
        int duration = Math.min(or(o.maxDurationSeconds(), 1200), properties.maxDurationCapSeconds());
        BigDecimal cost = (o.maxEstimatedCostUsd() == null ? new BigDecimal("2.00") : o.maxEstimatedCostUsd())
                .min(properties.maxEstimatedCostCapUsd());
        return new ExecutionConfig(1, "GENERAL_RESEARCH",
                new ExecutionConfig.Limits(
                        or(o.maxIterations(), 3),
                        or(o.maxQueriesPerIteration(), 10),
                        or(o.maxSourcesPerExecution(), 50),
                        or(o.maxSourcesPerIteration(), 20),
                        duration,
                        cost,
                        o.maxTotalTokens()),
                new ExecutionConfig.ReportReserve(new BigDecimal("0.15"), 180));
    }

    private static int or(Integer value, int fallback) {
        return value == null ? fallback : value;
    }
}
