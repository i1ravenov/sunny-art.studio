# ADR-002: Asynchronous processing with SQS, transactional outbox, event table, leases and checkpoints

- **Status:** **Accepted** for D-02 and D-03 (2026-12-18, with the clarifications in "Clarifications at approval") and for D-04 (2026-12-19, with "Checkpointing details").
- **Date:** 2026-12-18 (revised in the self-review the same day: one recovery path instead of two)
- **Decision IDs:** D-02, D-03, D-04
- **Related:** ADR-001, ADR-004, ADR-005; plan §8

## Context

Research executions run for minutes (spec §5.2). The specification requires SQS for dispatch, a transactional outbox, idempotency, retries, DLQs, timeouts, cancellation and worker recovery (§11.6, §15). It defines only the backend→worker direction.

## Problem

1. Execution rows and SQS messages must never disagree, for example a row recorded but its message lost.
2. Results and progress must flow back to the backend, which is the lifecycle authority, so that it can drive SSE.
3. SQS standard queues deliver at least once, and a message reappears when its visibility timeout expires. Long jobs therefore risk duplicate or concurrent processing.
4. A worker crash must not lose the progress of a long workflow, and recovery must be bounded.

## Considered alternatives

**Dispatch (backend → worker)**

| Option | Notes |
|---|---|
| A. **SQS standard queues plus transactional outbox** (recommended) | As specified. The outbox relay polls `app.outbox_message` with `FOR UPDATE SKIP LOCKED` and publishes. Managed DLQ and redrive come with SQS. |
| B. PostgreSQL job queue (`SKIP LOCKED`) | Simplest option: the job row is inserted in the same transaction, so no outbox and no SQS emulator are needed. Deviates from the agreed stack. A valid fallback if you prefer simplicity. |
| C. SQS FIFO | Ordering and deduplication are not needed for independent jobs; lower throughput; dedup window of only 5 minutes. |

**Who owns a running job, and who recovers it**

| Option | Notes |
|---|---|
| A. **Delete the message once the database lease is held; the backend watchdog is the only recovery path** (recommended) | SQS only carries the start signal. The `job_run` lease records ownership. The watchdog re-dispatches work whose lease expired or was released, and counts every re-dispatch against one limit. No visibility heartbeat. |
| B. Keep the message for the whole run, extend its visibility with a heartbeat, and let SQS redeliver after a crash | The natural SQS pattern, but here it adds a *second* recovery path next to the watchdog (needed anyway for queue timeouts, deadlines and exhausted retries). The two race after a crash, retry counts are split between `maxReceiveCount` and the watchdog, and graceful hand-offs during deployments consume SQS receive counts. Considered in the first draft and replaced in the review. |

**Return channel (worker → backend)**

| Option | Notes |
|---|---|
| A. **`research.processing_event` table written in the artifact transaction, polled by the backend** (recommended) | Atomic with the artifacts, so Python needs no outbox of its own. Any backend instance can serve SSE from the database. About 1 s of latency. |
| B. SQS events queue | Python would dual-write (database plus SQS) and need its own outbox. SSE across several instances would need extra fan-out. |
| C. HTTP callbacks | Synchronous coupling; retries and authentication needed; Java has to be up. |
| D. Python updates `app.research_execution` directly | Breaks Java's lifecycle authority (ADR-004). |

**Resuming work**

| Option | Notes |
|---|---|
| A. **LangGraph Postgres checkpointer plus idempotent writes plus database lease** (recommended) | Native to LangGraph: resume from the last completed node. |
| B. Custom per-stage markers in domain tables | No checkpointer dependency, but resume logic is hand-written for every node. |

## Decision

