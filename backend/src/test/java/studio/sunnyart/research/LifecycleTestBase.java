package studio.sunnyart.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import studio.sunnyart.common.Ids;
import studio.sunnyart.messaging.OutboxRelay;
import studio.sunnyart.support.ElasticMqTestContainer;
import studio.sunnyart.support.IntegrationTest;
import studio.sunnyart.support.PostgresTestContainer;

/**
 * The backend side of the lifecycle with a real database and queue. The worker's writes to
 * the research schema are made here as sunny_ai, with the same columns the AI service uses.
 */
abstract class LifecycleTestBase extends IntegrationTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    OutboxRelay relay;
    @Autowired
    ProcessingEventProjector projector;
    @Autowired
    ExecutionWatchdog watchdog;

    @DynamicPropertySource
    static void queue(DynamicPropertyRegistry registry) {
        registry.add("sunny.sqs.endpoint", ElasticMqTestContainer::endpoint);
    }

    /**
     * The database is shared with the other test classes, whose unpublished messages would
     * otherwise fill the relay's batch ahead of the message under test.
     */
    @BeforeEach
    void discardOtherTestsMessages() {
        sql("UPDATE app.outbox_message SET published_at = now() WHERE published_at IS NULL");
    }

    record Run(TestUser user, UUID projectId, UUID id) {
    }

    UUID createProject(TestUser user) throws Exception {
        String body = mvc.perform(post("/api/v1/projects").with(user.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"P\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    Run start() throws Exception {
        TestUser user = newUser();
        return start(user, createProject(user));
    }

    Run start(TestUser user, UUID projectId) throws Exception {
        String body = mvc.perform(post("/api/v1/projects/{id}/research", projectId).with(user.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"What is known?\"}"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return new Run(user, projectId, UUID.fromString(JsonPath.read(body, "$.researchId")));
    }

    String column(Run run, String column) {
        return jdbc.sql("SELECT " + column + "::text FROM app.research_execution WHERE id = ?")
                .param(run.id()).query((rs, row) -> String.valueOf(rs.getString(1))).single();
    }

    void sql(String statement, Object... params) {
        jdbc.sql(statement).params(params).update();
    }

    /** Opens an attempt as a worker would; {@code leaseSeconds} may be negative (expired). */
    void lease(Run run, int attempt, int leaseSeconds, String endState) {
        worker("""
                INSERT INTO research.job_run (id, project_id, subject_type, subject_id, job_type, attempt,
                    worker_id, lease_expires_at, ended_at, end_state)
                VALUES (?, ?, 'EXECUTION', ?, 'EXECUTION', ?, 'test', now() + make_interval(secs => ?),
                    CASE WHEN CAST(? AS text) IS NULL THEN NULL ELSE now() END, ?)
                """, Ids.newId(), run.projectId(), run.id(), attempt, (double) leaseSeconds, endState, endState);
    }

    void event(Run run, int seq, String type, String payload) {
        assertContract("events/payloads/" + type.toLowerCase().replace('_', '-') + ".v1.schema.json", payload);
        worker("""
                INSERT INTO research.processing_event (subject_type, subject_id, project_id, seq, event_type,
                    schema_version, payload, audience, correlation_id)
                VALUES ('EXECUTION', ?, ?, ?, ?, 1, CAST(? AS jsonb), 'USER', ?)
                """, run.id(), run.projectId(), seq, type, payload, Ids.newId());
    }

    void started(Run run, int seq) {
        event(run, seq, "EXECUTION_STARTED", """
                {"startedAt":"%s","deadlineAt":"%s","workflowVersion":"stub-1","resumedFromCheckpoint":false}
                """.formatted(Instant.parse("2026-01-01T10:00:00Z"), Instant.now().plusSeconds(1200)
                .truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
    }

    void completed(Run run, int seq) {
        event(run, seq, "EXECUTION_COMPLETED", """
                {"outcome":"INCOMPLETE","completionReason":"NO_SOURCES","reportId":"%s","reportKind":"NARRATIVE",
                 "totals":{"inputTokens":7,"outputTokens":3,"estimatedCostUsd":0.5,"searchCalls":0,"sourcesCollected":0}}
                """.formatted(Ids.newId()));
    }

    void worker(String statement, Object... params) {
        try (Connection connection = DriverManager.getConnection(PostgresTestContainer.POSTGRES.getJdbcUrl(),
                "sunny_ai", PostgresTestContainer.AI_PASSWORD);
             PreparedStatement prepared = connection.prepareStatement(statement)) {
            for (int i = 0; i < params.length; i++) {
                prepared.setObject(i + 1, params[i]);
            }
            prepared.execute();
        } catch (SQLException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static void assertContract(String schema, String json) {
        SchemaRegistry registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
                builder -> builder
                        .schemaLoader(loader -> loader.fetchRemoteResources())
                        .schemaIdResolvers(resolvers -> resolvers.mapPrefix("https://sunny-art.studio/contracts/",
                                java.nio.file.Path.of("../contracts").toAbsolutePath().normalize().toUri()
                                        .toString())));
        assertThat(registry.getSchema(SchemaLocation.of("https://sunny-art.studio/contracts/" + schema))
                .validate(json, InputFormat.JSON)).isEmpty();
    }
}
