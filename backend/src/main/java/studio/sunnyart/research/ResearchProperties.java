package studio.sunnyart.research;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings of the execution lifecycle (messaging.md §8.7). */
@ConfigurationProperties("sunny.research")
public record ResearchProperties(
        int maxActivePerUser,
        int maxDurationCapSeconds,
        BigDecimal maxEstimatedCostCapUsd,
        boolean schedulingEnabled,
        Duration relayInterval,
        Duration projectorInterval,
        Duration watchdogInterval,
        Duration queueTimeout,
        Duration deadlineGrace,
        Duration cancelGrace,
        Duration redispatchAfter,
        int maxAttempts) {
}