1. **Dispatch.** SQS standard queues `research-jobs` and `ingestion-jobs`, each with a DLQ (`maxReceiveCount` 5). Messages are thin: identifiers, `dispatchNo` and version only. The configuration is read from the database snapshot. Messages are created through `app.outbox_message` in the same transaction as the domain change.
2. **Ownership.** A worker acquires a lease in `research.job_run(subject_id, job_type, attempt, worker_id, lease_expires_at)` and writes `EXECUTION_STARTED` in one transaction, then deletes the SQS message. At most one run per subject is open (exact rules in "Clarifications at approval"). A heartbeat every 60 s renews the lease (3 min). The visibility timeout (2 min) only covers receive → lease. A message that can't even be parsed is never deleted and reaches the DLQ.
3. **Fencing.** Every write transaction locks and verifies its own `job_run` row first, so a worker that lost its lease cannot write. The same row lock serializes a subject's write transactions, so per-subject event sequence numbers commit in order. The node guard also checks the lease before each node, because checkpoint writes happen outside those transactions.
4. **Return channel.** The worker writes `research.processing_event(subject_id, seq, event_type, schema_version, payload, audience, correlation_id)` in the same transaction as the artifacts. The backend projector processes events with `seq > last_event_seq` for active subjects and applies conditional state transitions. The SSE hub sends a status snapshot on connect and on every change of the execution row (this covers transitions the backend makes itself), plus USER-audience events mapped to public DTOs.
5. **Recovery.** The backend **watchdog** is the planned recovery mechanism. Every 60 s it re-dispatches executions and documents whose latest run has an expired lease (lost worker) or was released (graceful shutdown), while fewer than 4 attempts exist (1 initial + 3 retries), and then fails them (`WORKER_LOST`). It also handles queue timeouts, deadline overruns and unacknowledged cancellation. An SQS redelivery may also pick up abandoned work, under the same lease and attempt rules (see the clarifications).

6. **Checkpoints.** `langgraph-checkpoint-postgres` runs in the `langgraph` schema with `thread_id = execution_id`. The library manages its own DDL there, as a documented exception to ADR-004. Checkpoints exist only to resume, are never the source of truth, and are purged by an AI-service maintenance task 7 days after an execution ends.
7. **Autoscaling.** Workers scale out on queue depth and hold ECS task scale-in protection while they hold a lease, because a deleted message no longer shows up in queue metrics.

## Clarifications at approval (2026-12-18)

**Attempt limit.** "Up to 3" means **3 retries**: at most **4 attempts** per execution or document (`max_attempts = 4`), counted per `job_type`, so a document's deletion has its own 4 attempts, separate from its ingestion. One attempt is one `job_run` row, so every lease acquisition counts, whatever triggered it: the first dispatch, a watchdog re-dispatch, an SQS redelivery, or a hand-off after a graceful shutdown. The worker refuses to open a 5th attempt, and the watchdog stops re-dispatching once 4 exist.

**Taking the lease** is one transaction that first locks the subject's `job_run` rows:

1. A run is open and its lease is live (`lease_expires_at > now()`): someone is working, so give up and delete the message.
2. A run is open but its lease expired: close it as `LOST`.
3. 4 attempts already exist: give up and delete the message (the watchdog fails the execution).
4. Otherwise: insert the next attempt with `lease_expires_at = now() + 3 min`, write `EXECUTION_STARTED`, commit, then delete the message.

A partial unique index allows **at most one open run per subject**, and all lease times use the database clock, so two workers can never hold a lease at the same time, even when they race on the same message or their clocks disagree.

**A worker that takes the lease and crashes before deleting its SQS message:**

- The message becomes visible again after the 2-minute visibility timeout.
- If it is received while the lease is still live (it lasts 3 minutes from the last renewal), the receiving worker gives up and deletes it. The lease then expires, and the watchdog re-dispatches as for any lost worker.
- If it is received after the lease expired, the receiving worker closes the lost run and starts the next attempt itself. The watchdog then sees a live lease and does nothing; if its own re-dispatch is already in the queue, that message finds a live lease and is deleted.
- In every case exactly one worker runs, and the takeover counts toward the 4-attempt limit. A failed `DeleteMessage` call is logged and otherwise ignored for the same reason.

Safety rests on the lease transaction, not on timing. The visibility timeout and lease duration only decide how quickly abandoned work is picked up.

**Agents within an execution (clarification, D-30, approved 2026-12-19).** One lease per execution covers all of its agents ([ADR-015](ADR-015-configurable-agent-teams.md)); every agent runs in the worker that holds the lease, and agent runs are not leased separately. Agent rows (`agent_instance`, `agent_run`) are written through the same lease-fenced transactions as all other artifacts. Phase 3 load tests measure lock contention on the execution's `job_run` row, write-transaction latency, event ordering and fencing correctness. No behavior described above changes.

