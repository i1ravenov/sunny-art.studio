# Sunny Art — Domain Model and Database Design

**Status:** Architecture baseline from Phase 0. Implemented so far: `app_user`, `project`, `research_question`, the three database roles and their grants (Flyway `V1`); `research_execution`, `outbox_message`, `worker_execution_v`, `job_run`, `processing_event` and the `langgraph` schema (`V2`; `job_run` also has a `project_id` so deletion cascades). Everything else is not implemented yet.
**Depends on decisions:** D-01, D-05, D-11 (approved). The `langgraph` schema follows D-04 (approved). The `chunk.embedding` column depends on D-10 (open). Parts that depend on an open decision may change when it is decided; see [decisions-for-approval.md](decisions-for-approval.md).
**Origin:** moved from [implementation-plan.md](implementation-plan.md) §4 on 2026-12-18. Section numbers are kept, so a reference such as "§8.5" points to the same text wherever it lives; the [document map](overview.md#document-map) lists where each section is.

---

## 4. Initial domain model and database entities

### 4.1 Conceptual model

```mermaid
erDiagram
    APP_USER ||--o{ PROJECT : owns
    PROJECT ||--o{ RESEARCH_QUESTION : has
    PROJECT ||--o{ DOCUMENT : has
    RESEARCH_QUESTION ||--o{ RESEARCH_EXECUTION : "investigated by"
    RESEARCH_EXECUTION ||--o{ RESEARCH_PLAN : "revisions"
    RESEARCH_PLAN ||--o{ PLAN_SUBQUESTION : contains
    RESEARCH_EXECUTION ||--o{ RESEARCH_ITERATION : runs
    RESEARCH_EXECUTION ||--o{ SEARCH_QUERY : issues
    SEARCH_QUERY ||--o{ SEARCH_RESULT : returns
    PROJECT ||--o{ SOURCE : collects
    SOURCE ||--o{ SOURCE_SNAPSHOT : "immutable versions"
    RESEARCH_EXECUTION }o--o{ SOURCE_SNAPSHOT : "uses (execution_source)"
    SOURCE_SNAPSHOT ||--o{ CHUNK : "split into"
    RESEARCH_EXECUTION ||--o{ CLAIM : extracts
    CLAIM ||--o{ EVIDENCE : "supported/contradicted by"
    EVIDENCE }o--|| SOURCE_SNAPSHOT : "quotes from"
    CLAIM ||--o{ CLAIM_ASSESSMENT : "status per iteration"
    RESEARCH_EXECUTION ||--o{ REPORT : produces
    REPORT ||--o{ REPORT_CITATION : cites
    REPORT_CITATION }o--|| EVIDENCE : references
    RESEARCH_EXECUTION ||--o{ PROVIDER_CALL : "costs"
```

### 4.2 Schema `app` (written by the backend)

| Table | Key columns | Notes |
|---|---|---|
| `app_user` | `id`, `external_subject` (unique; IdP `sub`, or `dev:<name>` locally), `email`, `display_name`, `status`, `created_at`, `last_seen_at` | No passwords stored once Cognito is in place (D-07). |
| `project` | `id`, `owner_id`→app_user, `title` (≤200), `description` (≤5000), `created_at`, `updated_at`, `archived_at` | Index `(owner_id, updated_at desc)`. |
| `research_question` | `id`, `project_id`, `text` (≤4000), `parent_question_id` (follow-ups), `created_at` | Groups re-runs and follow-ups. |
| `research_execution` | `id`, `project_id`, `question_id`, `owner_id` (denormalized for authorization and limits), `domain`, `status`, `current_stage`, `outcome`, `completion_reason`, `failure_code` (FailureCode), `failure_message` (safe to show users), `config` (jsonb, `ExecutionConfig` v1 snapshot), `config_schema_version`, `workflow_version`, `parent_execution_id`, `cancel_requested_at`, `dispatch_count`, `created_at`, `queued_at`, `started_at`, `finished_at`, `deadline_at`, totals (`input_tokens`, `output_tokens`, `estimated_cost_usd`, `search_calls`, `sources_collected`), `last_event_seq`, `version` (optimistic lock) | The spec's `researchId` is this id. Partial index on active statuses for the watchdog. `started_at` and `deadline_at` are copied from the `EXECUTION_STARTED` event of the first attempt (deadline = first start + maximum duration); the worker computes the same deadline itself, so it never waits for the projector. |
| `document` | `id`, `project_id`, `owner_id`, `original_filename`, `media_type`, `size_bytes`, `sha256`, `storage_key`, `status` (UPLOADED / QUEUED / PROCESSING / READY / FAILED / DELETING / DELETED; lifecycle in §8.8), `failure_code` (a `DocumentFailureCode`), `failure_message` (safe to show users), `source_id` (set by the projector from the ingestion event), `last_event_seq`, timestamps | Unique `(project_id, sha256)`. A re-upload returns the existing document. |
| `outbox_message` | `id`, `aggregate_type`, `aggregate_id`, `message_type`, `message_version`, `destination`, `payload` (jsonb), `correlation_id`, `created_at`, `attempts`, `next_attempt_at`, `last_error`, `published_at` | Partial index on unpublished rows. Published rows are purged after N days. |
| Views `worker_execution_v`, `worker_document_v` | The minimal columns the worker needs: ids, owner, status, **question text**, parent execution id (follow-ups), config, `cancel_requested_at`, storage key | The only part of `app` that the AI service's DB role can read. |

### 4.3 Schema `research` (written by the AI service, read by the backend)

| Table | Key columns | Idempotency / uniqueness | Notes |
|---|---|---|---|
| `job_run` | `id`, `subject_type` (EXECUTION/DOCUMENT), `subject_id`, `job_type` (EXECUTION / INGESTION / DELETION), `attempt`, `worker_id`, `lease_expires_at`, `started_at`, `ended_at`, `end_state` (FINISHED / RELEASED / LOST; LOST is set by the next attempt when it takes over an expired lease) | Unique `(subject_id, job_type, attempt)`; the attempt limit counts per job type. Partial unique index: at most one open run per subject, whatever its type. | The lease and fencing token (§8.5). The backend watchdog reads it to find dead or released work. |
| `processing_event` | `id` (bigserial), `subject_type`, `subject_id`, `project_id`, `seq` (per subject), `event_type`, `schema_version`, `payload` (jsonb), `audience` (USER/INTERNAL), `dedupe_key`, `correlation_id`, `created_at` | Unique `(subject_id, seq)`, unique `dedupe_key` | Per-subject `seq` is gap-free because of the lease. See §8.5 for why there is no global cursor. |
| `research_plan` | `id`, `execution_id`, `revision`, `iteration_no`, `objective`, `scope_notes`, `completion_criteria` (jsonb), `created_by_call_id`, `created_at` | Unique `(execution_id, revision)` | A new revision when gaps add subquestions. |
| `plan_subquestion` | `id`, `plan_id`, `ordinal`, `text`, `rationale`, `information_requirements` (jsonb), `expected_source_types`, `depends_on` (uuid[]), `priority`, `status` | Unique `(plan_id, ordinal)` | In the MVP, subquestions double as steps (G-28). |
| `research_iteration` | `id`, `execution_id`, `iteration_no`, `trigger_reason`, `gap_assessment` (jsonb), `decision` (CONTINUE/STOP), `decision_reason`, `started_at`, `ended_at` | Unique `(execution_id, iteration_no)` | The audit trail of why each loop happened. |
| `search_query` | `id`, `execution_id`, `iteration_no`, `subquestion_id`, `provider`, `query_text`, `query_hash`, `status`, `result_count`, `provider_call_id`, `issued_at` | Unique `(execution_id, iteration_no, provider, query_hash)` | Satisfies §8.1 provenance. |
| `search_result` | `id`, `search_query_id`, `rank`, `title`, `url`, `snippet`, `provider_metadata` (jsonb), `selected`, `selection_reason`, `source_id` | Unique `(search_query_id, rank)` | |
| `source` | `id`, `project_id`, `kind` (WEB_PAGE / WEB_PDF / UPLOADED_DOCUMENT), `canonical_uri`, `uri_hash`, `registrable_domain`, `title`, `publisher`, `authors` (jsonb), `published_at`, `published_at_origin`, `document_id`, `first_seen_at` | Unique `(project_id, uri_hash)` | Project-level identity. |
| `source_snapshot` | `id`, `source_id`, `project_id`, `retrieved_at`, `fetch_status` (OK / HTTP_ERROR / TIMEOUT / BLOCKED_BY_POLICY / ROBOTS_DISALLOWED / UNSUPPORTED_TYPE / TOO_LARGE / NO_TEXT), `http_status`, `final_url`, `content_type`, `raw_object_key` (S3), `content_text`, `content_sha256`, `simhash`, `language`, `extractor`, `page_count`, `duplicate_of_snapshot_id`, `origin_group_id` | Unique `(source_id, content_sha256)` | **Immutable** once written, except that deleting an uploaded document clears its text (D-18g). Normalized text lives in Postgres (with a size cap); raw bytes go to S3. |
| `execution_source` | `execution_id`, `snapshot_id`, `iteration_no`, `discovered_via` (SEARCH / UPLOADED_DOCUMENT / PROJECT_RAG), `search_result_id` | Primary key `(execution_id, snapshot_id)` | Which snapshots this execution used. |
| `chunk` | `id`, `snapshot_id`, `project_id`, `ordinal`, `text`, `char_start`, `char_end`, `page_number`, `token_estimate`, `embedding` vector(1024), `embedding_model` | Unique `(snapshot_id, ordinal)` | HNSW index from Phase 4 (D-10). `project_id` is a mandatory filter. |
| `claim` | `id`, `execution_id`, `iteration_no`, `subquestion_id`, `statement`, `statement_hash`, `cluster_id`, `created_by_call_id`, `created_at` | Unique `(execution_id, statement_hash)` | A factual statement only. Interpretations live in the report. A claim is stored only if its origin quote verifies; otherwise it is dropped and counted as a rejected extraction. |
| `evidence` | `id`, `claim_id`, `execution_id`, `snapshot_id`, `chunk_id`, `char_start`, `char_end`, `quote`, `stance` (SUPPORTS / CONTRADICTS / QUALIFIES), `directness`, `relevance`, `is_origin`, `rationale`, `assessed_by_call_id` | Unique `(claim_id, snapshot_id, char_start, char_end)` | Stored **only** after `quote` is verified as an exact substring of `content_text[char_start:char_end]` (after normalization), so every evidence row is verified by construction. Rejected quotes are counted, not stored. |
| `claim_assessment` | `id`, `claim_id`, `execution_id`, `iteration_no`, `verification_status`, `rule_version`, `supporting_origin_groups`, `contradicting_origin_groups`, `explanation`, `created_at` | Unique `(claim_id, iteration_no)` | Computed by rules (D-11). The latest iteration wins. |
| `claim_conflict` | `id`, `execution_id`, `claim_a_id`, `claim_b_id`, `description`, `detected_by_call_id` | Unique `(claim_a_id, claim_b_id)` | Claim-vs-claim contradictions (Phase 4). |
| `report` | `id`, `execution_id`, `version`, `kind` (NARRATIVE / EVIDENCE_SUMMARY), `outcome`, `completion_reason`, `failure_code`, `title`, `content` (jsonb, `ReportDocument` v1), `validation` (jsonb), `export_object_key`, `created_by_call_id`, `created_at` | Unique `(execution_id, version)` | Immutable. Regeneration creates a new version. |
| `report_citation` | `id`, `report_id`, `block_id`, `evidence_id`→evidence, `ordinal` | Unique `(report_id, block_id, ordinal)` | The foreign key guarantees every citation points to collected evidence (§7.5). |
| `provider_call` | `id`, `execution_id`, `document_id`, `job_run_id`, `caller_kind` (AGENT / SYSTEM), `agent_instance_id`, `agent_run_id`, `role_key`, `role_version` (all four set for AGENT, all empty for SYSTEM; database check), `kind` (LLM / EMBEDDING / SEARCH), `provider`, `model_or_endpoint`, `model_params` (jsonb: temperature, max tokens and similar, for spec §9.4), `task`, `prompt_id`, `prompt_version`, `input_units`, `output_units`, `latency_ms`, `status`, `error_code`, `estimated_cost_usd`, `price_catalog_version`, `trace_id`, `created_at` | — | The single source for usage, cost and reproducibility (§9.4, §19.1). Agent fields added by D-20 and D-33 (approved 2026-12-19); system-level calls such as ingestion embeddings carry no agent identity. |
| `agent_instance` | `id`, `execution_id`, `project_id`, `team_key`, `team_version` (Phase 3: `standard`, 1), `slot_key`, `ordinal`, `role_key`, `role_version`, `archetype`, `provider`, `model` (model profile or inference profile id), `tool_permissions` (jsonb), `instructions_hash` (prompt set of the role version), `status` (READY / ACTIVE / DONE / EXHAUSTED / FAILED / CANCELLED), `created_at`, `ended_at` | Unique `(execution_id, slot_key, ordinal)`; `ON CONFLICT DO NOTHING` | One row per agent, written at execution start inside a lease-fenced transaction: the frozen configuration of that agent (D-28, D-33). Later columns (`credential_id`, `budget_allocation`, spawn fields) arrive with tracks T1, T4, T7 (agent-teams.md §15). |
| `agent_run` | `id`, `execution_id`, `agent_instance_id`, `capability` (the work type it was dispatched for, for example `CLAIM_EXTRACTION`), `work_item_ref` (for example the subquestion id), `iteration_no`, `attempt`, `job_run_attempt` (the lease attempt that ran it), `status` (QUEUED / RUNNING / SUCCEEDED / FAILED / SKIPPED / CANCELLED), `failure_code` (FailureCode), `result_refs` (jsonb: ids of artifacts produced, bounded; never content), `input_tokens`, `output_tokens`, `estimated_cost_usd`, `started_at`, `ended_at` | Unique `(agent_instance_id, capability, work_item_ref, iteration_no, attempt)` | One row per piece of work. Status changes and totals are written only in lease-fenced transactions; totals are summarized from the run's `provider_call` rows in the transaction that closes the run. After a takeover, the new lease holder marks the old attempt's `RUNNING` runs `FAILED` (`WORKER_LOST`) and starts new attempts. Agent statuses never drive the execution state machine (ADR-005). |


### 4.4 Schema `langgraph` (checkpointer, private to the AI service)

These are the tables `langgraph-checkpoint-postgres` creates and migrates with `setup()`. They are used **only for resuming** and are never the source of truth for research results. Retention: a maintenance task in the AI service deletes checkpoints 7 days after the execution reaches a terminal state, and immediately when the execution no longer exists (D-04). The backend has no access to this schema, so the cleanup cannot live there.

### 4.5 Enumerations (initial)

- `ExecutionStatus`: `PENDING`, `QUEUED`, `RUNNING`, `COMPLETED`, `FAILED`, `CANCELLED` (exactly as spec §15.1).
- `ExecutionStage`: `PLANNING`, `RETRIEVING`, `PROCESSING_SOURCES`, `EXTRACTING_CLAIMS`, `ANALYZING_EVIDENCE`, `ANALYZING_GAPS`, `REPORTING`, `FINALIZING`.
- `Outcome` (only when `COMPLETED`): `COMPLETE`, `INCOMPLETE`.
- `CompletionReason` (only when `COMPLETED`; each reason fixes the outcome):

  | Reason | Outcome | Spec §6.4 condition |
  |---|---|---|
  | `CRITERIA_MET` | COMPLETE | "Required research steps are complete" and "available evidence is sufficient" (the completion criteria are defined as evidence coverage, so these are one check) |
  | `ITERATION_LIMIT` | INCOMPLETE | "The configured iteration limit is reached" |
  | `NO_NEW_EVIDENCE` | INCOMPLETE | Early stop: the last iteration added no new supported claims, so another one is unlikely to help (§6.3 "must not continue indefinitely") |
  | `BUDGET_EXHAUSTED` | INCOMPLETE | "The resource budget is exhausted" (cost, tokens, searches or sources) |
  | `TIME_LIMIT` | INCOMPLETE | The maximum duration is reached (§15.4) |
  | `NO_SOURCES` | INCOMPLETE | Searches worked, but no usable source could be retrieved (for example every result was blocked by robots.txt or had no text) |

  **Boundary rule (D-05, approved with clarification):** `COMPLETED` means the workflow reached its end and produced a report; whether the research is complete is the separate `outcome`. A **technical failure always ends in `FAILED`**, never in `COMPLETED` + `INCOMPLETE`. A cancelled execution ends in `CANCELLED`. Neither `FAILED` nor `CANCELLED` carries a completion reason.
- `FailureCode` (only when `FAILED`):

  | Code | Meaning |
  |---|---|
  | `PROVIDER_UNAVAILABLE` | The LLM or embedding provider still failed after the gateway's retries |
  | `SEARCH_UNAVAILABLE` | Every search call failed technically (a search that returns no results is not a failure) |
  | `INVALID_MODEL_OUTPUT` | A required model output was still invalid after the one repair attempt, so the stage could not produce its result |
  | `WORKER_LOST` | The worker died and the attempt limit was reached (§8.5) |
  | `TIMEOUT` | The deadline plus grace passed with no live worker finishing the run |
  | `QUEUE_TIMEOUT` | No worker started the execution within the queue timeout |
  | `INVALID_MESSAGE` | The job message parsed but its content was invalid |
  | `INTERNAL_ERROR` | Any other unexpected error |

  A failed call for **one item** (one source, one subquestion, one stance check) is skipped, recorded and disclosed in the report's limitations; it does not fail the execution. The execution fails only when a stage cannot produce its required result, for example no plan, or the provider is unavailable.
- `VerificationStatus`: `SUPPORTED`, `PARTIALLY_SUPPORTED`, `CONTRADICTED`, `INSUFFICIENT_EVIDENCE`, `UNVERIFIED` (exactly as spec §7.2).
- `StatementType` (report blocks): `FINDING`, `INTERPRETATION`, `HYPOTHESIS`, `CONCLUSION`, `LIMITATION`, `CONTEXT`, `OPEN_QUESTION` (an entry in *Unresolved Questions*; approved 2026-12-18).
- `ReportKind`: `NARRATIVE`, `EVIDENCE_SUMMARY` (§6.7).
- `SubjectType` (`job_run`, `processing_event`): `EXECUTION`, `DOCUMENT`.
- `DocumentFailureCode` (only when a document is `FAILED`): `UNSUPPORTED_TYPE`, `ENCRYPTED`, `MALFORMED`, `TOO_LARGE`, `NO_TEXT`, `PROCESSING_TIMEOUT`, `PROVIDER_UNAVAILABLE`, `INVALID_MESSAGE`, `INTERNAL_ERROR` (approved 2026-12-18 with contracts v1; meanings and retryability in §8.8).

The machine-readable versions of these enumerations are in `contracts/common/defs.v1.schema.json`; the two must stay in sync.

### 4.6 Conventions

- UUID primary keys (time-ordered UUIDv7 preferred, generated by the application or by the database if the target PostgreSQL version provides it), `timestamptz` in UTC.
- Research artifacts are **insert-only**. The exceptions are processing-status columns and `plan_subquestion.status`; the history of the latter is kept in `research_iteration.gap_assessment`.
- JSONB only for snapshots and flexible metadata. Every JSONB document that crosses the service boundary has a JSON Schema in `contracts/`.
- **Deleting a project** crosses the ownership boundary, so it is handled explicitly:
  - `research` tables reference `app.project` (and `app.research_execution` where relevant) through foreign keys with `ON DELETE CASCADE`. When the backend deletes a project, PostgreSQL removes the research rows in the same transaction. Referential actions run with the privileges of the referencing table's owner, so `sunny_backend` needs no `DELETE` grant on `research` tables (to be confirmed by the Phase 1 grant test).
  - S3 keys are prefixed with the project id (`documents/{projectId}/…`, `artifacts/{projectId}/…`). After the database delete, a backend cleanup job deletes both prefixes.
  - Checkpoints and old processing events are purged by the AI service's maintenance task.
- Deleting a single document is different: past reports must keep their quotes (D-18g), so it goes through a `document.deletion.requested` message, and the AI service clears the document's text and chunks but keeps the evidence rows.

### 4.7 Deliberately not modeled yet

Hypotheses (G-13), a plan-step entity separate from subquestions (G-28), organizations and teams, execution comparison views (G-14), computational experiments, math and science domain entities.
