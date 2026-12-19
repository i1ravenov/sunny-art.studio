package studio.sunnyart.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import studio.sunnyart.support.ElasticMqTestContainer;

class LifecycleIT extends LifecycleTestBase {

    @Autowired
    SqsClient sqs;

    @Test
    void relayPublishesOnceAndMarksTheRunQueued() throws Exception {
        Run run = start();
        relay.publishDue();
        assertThat(column(run, "status")).isEqualTo("QUEUED");
        assertThat(messagesFor(run)).hasSize(1).first().satisfies(message ->
                assertThat(message.messageAttributes().get("messageType").stringValue())
                        .isEqualTo("research.execution.requested"));
        relay.publishDue();
        assertThat(messagesFor(run)).isEmpty();
    }

    @Test
    void anUnreachableQueueLeavesTheRunPendingUntilItRecovers() throws Exception {
        Run run = start();
        var docker = ElasticMqTestContainer.ELASTICMQ.getDockerClient();
        String container = ElasticMqTestContainer.ELASTICMQ.getContainerId();
        docker.pauseContainerCmd(container).exec();
        try {
            relay.publishDue();
            assertThat(column(run, "status")).isEqualTo("PENDING");
        } finally {
            docker.unpauseContainerCmd(container).exec();
        }
        sql("UPDATE app.outbox_message SET next_attempt_at = now() WHERE published_at IS NULL");
        relay.publishDue();
        assertThat(column(run, "status")).isEqualTo("QUEUED");
    }

    @Test
    void projectorAppliesEventsInOrderAndReplayChangesNothing() throws Exception {
        Run run = start(); // still PENDING: EXECUTION_STARTED may beat the QUEUED update
        started(run, 1);
        event(run, 2, "STAGE_CHANGED", "{\"stage\":\"PLANNING\",\"iterationNo\":1}");
        projector.projectPending();
        assertThat(column(run, "status")).isEqualTo("RUNNING");
        assertThat(column(run, "current_stage")).isEqualTo("PLANNING");
        relay.publishDue();
        assertThat(column(run, "status")).isEqualTo("RUNNING"); // never overwritten by QUEUED

        completed(run, 3);
        projector.projectPending();
        assertThat(column(run, "status")).isEqualTo("COMPLETED");
        assertThat(column(run, "completion_reason")).isEqualTo("NO_SOURCES");
        assertThat(column(run, "input_tokens")).isEqualTo("7");
        String version = column(run, "version");
        sql("UPDATE app.research_execution SET last_event_seq = 0 WHERE id = ?", run.id());
        projector.projectPending();
        assertThat(column(run, "version")).isEqualTo(version);
    }

    @Test
    void cancellingBeforeAWorkerStartsIsImmediateAndCancellingARunningOneIsARequest() throws Exception {
        Run queued = start();
        relay.publishDue();
        cancel(queued).andExpect(jsonPath("$.state.status").value("CANCELLED"));

        Run running = start();
        lease(running, 1, 60, null);
        cancel(running).andExpect(jsonPath("$.state.status").value("PENDING"))
                .andExpect(jsonPath("$.state.cancelRequested").value(true));
    }

    @Test
    void watchdogFailsAQueuedRunNobodyPicksUp() throws Exception {
        Run run = start();
        relay.publishDue();
        watchdog.run();
        assertThat(column(run, "status")).isEqualTo("QUEUED");
        sql("UPDATE app.research_execution SET queued_at = now() - interval '31 minutes' WHERE id = ?", run.id());
        watchdog.run();
        assertThat(column(run, "failure_code")).isEqualTo("QUEUE_TIMEOUT");
    }

    @Test
    void watchdogRedispatchesALostOrReleasedRunOnceAndStopsAfterFourAttempts() throws Exception {
        Run run = running(-1, null);
        watchdog.run();
        watchdog.run();
        assertThat(column(run, "dispatch_count")).isEqualTo("2");
        assertThat(jdbc.sql("""
                        SELECT max((payload->>'dispatchNo')::int) FROM app.outbox_message WHERE aggregate_id = ?
                        """).param(run.id()).query(Integer.class).single()).isEqualTo(2);

        Run released = running(60, "RELEASED");
        watchdog.run();
        assertThat(column(released, "dispatch_count")).isEqualTo("2");

        worker("UPDATE research.job_run SET ended_at = now(), end_state = 'LOST' WHERE subject_id = ?", run.id());
        lease(run, 4, -1, null);
        watchdog.run();
        assertThat(column(run, "failure_code")).isEqualTo("WORKER_LOST");
    }

