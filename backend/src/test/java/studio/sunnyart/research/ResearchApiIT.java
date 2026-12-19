package studio.sunnyart.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class ResearchApiIT extends LifecycleTestBase {

    @Test
    void startStoresAPendingRunWithAClampedConfigAndAContractConformingMessage() throws Exception {
        TestUser alice = newUser();
        UUID project = createProject(alice);

        mvc.perform(post("/api/v1/projects/{id}/research", project).with(alice.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"question":" Q? ","limits":{"maxDurationSeconds":99999,"maxEstimatedCostUsd":500}}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));

        UUID id = jdbc.sql("SELECT id FROM app.research_execution WHERE project_id = ?").param(project)
                .query(UUID.class).single();
        Run run = new Run(alice, project, id);
        String config = column(run, "config");
        assertContract("config/execution-config.v1.schema.json", config);
        assertThat(config).contains("\"maxDurationSeconds\": 3600").contains("\"maxEstimatedCostUsd\": 10.0")
                .contains("\"maxTotalTokens\": null");
        String message = jdbc.sql("SELECT payload::text FROM app.outbox_message WHERE aggregate_id = ?")
                .param(id).query(String.class).single();
        assertContract("messages/research-execution-requested.v1.schema.json", message);

        mvc.perform(get("/api/v1/projects/{id}/questions", project).with(alice.auth()))
                .andExpect(jsonPath("$.items[0].text").value("Q?"));
        mvc.perform(get("/api/v1/projects/{id}/research", project).with(alice.auth()))
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].question").value("Q?"));
        mvc.perform(get("/api/v1/research/{id}/status", id).with(alice.auth()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.cancelRequested").value(false));
    }

    @Test
    void rejectsBadRequestsAndLimitsRunsPerUser() throws Exception {
        TestUser alice = newUser();
        UUID project = createProject(alice);
        for (String body : new String[] {"{}", "{\"question\":\"  \"}",
                "{\"question\":\"q\",\"questionId\":\"" + UUID.randomUUID() + "\"}",
                "{\"question\":\"q\",\"limits\":{\"maxIterations\":0}}"}) {
            mvc.perform(post("/api/v1/projects/{id}/research", project).with(alice.auth()).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        start(alice, project);
        start(alice, project);
        mvc.perform(post("/api/v1/projects/{id}/research", project).with(alice.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"third\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void anotherUserGets404Everywhere() throws Exception {
        Run run = start();
        TestUser bob = newUser();
        UUID bobsProject = createProject(bob);
        for (String path : new String[] {"", "/status"}) {
            mvc.perform(get("/api/v1/research/{id}" + path, run.id()).with(bob.auth()))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/v1/research/{id}/events", run.id()).accept(MediaType.APPLICATION_JSON)
                .with(bob.auth())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/research/{id}/events", run.id()).accept(MediaType.TEXT_EVENT_STREAM)
                .with(bob.auth())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/research/{id}/cancel", run.id()).with(bob.auth()).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects/{id}/research", run.projectId()).with(bob.auth()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/projects/{id}/research", run.projectId()).with(bob.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q\"}"))
                .andExpect(status().isNotFound());
        // a parent run of someone else's project cannot be referenced
        mvc.perform(post("/api/v1/projects/{id}/research", bobsProject).with(bob.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"q\",\"parentExecutionId\":\"" + run.id() + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/research/{id}/cancel", run.id()).with(run.user().auth()))
                .andExpect(status().isForbidden()); // no CSRF token
    }

    @Test
    void deletingAProjectRemovesRunsAndWorkerRows() throws Exception {
        Run run = start();
        lease(run, 1, 60, null);
        started(run, 1);
        mvc.perform(delete("/api/v1/projects/{id}", run.projectId()).with(run.user().auth()).with(csrf()))
                .andExpect(status().isNoContent());
        for (String table : new String[] {"app.research_execution WHERE id", "research.job_run WHERE subject_id",
                "research.processing_event WHERE subject_id"}) {
            assertThat(jdbc.sql("SELECT count(*) FROM " + table + " = ?").param(run.id())
                    .query(Integer.class).single()).isZero();
        }
    }
}
