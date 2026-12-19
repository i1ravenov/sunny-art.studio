package studio.sunnyart.research;

import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import studio.sunnyart.messaging.OutboxRelay;

/**
 * The background loops: outbox relay, event projector and watchdog. Each has its own
 * scheduler thread available, so an unreachable queue does not stall the other two.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ResearchProperties.class)
class ResearchSchedulingConfig {

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = "sunny.research.scheduling-enabled", havingValue = "true")
    static class Loops implements SchedulingConfigurer {

        private final OutboxRelay relay;
        private final ProcessingEventProjector projector;
        private final ExecutionWatchdog watchdog;
        private final ResearchProperties properties;

        Loops(OutboxRelay relay, ProcessingEventProjector projector, ExecutionWatchdog watchdog,
                ResearchProperties properties) {
            this.relay = relay;
            this.projector = projector;
            this.watchdog = watchdog;
            this.properties = properties;
        }

        @Override
        public void configureTasks(ScheduledTaskRegistrar registrar) {
            ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
            scheduler.setPoolSize(3);
            scheduler.setThreadNamePrefix("lifecycle-");
            scheduler.initialize();
            registrar.setTaskScheduler(scheduler);
            add(registrar, relay::publishDue, properties.relayInterval());
            add(registrar, projector::projectPending, properties.projectorInterval());
            add(registrar, watchdog::run, properties.watchdogInterval());
        }

        private static void add(ScheduledTaskRegistrar registrar, Runnable task, Duration delay) {
            registrar.addFixedDelayTask(task, delay);
        }
    }
}