    @Test
    void watchdogLeavesLiveAndFinishedRunsAlone() throws Exception {
        Run live = running(60, null);
        Run finished = running(-1, "FINISHED");
        sql("UPDATE app.research_execution SET deadline_at = now() - interval '1 hour' WHERE id = ?",
                finished.id());
        watchdog.run();
        assertThat(column(live, "dispatch_count")).isEqualTo("1");
        assertThat(column(finished, "status")).isEqualTo("RUNNING");
    }

    @Test
    void watchdogEnforcesTheDeadlineAndTheCancellationGrace() throws Exception {
        Run overdue = running(60, null);
        sql("UPDATE app.research_execution SET deadline_at = now() - interval '3 minutes' WHERE id = ?",
                overdue.id());
        Run ignored = running(-1, null);
        sql("UPDATE app.research_execution SET cancel_requested_at = now() - interval '3 minutes' WHERE id = ?",
                ignored.id());
        watchdog.run();
        assertThat(column(overdue, "failure_code")).isEqualTo("TIMEOUT");
        assertThat(column(ignored, "status")).isEqualTo("CANCELLED");
        assertThat(column(ignored, "dispatch_count")).isEqualTo("1");
    }

    @Test
    void streamSendsSnapshotReplaysEventsAndReportsBackendMadeTransitions() throws Exception {
        Run run = start();
        relay.publishDue();
        MvcResult stream = open(run, 0);
        await(stream, "\"status\":\"QUEUED\"");
        cancel(run); // no worker, no event: only the snapshot can tell the browser
        await(stream, "\"status\":\"CANCELLED\"");

        Run done = start();
        started(done, 1);
        event(done, 2, "STAGE_CHANGED", "{\"stage\":\"REPORTING\",\"iterationNo\":1}");
        completed(done, 3);
        projector.projectPending();
        String body = await(open(done, 1), "event:EXECUTION_COMPLETED");
        assertThat(body).startsWith("event:snapshot").contains("id:2", "REPORTING")
                .doesNotContain("EXECUTION_STARTED", "reportId", "totals");

        mvc.perform(get("/api/v1/research/{id}/events", done.id()).param("after", "2")
                        .accept(MediaType.APPLICATION_JSON).with(done.user().auth()))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].type").value("EXECUTION_COMPLETED"));
    }

    private Run running(int leaseSeconds, String endState) throws Exception {
        Run run = start();
        relay.publishDue();
        lease(run, 1, leaseSeconds, endState);
        sql("""
                UPDATE app.research_execution SET status = 'RUNNING', started_at = now(),
                    deadline_at = now() + interval '20 minutes' WHERE id = ?
                """, run.id());
        return run;
    }

    private org.springframework.test.web.servlet.ResultActions cancel(Run run) throws Exception {
        return mvc.perform(post("/api/v1/research/{id}/cancel", run.id()).with(run.user().auth()).with(csrf()));
    }

    private MvcResult open(Run run, long lastEventId) throws Exception {
        return mvc.perform(get("/api/v1/research/{id}/events", run.id()).accept(MediaType.TEXT_EVENT_STREAM)
                .header("Last-Event-ID", lastEventId).with(run.user().auth())).andReturn();
    }

    private static String await(MvcResult stream, String expected) throws Exception {
        long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        String body = "";
        while (System.nanoTime() < end) {
            body = stream.getResponse().getContentAsString();
            if (body.contains(expected)) {
                return body;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Stream never contained " + expected + ": " + body);
    }

    /** Receives from the shared queue, keeping the messages of this run and deleting all seen. */
    private List<Message> messagesFor(Run run) {
        String url = sqs.getQueueUrl(r -> r.queueName("research-jobs")).queueUrl();
        List<Message> found = new java.util.ArrayList<>();
        List<Message> batch;
        do {
            batch = sqs.receiveMessage(r -> r.queueUrl(url).maxNumberOfMessages(10).waitTimeSeconds(1)
                    .messageAttributeNames("All")).messages();
            for (Message message : batch) {
                if (message.body().contains(run.id().toString())) {
                    found.add(message);
                }
                sqs.deleteMessage(r -> r.queueUrl(url).receiptHandle(message.receiptHandle()));
            }
        } while (!batch.isEmpty());
        return found;
    }
}
