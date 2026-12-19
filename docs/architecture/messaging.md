# Sunny Art — Asynchronous Messaging and Execution Lifecycle

**Status:** Architecture baseline from Phase 0. Implemented in Phase 2 for research executions, with a stub workflow. Document ingestion and deletion, and the events only a real workflow produces, are not implemented.
**Depends on decisions:** D-02, D-03, D-05 (approved, with clarifications). Checkpointing is D-04 (approved). Parts that depend on an open decision may change when it is decided; see [decisions-for-approval.md](decisions-for-approval.md).
**Origin:** moved from [implementation-plan.md](implementation-plan.md) §8 on 2026-12-18. Section numbers are kept, so a reference such as "§8.5" points to the same text wherever it lives; the [document map](overview.md#document-map) lists where each section is.

---

## 8. Asynchronous messaging and execution lifecycle

### 8.1 Channels

| Channel | Direction | Transport | Contract | Delivery |
|---|---|---|---|---|
| `research-jobs` (+ DLQ) | Backend → AI | SQS standard | `research.execution.requested` v1 | At least once, outbox-backed |
| `ingestion-jobs` (+ DLQ) | Backend → AI | SQS standard | `document.ingestion.requested` v1, `document.deletion.requested` v1 | At least once, outbox-backed |
| `research.processing_event` | AI → Backend | PostgreSQL table | `processing-event` envelope v1 plus per-type payloads | Exactly once per `(subject_id, seq)`, ordered per subject |
| SSE `/research/{id}/events` | Backend → Browser | HTTP SSE | Public event DTO (OpenAPI) | Replay from `Last-Event-ID` |

### 8.2 Message envelope (thin message, claim-check style)

```json
{
  "messageId": "0193f3c2-…",
  "messageType": "research.execution.requested",
  "messageVersion": 1,
  "correlationId": "0193f3c2-…",
  "occurredAt": "2026-12-18T10:15:00Z",
  "projectId": "…",
  "ownerId": "…",
  "executionId": "…",
  "dispatchNo": 1
}
```

The message carries only identifiers. The worker reads the configuration snapshot from `app.worker_execution_v`, which is validated against `ExecutionConfig` v1. That keeps a single source of truth and stays well under SQS size limits.

### 8.3 Execution lifecycle state machine

```mermaid
stateDiagram-v2
    [*] --> PENDING: POST /research (tx: execution + outbox)
    PENDING --> QUEUED: outbox relay published
    PENDING --> RUNNING: EXECUTION_STARTED arrives before QUEUED update
    QUEUED --> RUNNING: EXECUTION_STARTED
    PENDING --> CANCELLED: cancel before publish
    QUEUED --> CANCELLED: cancel before start
    RUNNING --> RUNNING: watchdog re-dispatch (new attempt resumes from checkpoint)
    RUNNING --> COMPLETED: EXECUTION_COMPLETED (outcome COMPLETE or INCOMPLETE)
    RUNNING --> FAILED: EXECUTION_FAILED / watchdog (WORKER_LOST, TIMEOUT)
    RUNNING --> CANCELLED: EXECUTION_CANCELLED / watchdog after cancel grace
    QUEUED --> FAILED: watchdog (QUEUE_TIMEOUT)
    COMPLETED --> [*]
    FAILED --> [*]
    CANCELLED --> [*]
```

`current_stage` is tracked separately, as the spec allows (§15.1). A retry after `FAILED` creates a **new** execution with `parent_execution_id`, so history is never rewritten.

### 8.4 Happy path sequence

```mermaid
sequenceDiagram
    participant UI as Frontend
    participant BE as Backend
    participant DB as PostgreSQL
    participant Q as SQS
    participant W as AI worker
    UI->>BE: POST /projects/{id}/research
    BE->>DB: tx: insert execution(PENDING) + outbox
    BE-->>UI: 202 {executionId}
    UI->>BE: GET /research/{id}/events (SSE)
    BE->>DB: relay: select unpublished (SKIP LOCKED)
    BE->>Q: SendMessage
    BE->>DB: mark published, status QUEUED (conditional)
    Q->>W: ReceiveMessage
    W->>DB: tx: acquire lease (job_run attempt 1) + EXECUTION_STARTED event
    W->>Q: DeleteMessage
    loop each node
        W->>DB: tx: fence check + artifacts + events
        W->>DB: checkpoint (langgraph)
        BE->>DB: projector: events seq > last_event_seq
        BE-->>UI: SSE event
    end
    W->>DB: tx: report + EXECUTION_COMPLETED + close job_run
    BE->>DB: projector: status COMPLETED
    BE-->>UI: SSE completed (stream closes)
    UI->>BE: GET /research/{id}/report
```

### 8.5 Idempotency and concurrency rules

1. **Outbox.** The message is created in the same transaction as the execution. The relay may publish twice (crash after send, before marking published). Consumers tolerate duplicates.
2. **The queue delivers; the lease owns.** A worker deletes the SQS message as soon as it holds the lease (§6.3). The SQS visibility timeout therefore only has to cover the few seconds between receive and lease, and no visibility heartbeat is needed. The backend watchdog is the **planned** recovery path: it re-dispatches work whose lease expired or was released. An SQS redelivery can also pick up abandoned work; that is allowed, because it follows the same lease and attempt rules below. *Why not keep the message for the whole run and let SQS redeliver it:* that makes SQS redelivery a second, independent recovery mechanism with its own timer and retry count.
3. **Lease, attempts and fencing (D-03, approved with clarification).**
   - **One attempt = one `job_run` row.** Every time a worker takes the lease, a new attempt starts, whatever triggered it: the first dispatch, a watchdog re-dispatch, an SQS redelivery after a crash, or a hand-off after a graceful shutdown.
   - **Attempt limit: 1 initial attempt + 3 retries = at most 4 attempts per execution** (configurable as `max_attempts`, default 4). "3" in D-03 means three *retries*. Attempts are counted per subject and `job_type` (`EXECUTION`, `INGESTION` or `DELETION`; §8.8).
   - **Taking the lease** is one transaction: lock the subject's `job_run` rows (`SELECT … FOR UPDATE`); if a run is open with `lease_expires_at > now()`, give up (someone is working); if a run is open with an expired lease, close it as lost; if 4 attempts already exist, give up; otherwise insert attempt n+1 with `lease_expires_at = now() + 3 min` and write `EXECUTION_STARTED`.
   - **At most one open run per subject**, enforced by a partial unique index on `job_run(subject_id) WHERE ended_at IS NULL`. Two workers therefore can never both hold a lease, even if they race on the same message.
   - **One clock.** All lease times use the database's `now()`, never a worker's clock, so clock skew between workers cannot create two live leases.
   - **Renewal** is conditional on `worker_id` and `attempt`. **Every write transaction** locks and verifies its own lease row first, so a worker that has lost its lease (for example after a long pause) cannot write and stops at its next transaction. Checkpoint writes are not inside those transactions, so the guard also checks the lease before each node; Phase 2 decides whether to also wrap the checkpoint saver with the same check (R-07).
   - **The watchdog** applies the same count: it re-dispatches only while fewer than 4 attempts exist, and marks the execution `FAILED` (`WORKER_LOST`) once the 4th attempt's lease has expired or been released.
   - *Safety doesn't depend on timing.* The visibility timeout (2 min) and lease (3 min) only affect how quickly abandoned work is picked up, never whether two workers can run it at once.
4. **Idempotent artifact writes.** Natural unique keys (§4.3) with `ON CONFLICT DO NOTHING` or `DO UPDATE` make a node that re-runs after a crash safe.
5. **Per-subject event sequence.** The lease holder allocates `seq = max + 1`, and the unique `(subject_id, seq)` constraint stops duplicates. Because every write transaction first locks the subject's `job_run` row (rule 3), write transactions for one subject run one at a time, so events commit in `seq` order even when a node does work in parallel. *Why not a global `id > cursor`:* concurrent transactions can commit bigserial ids out of order, so a poller using a global cursor can permanently skip a row that commits late. Per-subject sequences written by a single lease holder avoid this.
6. **Conditional state transitions** in the backend make projecting the same event twice a no-op.
7. **The relay's `QUEUED` update** is conditional (`WHERE status = 'PENDING'`), so it never overwrites a faster `RUNNING`.

### 8.6 Failure scenarios

| # | Failure | Detection | Recovery | Final status |
|---|---|---|---|---|
| F1 | Backend crashes after commit, before SQS send | Outbox row unpublished | The relay sends after restart | Normal |
| F2 | SQS send succeeds but marking published fails | — | The relay resends. The duplicate finds a live lease or a terminal execution and is deleted | Normal |
| F3 | Worker crashes mid-node | Lease expires (no renewal) | Watchdog re-dispatches through the outbox → attempt n+1 resumes from the checkpoint; idempotent writes | Normal |
| F4 | Worker keeps crashing on the same execution | 4th attempt lost (1 + 3 retries) | — | `FAILED` (`WORKER_LOST`) |
| F5 | Unparseable message | Validation fails | Left in the queue → DLQ for inspection (alarm) | Watchdog: `FAILED` (`QUEUE_TIMEOUT`) |
| F5b | Deployment or scale-in stops a worker (`SIGTERM`) | Run closed as `RELEASED` | Watchdog re-dispatches on its next tick; resume from checkpoint | Normal |
| F6 | Bedrock throttling or outage | Gateway retries exhausted | The stage fails. The worker writes a deterministic **evidence summary** of what was collected (no LLM, §6.7) | `FAILED` (`PROVIDER_UNAVAILABLE`) |
| F7 | Search provider down | Retries exhausted | Some queries failed: skip them and disclose it in the limitations. All queries failed: stop, with an evidence summary | Normal, or `FAILED` (`SEARCH_UNAVAILABLE`) |
| F8 | Database unavailable to the worker | Write or lease renewal fails | The run stops; its lease expires → F3 path | Normal or F4 |
| F9 | Backend or projector down | — | Events wait in the table; the projector catches up; SSE clients replay from `Last-Event-ID` | Normal |
| F10 | Two workers both think they own an execution (GC pause or clock skew) | Renewal or fence check fails | The stale worker aborts at its next transaction; unique keys stop duplicates | Normal |
| F11 | Deadline reached | Guard before a node | Jump to report using the reserve | `COMPLETED/INCOMPLETE` (`TIME_LIMIT`) |
| F12 | Deadline passed and the worker is dead | Watchdog (deadline + grace) | — | `FAILED` (`TIMEOUT`) |
| F13 | User cancels a RUNNING execution | `cancel_requested_at` read by the guard | Stop at the next node boundary, keep the artifacts, write an evidence summary | `CANCELLED` |
| F14 | Worker takes the lease, then crashes before deleting its SQS message | The message becomes visible again after 2 min | The redelivered copy is received while the lease is still live (3 min): the worker gives up and deletes it. If it is received after the lease expired, that worker closes the lost run and starts the next attempt itself, and the watchdog then sees a live lease and does nothing. Either way only one worker runs, and the attempt counts toward the limit | Normal or F4 |

### 8.7 Timing parameters (initial values, all configurable)

| Parameter | Initial value |
|---|---|
| Outbox relay poll interval / batch size | 1 s / 20 |
| SQS queue visibility timeout (covers receive → lease only) | 2 min |
| SQS `maxReceiveCount` before DLQ | 5 |
| Job lease duration / renewal | 3 min / 60 s |
| Watchdog interval | 60 s (a lost worker is detected within lease duration + one interval, about 4 min) |
| Maximum attempts per execution (`max_attempts`): 1 initial + 3 retries; crashes, redeliveries and graceful hand-offs all count | 4 |
| Queue timeout (`QUEUED` → `FAILED`) | 30 min |
| Checkpoint retention after a terminal state | 7 days |
| Default maximum execution duration (deadline set at first start) | 20 min (approved, D-18) |
| Report reserve (best effort, not a guarantee; §6.7) | 15% of the cost limit (and of the token limit, when one is set), plus 3 min |
| Projector poll / SSE heartbeat | 1 s / 15 s |
| Cancellation grace before force-cancel | 2 min |
| ECS `stopTimeout` (graceful shutdown) | 120 s |

### 8.8 Event catalogue (contracts v1)

Every event is written by the AI service while it holds the subject's lease, in the same transaction as the artifacts the event describes (§8.5). The backend's `ProcessingEventProjector` is the only consumer. It applies each event with conditional updates, so replaying an event changes nothing (§8.5 rule 6). **USER** events are also mapped to public DTOs on the execution's SSE stream; **INTERNAL** events only update rows. The schema fixes each event's subject type and audience, so a contract test fails if code emits one with the wrong audience.

| Event | Producer (AI service) | Audience | Backend effect |
|---|---|---|---|
| `EXECUTION_STARTED` | Worker runtime, in the lease transaction (§6.3 step 3) | USER | `PENDING`/`QUEUED` → `RUNNING`; sets `started_at` (first start only), `deadline_at`, `workflow_version` |
| `STAGE_CHANGED` | Node guard, when the stage changes (§6.6) | USER | Sets `current_stage` |
| `PLAN_CREATED` | `plan` node, and each plan revision | USER | None; progress only |
| `SEARCH_STARTED` | `search` node | USER | None; progress only |
| `SOURCES_COLLECTED` | `select_sources` node | USER | None; progress only |
| `SOURCES_PROCESSED` | `fetch_and_process` node | USER | None; progress only |
| `EVIDENCE_ANALYSIS_STARTED` | `extract_claims` node | USER | None; progress only |
| `ITERATION_STARTED` | `decide_iteration` node, on continue | USER | None; progress only |
| `USAGE_UPDATED` | Node guard, after a node that recorded provider calls | INTERNAL | Copies the cumulative totals onto the execution row; the row change triggers an SSE snapshot |
| `REPORT_CREATED` | `validate_report` node, or the evidence-summary writer | USER | None; the report is read from the `research` schema |
| `EXECUTION_COMPLETED` | `finalize` node | USER | → `COMPLETED`; sets `outcome`, `completion_reason`, final totals, `finished_at` |
| `EXECUTION_FAILED` | Failure handler, after writing the evidence summary; or the lease transaction, for `INVALID_MESSAGE` | USER | → `FAILED`; sets `failure_code`, `failure_message`, final totals |
| `EXECUTION_CANCELLED` | Node guard, after acknowledging a cancellation and writing the evidence summary | USER | → `CANCELLED`; sets final totals |
| `DOCUMENT_PROCESSING_STARTED` | Ingestion pipeline, in the lease transaction (§6.8) | INTERNAL | Document `QUEUED` → `PROCESSING` |
| `DOCUMENT_INGESTED` | Ingestion pipeline, after the chunks and embeddings are stored | INTERNAL | Document → `READY`; sets `source_id` |
| `DOCUMENT_INGESTION_FAILED` | Ingestion pipeline | INTERNAL | Document → `FAILED`; sets `failure_code`, `failure_message` |
| `DOCUMENT_DELETED` | Deletion handler (§6.8) | INTERNAL | Deletes the S3 object, clears `storage_key`, document → `DELETED` |

The backend makes some transitions itself, with no event: `QUEUED` (outbox relay), cancelling before start, and watchdog failures. The SSE snapshot reports those (§5.4). The browser's document list reads document status from the API, so document events need no SSE mapping in v1.

**Document lifecycle.** `UPLOADED` → `QUEUED` (outbox relay) → `PROCESSING` → `READY` or `FAILED`. A user can delete a document once it is `READY` or `FAILED`; while it is `UPLOADED`, `QUEUED` or `PROCESSING` the API answers `409`, so deletion never races ingestion. Deleting moves it to `DELETING` and sends `document.deletion.requested`; `DOCUMENT_DELETED` moves it to `DELETED`. The row stays as a tombstone, so `source.document_id` and the "source deleted" label in past reports still resolve (D-18g, proposed).

**Leases for documents.** Ingestion and deletion use the same lease rules as executions (§8.5 rule 3). `job_run.job_type` (`INGESTION` or `DELETION`) keeps their attempts apart, so a deletion never uses up ingestion attempts. If ingestion exhausts its 4 attempts without an event, the watchdog marks the document `FAILED` with `INTERNAL_ERROR`. v1 has no deletion-failure event: a deletion that exhausts its attempts leaves the document `DELETING`, and the watchdog raises an alarm for an operator.

**Document failure codes** (`DocumentFailureCode`):

| Code | Meaning | Retryable |
|---|---|---|
| `UNSUPPORTED_TYPE` | The content isn't a supported format, even though the upload passed the backend's checks | No |
| `ENCRYPTED` | The PDF is password-protected | No |
| `MALFORMED` | The file can't be parsed | No |
| `TOO_LARGE` | The extracted text or page count exceeds the processing limits (the upload size cap is enforced earlier, by the backend) | No |
| `NO_TEXT` | No extractable text, for example a scanned PDF (OCR is out of MVP scope) | No |
| `PROCESSING_TIMEOUT` | The extraction subprocess exceeded its time or memory limit | No |
| `PROVIDER_UNAVAILABLE` | The embedding service was unavailable after retries | Yes |
| `INVALID_MESSAGE` | The message parsed, but its document doesn't exist or isn't in a state to process | No |
| `INTERNAL_ERROR` | Anything else, including ingestion attempts exhausted without an event (set by the watchdog) | Yes |

"Retryable" is the `retryable` flag in `DOCUMENT_INGESTION_FAILED`. It tells the UI whether uploading again may help; nothing retries automatically after a terminal failure.