## Checkpointing details (D-04, approved 2026-12-19)

Checked against `langgraph-checkpoint-postgres` 3.3.0 sources. These are requirements for Phase 2, not yet implemented.

- **Versions.** LangGraph 1.3.5, `langgraph-checkpoint` 4.4.1 and `langgraph-checkpoint-postgres` 3.3.0 resolve with Python 3.12 and psycopg 3.3.10. Require `langgraph-checkpoint>=4.4.1` explicitly: it contains a deserialization fix, and the Postgres package still accepts older versions.
- **`meteorjson`.** 3.3.0 depends on `meteorjson`, Trail of Bits' fork of `orjson` with security fixes, adopted by LangGraph ([langgraph#10101](https://github.com/langchain-ai/langgraph/pull/10101)). Don't go back to an `orjson`-based release.
- **Schema.** The library's table names are unqualified and `sunny_ai` cannot create schemas. Flyway `V2` creates `langgraph` and grants `sunny_ai` `USAGE` and `CREATE` on it; checkpoint connections set `search_path` to it.
- **Connections.** A separate pool with `autocommit=True` and `row_factory=dict_row`.
- **Concurrent `setup()`.** It takes no lock, so it runs under a PostgreSQL advisory lock. It uses `CREATE INDEX CONCURRENTLY`, so waiting workers should poll with `pg_try_advisory_lock` rather than block (to avoid a possible deadlock; to be tested).
- **Deserialization.** Strict mode is off by default and checkpoints will hold untrusted retrieved content: set `LANGGRAPH_STRICT_MSGPACK=true`.
- **Durability.** Run graphs with `durability="sync"`, so a step is saved before the next one starts.
- **Retention.** 7 days after a terminal state, deleted with `adelete_thread`. The checkpoint tables have no timestamp column, so the age comes from our own tables.

## Implementation notes (Phase 2, 2026-12-19)

The decision is unchanged. The stale-checkpoint test named under "Consequences" showed the problem. Instead of wrapping the checkpoint saver, each node checks its lease before returning; a lease lost between that check and the save is still possible. Such a checkpoint only records work whose writes were fenced.

## How it works

- **Transactional outbox.** Committing a database row and sending a message cannot be made atomic across two systems. Writing the message *into the database* in the same transaction makes it atomic. A separate relay then copies it to SQS and may send it more than once, so consumers must tolerate duplicates.
- **Why delete the message early.** Once the lease is held, the database already knows who is working and until when. Keeping the message in flight would only duplicate that knowledge in SQS, with its own timer and retry counter. One owner record and one recovery loop are easier to reason about and to test.
- **Why per-subject `seq` and not a global cursor.** Two transactions can take bigserial ids 10 and 11 and commit in the order 11, 10. A poller that has already advanced past 11 never sees 10. A per-subject sequence, written by the single lease holder one transaction at a time, avoids this race.
- **Fencing tokens.** A lease alone isn't enough: a paused worker can wake up after its lease expired and keep writing. Checking the lease (`worker_id`, `attempt`) inside each write transaction turns the stale writer's commit into a no-op.

## Consequences and trade-offs

- Each part guards against a concrete failure listed in plan §8.6.
- Recovery after a crash depends on the backend being up. That is acceptable: without the backend nothing progresses anyway.
- A lost worker is detected after about 4 minutes (lease plus one watchdog interval), roughly what SQS redelivery would give.
- Polling the event table adds about 1 s of latency and needs a retention policy.
- `processing_event` and `job_run` become cross-service contracts (ADR-008).
- Exactly-once *effects* come from idempotency (unique keys, conditional updates), not from the transport.
- A stale worker can still write one checkpoint after losing its lease. Phase 2 tests this and, if needed, wraps the checkpoint saver with the same lease check.

## Revisit when

- Throughput or the number of backend instances makes polling expensive. Options then: LISTEN/NOTIFY wake-ups, or an SQS/SNS event fan-out.
- Workflows grow long-running human-in-the-loop steps. Option then: Step Functions.
