# Architectural Decisions Requiring Approval

**Status:** Partly decided on 2026-12-18 (see the decision record below). Nothing is implemented.
**Date:** 2026-12-18
**Related:** [`implementation-plan.md`](implementation-plan.md), ADRs in [`decisions/`](decisions/) (status of each in its [README](decisions/README.md))

How to answer: for each decision, reply **Approve**, **Reject**, or pick an alternative (for example, "D-08: option B"). Decisions marked ★ block Phase 0 or Phase 1, so they are needed first. ✔ marks a decision you approved.

This file was revised after a self-review on 2026-12-18. The changes are listed at the end, in [Changes made in the review](#changes-made-in-the-review-2026-12-18).

## Decision record

**2026-12-18: your approval.** The quoted clarifications are yours; how each one was written into the documents is in the last column.

| Decision | Result | Where it is written down |
|---|---|---|
| D-01, D-02, D-07, D-12 | **Approved** | ADR-004, ADR-002, ADR-007, ADR-008 set to *Accepted* |
| D-03 | **Approved with clarification:** "explicitly define the behavior when a worker acquires a lease but crashes before deleting its SQS message"; "a duplicate delivery must never start concurrent execution"; say whether "3" means retries or attempts | "3" means **3 retries, at most 4 attempts**; every lease acquisition counts. One open run per subject (unique index), database clock, takeover rules for a crash before the delete. ADR-002 "Clarifications at approval"; plan §8.5 rule 3 and §8.6 F14 |
| D-05 | **Approved with clarification:** "a technical ERROR should result in FAILED, not COMPLETED + INCOMPLETE" | `ERROR` removed from completion reasons; new `failure_code` list; single-item failures are skipped and disclosed. ADR-005; plan §4.5 |
| D-11 | **Approved with clarification:** verification "evaluates evidence sufficiency and consistency, not objective truth"; define the report when the reserve is exhausted or a provider fails | ADR-006 decisions 7 and 8: status semantics and UI wording; deterministic *evidence summary* report and a table of which report and status each situation gets. Plan §6.7 |
| D-16 | **Approved** | Spec updated in Phase 0 (§6.3, §12, §15.1, §20.1, §21) |
| D-19 | **Approved**, including **Mantine** | Plan §7.1 |
| D-08 | **Decided:** "use Tavily as the initial search provider candidate"; verify pricing, rate limits and storage terms before integration | ADR-010 *Accepted, conditional*: discovery only, verification gate at Phase 3 entry, fallback to a plain web-results API |
| D-09 (region input) | **Decided:** "prefer AWS eu-central-1 (Frankfurt) and EU Geographic Bedrock inference profiles", subject to model and embedding availability | ADR-009 region decision with an availability check at Phase 3 entry. The gateway design of D-09 is still open |
| D-18 (i), default limits | **Approved**, "including the $2 estimated research budget and $10 hard cap" | `ExecutionConfig` v1 defaults in `contracts/`; spec §6.3. D-18 (a)–(h) are still open |
| D-14 | **Clarification requested:** "strengthen the SSRF and IAM requirements, especially protection of ECS task credentials and metadata endpoints" | ADR-012 "Credential and metadata protection"; plan SEC-09/09a/09b, SEC-18, SEC-25 to SEC-29, §9.4. D-14 itself is still open |

**2026-12-18: Phase 0 deliverables approved,** subject to final consistency checks:

| Item | Result | Where it is written down |
|---|---|---|
| Events `USAGE_UPDATED`, `DOCUMENT_PROCESSING_STARTED`, `DOCUMENT_DELETED` and the document failure codes | **Accepted into contracts v1**, provided producers, consumers and semantics are documented consistently | Event catalogue, document lifecycle and failure-code table in messaging.md §8.8; schema descriptions; data model §4.2, §4.3, §4.5 |
| `OPEN_QUESTION` statement type | **Accepted** | Data model §4.5; `ReportDocument` v1 |
| Report reserve 15% and 180 s | **Accepted as initial configurable defaults**, documented as best effort, not a guarantee; token limit unlimited unless configured | ADR-006 decision 6; research-workflow §6.7; messaging §8.7; `ExecutionConfig` v1; spec §6.3 |
| `correlation_id`, event envelope, `document.failure_code` | Consistency check requested | Schemas, data model, ADR-002, ADR-008, plan |
| Spec §12 Cognito | Resolve to match D-07 | Spec 1.1 §12 and §14.1 |

**2026-12-19: D-04 and D-13 approved.** Both were then checked against the libraries (dependency resolution and primary sources; nothing was run).

| Decision | Result | Where it is written down |
|---|---|---|
| D-04 Workflow checkpointing | **Approved**, with a **7-day** checkpoint retention after a terminal state | ADR-002 accepted for D-04, with "Checkpointing details"; data model §4.4; plan Phase 2 |
| D-13 Local development environment | **Approved** | ADR-011 set to *Accepted*, with "Checks at approval"; plan Phase 2 |

**Still open:** D-06, D-09 (task-to-model routing candidates only; the gateway architecture is decided by D-20), D-10, D-14, D-15, D-17, D-18 (a)–(h), and the inputs in plan Appendix A (search budget, Langfuse, DNS, license, language, deleted-document semantics). None of them blocks Phase 1 or Phase 2.

**2026-12-19: per-agent model selection, BYOK and configurable agent teams.** Analysed in [model-routing-and-byok.md](model-routing-and-byok.md) (D-20 to D-27) and [agent-teams.md](agent-teams.md) (D-28 to D-39).

| Decision | Result | Where it is written down |
|---|---|---|
| D-20 LLM gateway | **Approved with clarifications:** call metadata includes "`execution_id`, `agent_instance_id`, `agent_run_id`, `role_id`, provider, model and task type"; "keep the gateway independent of LangGraph"; "support non-agent/system-level calls without inventing agent identities" | ADR-013 (accepted for D-20); ADR-009 revised; ai-service-design §6.4; data model `provider_call` |
| D-28 Configuration hierarchy | **Approved:** Archetype → Role → Team Specification → Agent Instance → Agent Run; "freeze versioned configuration snapshots for every execution"; "custom roles must not expand archetype capabilities, tools or output schemas" | ADR-015; agent-teams §0, §5.3, §11 |
| D-29 Dispatcher | **Approved:** "dispatch work by capability/task type, not hardcoded role names"; "keep concurrency limits under our own explicit control"; Phase 3 uses "one built-in team equivalent to the currently planned research pipeline" | ADR-015; agent-teams §8.2, §8.3; research-workflow §6.6 |
| D-30 Execution lease | **Approved:** one lease per execution, all its agents in the same worker; Phase 3 load tests measure "database lock contention, transaction latency, event ordering and fencing correctness" | ADR-002 clarification; agent-teams §8.7; plan Phase 3 |
| D-31, D-32 Evidence and communication | **Approved:** "all agent outputs must pass the same evidence validation and citation checks"; agents communicate "exclusively through validated research artifacts. No free-form agent-to-agent chat." | ADR-006 decision 9; ADR-015 |
| D-33 Agent persistence | **Approved:** minimal `agent_instance` and `agent_run` persistence in Phase 3, with idempotency and fencing, artifact references instead of payloads, agent statuses separate from execution statuses; "do not introduce team configuration UI or user-configurable teams in Phase 3" | Data model §4.3; ADR-005 clarification; agent-teams §7.3; plan Phase 3 |
| Execution budget | **Clarified:** "The total execution spend must never exceed the approved execution budget. Increasing the number of agents does not increase that budget." Reservations concurrency-safe; unspent allocations return to the shared budget | agent-teams §12; ADR-015 decision 8; ai-service-design §6.4 |
| Scope | **Decided:** D-34 to D-39 deferred; BYOK, multiple providers, custom roles, dynamic agent creation and distributed execution across workers are not part of the MVP; Amazon Bedrock AgentCore is not in the current implementation scope (LangGraph and our own orchestration stay); Phase 1 and Phase 2 unchanged | agent-teams §0; ADR-013; ADR-015 |

**Still open from these proposals:** D-21 (routing hierarchy; Phase 3 builds only the system layer), D-22 (embedding spaces, before Phase 4), D-23 to D-25 and D-27 (BYOK, billing, third-party providers; post-MVP), D-26 (superseded by agent-teams §19), D-34 to D-39 (deferred). Under D-09, only the task-to-model routing candidates remain open.

**2026-12-19: Open Problem Discovery (validation milestone V1),** approved in principle with conditions. Details: [open-problem-discovery.md](open-problem-discovery.md), [ADR-016](decisions/ADR-016-open-problem-discovery.md).

| Decision | Result | Your conditions |
|---|---|---|
| D-16 Roadmap | **Updated:** V1 added between Phase 2 and Phase 3 | The broader MVP stays general-purpose |
| D-40 Milestone | **Approved** | Open Problem Discovery only. The move of Phase 3 and 5 work takes effect on implementation approval |
| D-41 Model | **Approved:** local open-weight model for validation | No Bedrock or AWS cost; no Bedrock budget approved (including USD 30); a cloud comparison needs separate approval; temporary, not the production choice |
| D-42 Domain model | **Approved** | `OpenProblem`, `ProblemMention` and evidence separate from `Claim`; independent status dimensions; literature status `NOT_CHECKED` |
| D-43 `ANALYSIS` job subject | **Proposed** | Explain the change before ADR-002 is modified |
| D-44 No agent teams in V1 | **Approved** | |
| D-45 Dataset and criteria | Dataset **approved** with required categories; thresholds **proposed** | Test set not used for tuning; limitations documented |
| D-46 Feasibility experiment | **Approved**, required before implementation | Disposable; no permanent architecture |

ADR-002, ADR-005, ADR-006 and ADR-013 are unchanged. No completion reason is added.

## Summary

| ID | Decision | Recommendation | Needed before | ADR |
|---|---|---|---|---|
| ★ D-01 ✔ | Data ownership and migrations | One PostgreSQL database with schemas `app` (Java writes), `research` (Python writes, Java reads) and `langgraph`. Flyway in the backend is the only migration owner. Separate DB roles enforce ownership. | Phase 1 | [ADR-004](decisions/ADR-004-data-ownership-and-migrations.md) |
| ★ D-02 ✔ | Python→Java return channel | A `research.processing_event` table written in the same transaction as the artifacts, polled by the backend projector | Phase 2 | [ADR-002](decisions/ADR-002-async-processing.md) |
| ★ D-03 ✔ | Job dispatch and recovery | SQS standard queues (`research-jobs`, `ingestion-jobs`, plus DLQs) fed by a transactional outbox; thin ID-only messages; the worker deletes the message once it holds a database lease (with fencing); the backend watchdog is the **only** recovery path; **no synchronous Java→Python calls** on the research path | Phase 2 | [ADR-001](decisions/ADR-001-polyglot-architecture.md), [ADR-002](decisions/ADR-002-async-processing.md) |
| D-04 ✔ | Workflow checkpointing | LangGraph Postgres checkpointer in its own `langgraph` schema, whose DDL is managed by the library (documented exception to D-01); idempotent artifact writes | Phase 2 | [ADR-002](decisions/ADR-002-async-processing.md) |
| ★ D-05 ✔ | Execution status model | Keep the spec's 6 statuses. Add `current_stage`, `outcome` (COMPLETE/INCOMPLETE) and `completion_reason`. Cancellation is a flag, not a status. | Phase 2 | [ADR-005](decisions/ADR-005-execution-lifecycle.md) |
| D-06 | Plan approval gate | None in the MVP. The plan is shown as soon as it is persisted, and the graph allows a gate to be added later. | Phase 3 | [ADR-005](decisions/ADR-005-execution-lifecycle.md) |
| ★ D-07 ✔ | Authentication | BFF with an HttpOnly session cookie (Spring Security). Seeded dev login locally. **Cognito** as the identity provider on AWS (the spec lists it as "future"). Owner scoping from Phase 1. | Phase 1 (shape), Phase 8 (Cognito) | [ADR-007](decisions/ADR-007-authentication.md) |
| D-08 | Search provider | One plain web-results API (we fetch and hash pages ourselves), plus a fake provider. **Your choice and account are needed.** | Phase 3 | [ADR-010](decisions/ADR-010-search-provider.md) |
| D-09 | LLM integration and region | Bedrock Converse API behind our own thin gateway (no LangChain model wrappers); native structured outputs; a stronger model for planning and reports, a cheaper one for extraction, called through inference profiles; AWS region and data-residency choice to be made | Phase 3 | [ADR-009](decisions/ADR-009-llm-gateway-and-models.md) |
| D-10 | Embeddings and vector storage | pgvector 0.8 on RDS PostgreSQL 17 (verified available), Bedrock Titan Text Embeddings V2 at 1024 dimensions (region availability checked once the region is chosen), HNSW with cosine distance, mandatory project filter | Phase 4 | [ADR-003](decisions/ADR-003-vector-storage.md) |
| ★ D-11 ✔ | Evidence, verification and citation integrity | The LLM labels stance and quality; **deterministic versioned rules** compute the status; citations are evidence IDs only (FK-enforced); quotes are exact substrings; references come from the database; report reserve | Phase 3 (the model shapes Phase 0 contracts) | [ADR-006](decisions/ADR-006-evidence-and-citation-integrity.md) |
| ★ D-12 ✔ | Service contracts | New top-level `contracts/` folder (not in the spec's layout): JSON Schema for messages, events, config and report; backend OpenAPI generated code-first, committed and drift-checked; hand-written models validated by contract tests | Phase 0 | [ADR-008](decisions/ADR-008-service-contracts.md) |
| D-13 ✔ | Local development environment | Docker Compose; **fake AI mode by default** (no AWS needed); ElasticMQ for SQS and moto server for S3 (LocalStack now requires an account and token, so it is ruled out) | Phase 2 | [ADR-011](decisions/ADR-011-local-development-environment.md) |
| D-14 | AWS topology and cost posture | ECS Fargate, RDS PostgreSQL 17, CloudFront + S3 on the same origin, with `/api/*` going to an **internal** ALB through a CloudFront VPC origin; **no NAT Gateway in dev** (tasks in public subnets, locked down by security groups and NACLs); separate dev and prod accounts | Phase 8 | [ADR-012](decisions/ADR-012-aws-deployment-topology.md) |
| D-15 | Langfuse hosting | Defer until Phase 7; use the `provider_call` table and logs until then. Then choose between Langfuse Cloud (data leaves AWS) and self-hosting (heavier, more components). | Phase 7 | ADR to be written in Phase 7 |
| ★ D-16 ✔ | Roadmap and spec updates | Adopt the reordered roadmap (vertical slice in Phases 1–3, isolation from Phase 1, budgets from the first LLM call). Update `PRODUCT_SPEC.md` §15.1 and §21 to match. | Phase 0 | — |
| D-17 | Document upload path | Through the backend (multipart, 25 MB default cap, magic-byte validation, streamed to S3). Presigned direct uploads later if needed. | Phase 5 | — |
| D-18 | Scope clarifications | See below | Phase 3 | — |
| ★ D-19 ✔ | Baseline libraries and tooling | See below | Phase 1 | — |

---

## Details

### D-01 — Data ownership and migrations ★

- **Question:** the spec puts "persistence" under Java, yet Python must persist workflow artifacts, embeddings and RAG data. Which service writes what?
- **Recommendation:** one database with three schemas.
  - `app`: written by Java.
  - `research`: written by Python. Java reads it to serve the API.
  - `langgraph`: the checkpointer's private schema.

  Flyway, run by the backend, owns all DDL for `app` and `research`. DB roles enforce ownership. Python reads `app` only through two documented views.
- **Alternatives:**
  - (B) Python sends every artifact to Java over HTTP and Java persists it.
  - (C) Python returns results in SQS messages that Java persists.
  - (D) A separate database per service.
- **Why not B, C or D:** Java would have to model every AI artifact twice. Payloads would be large (page text, chunks, embeddings). Writes would no longer be atomic with workflow state, and recovery would get harder. A separate database (D) contradicts "PostgreSQL as single source of truth" and complicates reads.
- **If rejected, these change:** plan §2.2, §3, §4, §5.2 (`results/`), §6.2 (`db/`), §8.
- **Main trade-off:** the `research` schema becomes a contract between the services. Mitigation: documented tables and views, DB roles, and a schema-drift test in CI.
- **One sanctioned exception:** deleting a project cascades through foreign keys from `research` tables to `app.project`, so the database removes the research rows atomically without giving the backend a `DELETE` grant on `research` (ADR-004 rule 6).

### D-02 — Python→Java return channel ★

- **Question:** how do status, progress and completion get back to Java, which is the lifecycle authority?
- **Recommendation:** Python inserts `processing_event` rows in the **same transaction** as the artifacts they describe. A backend projector polls new events per active execution (per-subject `seq`, every 1 s), applies them through the state machine, and fans them out over SSE.
- **Alternatives:**
  - (B) An SQS "events" queue from Python to Java. Python would need its own outbox to avoid a dual write, and SSE across several backend instances would need extra fan-out.
  - (C) HTTP callbacks to the backend. These are synchronous, need retries and authentication, and add coupling.
  - (D) Python updates `app.research_execution` directly. Java would stop being the authority.
- **If rejected, these change:** plan §2.2, §5.4 (projector), §6.3, §8.
- **Trade-off:** up to about 1 s of latency from polling (fine for research jobs). The event table is a contract and needs a retention policy.

### D-03 — Job dispatch ★

- **Recommendation:** as specified (SQS plus outbox), with thin ID-only messages and two queues so short ingestion jobs don't wait behind long research jobs. FastAPI keeps health and diagnostics only; no synchronous calls from Java to Python on the research path.
  - **SQS delivers, the database owns.** A worker takes a lease in `research.job_run` and deletes the message straight away. From then on, the lease alone records who is working.
  - **One recovery path.** The backend watchdog re-dispatches executions whose lease expired (crash) or was released (deployment) as long as fewer than 4 attempts exist (1 initial + 3 retries), then marks them `FAILED`. An SQS redelivery can also take over abandoned work under the same lease and attempt rules (approved clarification; ADR-002).
  - *Changed in the review:* the first draft kept the message in flight for the whole run with a visibility heartbeat. That gave two overlapping recovery mechanisms (SQS redelivery and the watchdog) that could race each other and split the retry count.
- **Alternative considered and set aside:** a PostgreSQL-backed job queue (`SELECT … FOR UPDATE SKIP LOCKED`). It would remove the outbox and the local SQS emulation altogether, and is honestly simpler. It is not recommended only because SQS is part of the agreed stack and gives managed DLQ and redrive features. Choose it if you prefer simplicity over staying on the agreed stack.
- **If rejected, these change:** plan §8 and §9 (messaging stack).

### D-04 — Workflow checkpointing

- **Recommendation:** the `langgraph-checkpoint-postgres` saver in a `langgraph` schema. The library runs its own `setup()` migrations there, which is a documented exception to "Flyway owns all DDL". Checkpoints are used only to resume. Domain tables stay the source of truth. Checkpoints are purged 7 days after an execution ends.
- **Alternative:** no checkpointer; resume from domain state using per-stage completion markers. Simpler dependencies, but it means writing custom resume logic for each node.

### D-05 — Execution status model ★

- **Recommendation:** statuses `PENDING`, `QUEUED`, `RUNNING`, `COMPLETED`, `FAILED`, `CANCELLED` (unchanged from the spec), plus `current_stage`, plus `outcome` (`COMPLETE` | `INCOMPLETE`) and `completion_reason` when the status is `COMPLETED`. Each reason fixes the outcome: only `CRITERIA_MET` means COMPLETE; `ITERATION_LIMIT`, `NO_NEW_EVIDENCE`, `BUDGET_EXHAUSTED`, `TIME_LIMIT` and `NO_SOURCES` mean INCOMPLETE (plan §4.5 maps them to spec §6.4). Technical failures end in `FAILED` with a `failure_code` (approved clarification). Cancellation uses a `cancel_requested_at` flag. A retry creates a new execution.
- **Alternatives:** add statuses such as `COMPLETED_PARTIAL`, `CANCELLING` or `TIMED_OUT`. That mixes lifecycle with outcome, and every new status multiplies the transitions.
- **Spec change:** add `outcome` and `completion_reason` to §15.1 (part of D-16).

### D-06 — Plan approval gate

- **Recommendation:** no approval gate in the MVP. The plan is persisted first and shown immediately (this satisfies DoD item 4). The graph puts planning in its own node, so a LangGraph interrupt plus an `AWAITING_PLAN_APPROVAL` state can be added later.
- **Alternative:** gate every execution on user approval of the plan. It gives users more control but adds a status, UX and timeouts, and every run needs the user to be present.

### D-07 — Authentication ★

- **Recommendation:** a backend-for-frontend design with a same-origin **HttpOnly session cookie** and CSRF protection.
  - Locally: Spring Security form login against seeded dev users. It is profile-guarded and cannot start with the AWS profile.
  - On AWS: **Amazon Cognito** with Spring `oauth2Login`. Users are provisioned just in time into `app_user` from the `sub` claim. Sessions are stored in PostgreSQL (Spring Session JDBC), so deployments don't log users out.
  - Owner-scoped data access and authorization tests start in Phase 1.
- **Why:** `EventSource` (SSE) cannot send bearer headers, tokens never reach JavaScript, and no passwords are stored by us.
- **Alternatives:**
  - (B) SPA with OIDC PKCE and bearer JWTs. SSE would need fetch-streaming or query-string tokens.
  - (C) Our own accounts with stored password hashes. That means building reset, email and lockout flows ourselves.
  - (D) A third-party IdP such as Google sign-in through OIDC. This can be combined with Cognito federation later.
- **Note:** Cognito is listed as a "future addition" in spec §12, so approving this introduces it into the MVP. *Resolved 2026-12-18: spec 1.1 §12 and §14.1 now list Cognito and the session model as part of the MVP.*

### D-08 — Search provider (your input needed)

- **Recommendation:** start with **one plain web-results API**, because we fetch, extract and hash pages ourselves for provenance. Candidates: Brave Search API, Tavily, Exa. Scholarly APIs such as OpenAlex or arXiv can come later as a second provider. Before choosing, verify current pricing, rate limits, and terms on **storing** results.
- **Decided 2026-12-18:** Tavily as the initial candidate, used for discovery only, after a verification gate at Phase 3 entry (ADR-010). **Still needed from you:** the account and an acceptable monthly spend.

### D-09 — LLM integration and region

- **Recommendation:**
  - Use the Bedrock **Converse API** through our own `LlmGateway`: **native structured outputs** (generally available on Bedrock for Claude models since February 2026), Pydantic validation, and per-task model routing. A forced, strict tool call is the fallback for models without structured outputs.
  - Use a stronger Claude model (candidate: a current Sonnet) for planning, gap analysis and reports, and a faster, cheaper one (candidate: a current Haiku) for claim extraction and stance classification. Current Claude models are called through inference profile IDs (`global.…` or a geography prefix); the final pair is chosen from Phase 3 measurements.
  - No LangChain chat-model wrappers. We need precise control over usage accounting, retries and budget checks, and this keeps the dependencies to the agreed stack.
  - Alternative noted in ADR-009: Anthropic's Messages API on Bedrock's newer `bedrock-mantle` endpoint. It is Claude-only, which works against the spec's "model replacement" requirement.
- **Decided 2026-12-18:** `eu-central-1` (Frankfurt) with EU geographic inference profiles, subject to the availability check at Phase 3 entry (ADR-009). The gateway design above is still awaiting approval.
- *Background:* the choice was whether model traffic may be routed outside the region. *Global* inference profiles have no price premium; *geographic* ones (`eu.`, `us.`) keep data in that geography for about 10% more.

### D-10 — Embeddings and vector storage

- **Recommendation:** pgvector as specified. **Titan Text Embeddings V2 at 1024 dimensions**, which fixes the column as `vector(1024)`. HNSW with `vector_cosine_ops`, a mandatory `project_id` filter, and the embedding model recorded per chunk. pgvector 0.8 (iterative index scans) is available on RDS PostgreSQL 17.1 and later, so the plan targets PostgreSQL 17.
- **Alternatives:** Cohere Embed on Bedrock; 512 dimensions, which is cheaper to store but loses some recall. Changing the model later means re-embedding every chunk.

### D-11 — Evidence, verification and citation integrity ★

- **Recommendation:**
  1. **Evidence** is a located passage (snapshot, character range, exact quote) with a stance (SUPPORTS / CONTRADICTS / QUALIFIES), plus directness and relevance labels. The passage a claim was extracted from is flagged `is_origin`.
  2. **Verification status** is computed by deterministic, versioned rules over the evidence. The rules count *independent origin groups*, not URLs, and take source authority into account. The LLM never assigns statuses directly, and no LLM "confidence" score is shown.
  3. **Citations** are evidence IDs only. A foreign key enforces their existence. Quotes are exact substrings, checked after normalization. References are rendered from the database. URLs in model-written text are stripped.
  4. FINDING and CONCLUSION blocks without supported evidence are downgraded to INTERPRETATION and flagged.
  5. A **report reserve** of budget and time pays for the narrative report of a run that hit a research limit. When a narrative can't be produced, a deterministic **evidence summary** is written instead (approved clarification; ADR-006 decision 8).
  6. Statuses judge whether the collected evidence is sufficient and consistent; they do not establish objective truth (approved clarification; ADR-006 decision 7).
- **Alternatives:** the LLM assigns statuses directly (unexplainable and unstable); the LLM writes citations as URLs that are then matched (risk of fabrication).

### D-12 — Service contracts ★

- **Recommendation:** add a top-level **`contracts/`** folder:
  - `messages/`, `events/`, `config/` and `report/` hold JSON Schema (2020-12) files with examples.
  - `openapi/backend-api.json` is generated by springdoc, committed, drift-checked in CI, and used to generate TypeScript types.

  Java records and Pydantic models are hand-written, and both sides validate the shared examples in contract tests. Changes must be additive within a major version; breaking changes create a new `vN`.
- **Alternatives:** contract-first OpenAPI with generated server stubs (heavier tooling); generating Java and Python models from the schemas (more build tooling, awkward generated code).

### D-13 — Local development environment

- **Recommendation:**
  - Docker Compose with PostgreSQL (pgvector image), backend, AI worker and frontend.
  - **`AI_MODE=fake` by default**: fake LLM, embeddings and search, plus a local fixture-site server. Day-to-day development needs no AWS account. Live mode uses your AWS profile for Bedrock.
  - S3 and SQS emulation: **ElasticMQ** for SQS and **moto server** for S3. Both are open source and need no account, and both services use the real AWS SDK clients against them. LocalStack is ruled out: since March 2026 it needs an account and auth token to start, and its free Community edition is archived. Fallback for S3: a filesystem `ObjectStorage` adapter.

### D-14 — AWS topology and cost posture

- **Recommendation:**
  - ECS Fargate (backend and worker; the worker scales to zero on queue depth and holds scale-in protection while it works), RDS PostgreSQL 17 (`t4g`, single-AZ in dev, stoppable), S3, SQS, CloudFront + S3 for the SPA with `/api/*` routed on the same origin to an **internal** ALB through a CloudFront VPC origin (no public load balancer, no shared-secret header).
  - **No NAT Gateway in dev:** tasks run in public subnets with public IPs. Security groups allow no inbound traffic to the worker, and backend inbound only from the ALB. NACLs block worker egress to internal VPC ranges. They cannot block the metadata and task-credential endpoints, so the application-level SSRF guard is the only control for those.
  - Separate AWS accounts for dev and prod.
  - Production networking (NAT Gateway, NAT instance or VPC endpoints) is decided before Phase 9 with a cost estimate.
  - **Strengthened on your request (2026-12-18):** layered protection of the ECS task credentials and metadata endpoints: allowlist-based SSRF guard, parsing without credentials in the environment, permissions boundaries, S3 bound to the VPC endpoint, container hardening, CloudTrail alarms, and an escalation path (ADR-012 "Credential and metadata protection"; plan SEC-09 to SEC-29).
- **Alternatives:**
  - Private subnets plus NAT Gateway in dev too (a NAT Gateway is one of the largest fixed costs of a small deployment).
  - Aurora Serverless v2 with scale to zero (deviates from "RDS PostgreSQL", has a resume delay).
  - Lambda for the worker (15-minute cap; would need Step Functions).

### D-15 — Langfuse hosting (deferred)

The options in Phase 7: (A) Langfuse Cloud (free tier; prompts and content leave AWS; choose an EU or US region); (B) self-host on AWS (several stateful components, real cost and operations work); (C) self-host only locally through a Compose profile; (D) keep only `provider_call` plus CloudWatch. **Recommendation:** D until Phase 7, then decide between A and C.

### D-16 — Roadmap and spec updates ★

Adopt the reordered roadmap in plan §12. Allow updates to `PRODUCT_SPEC.md`: §15.1 (outcome and completion reason), §21 (phase order), §12 (JUnit 6 instead of JUnit 5, if D-19 is approved), §20.1 (the `contracts/` folder, if D-12 is approved), and the D-18 clarifications. Without approval, I will keep the spec unchanged and record any differences only in ADRs.

### D-17 — Document upload path

Uploads go through the backend: multipart, 25 MB default cap (configurable), magic-byte and size validation, SHA-256, streamed to a private S3 bucket. Presigned direct-to-S3 uploads can be added if large files become common. That would require validating the object after upload.

### D-18 — Scope clarifications

| # | Clarification | Recommendation |
|---|---|---|
| a | Hypotheses (spec §4.7, §11.5) | Defer the entity. Report blocks carry `statement_type` (FINDING / INTERPRETATION / HYPOTHESIS / CONCLUSION). |
| b | Comparing executions (§5.4) | The data model supports it; the UI is post-MVP. |
| c | "Max collected sources per task = 50" | Per execution (default 50), plus a per-iteration cap (default 20). |
| d | Plan structure | Subquestions double as plan steps, with `depends_on`. |
| e | Language | English first. Store the detected language per snapshot. |
| f | Content policy | Honor robots.txt; generic User-Agent; no paywall or login bypass; store text for analysis; show quotes and snippets with a link to the original. |
| g | Deleting a cited document | Remove the file, extracted text and embeddings. Past reports keep their quotes, labeled "source deleted". |
| h | OCR for scanned PDFs | Out of MVP scope. Disclosed as `NO_TEXT`. |
| i | Default limits | **Approved 2026-12-18:** 3 iterations, 10 queries per iteration, 50 sources per execution (20 per iteration), 20 min, USD 2.00 estimated cost (hard caps: 60 min, USD 10). |

### D-19 — Baseline libraries and tooling ★

These are not new architecture; they are default choices within the agreed stack. Approve them as a batch, or name the ones you want changed.

| Area | Choice |
|---|---|
| Java | Maven; Spring Boot 4.x (supports Java 25); Web MVC with virtual threads; Spring Security; Spring Session JDBC (AWS profile); Spring Data JPA for `app`, `JdbcClient` for `research` reads; Flyway; springdoc-openapi; AWS SDK v2 (no Spring Cloud AWS); **JUnit 6** (managed by Boot 4; the spec's §12 names JUnit 5), AssertJ, Testcontainers; a JSON Schema validator for contract tests, checked for compatibility with Boot 4's Jackson 3 |
| Python | `uv`; FastAPI with uvicorn; LangGraph 1.x with `langgraph-checkpoint-postgres`; psycopg 3 with `pgvector` (no ORM); Pydantic v2 and pydantic-settings; boto3; httpx; trafilatura; pypdf (**not** PyMuPDF, which is AGPL); structlog; pytest, pytest-asyncio, testcontainers, respx, jsonschema; Hypothesis (property tests); ruff and mypy (strict). Container pinned to the newest Python minor version supported by all dependencies (≥ 3.12). |
| Frontend | Vite; React with strict TypeScript; React Router; TanStack Query; openapi-typescript and openapi-fetch; **Mantine** as the component library (approved); react-markdown without raw HTML; Vitest, React Testing Library, MSW, Playwright |
| Infrastructure | AWS CDK in TypeScript; cdk-nag; CDK assertions |
| CI/CD | GitHub Actions (the repository is on GitHub); GitHub OIDC to AWS; Dependabot |
| Conventions | Java package root `studio.sunnyart`; UUIDv7 identifiers; RFC 9457 Problem Details; JSON structured logs |

---

## Changes made in the review (2026-12-18)

A second, critical pass over the first draft, plus checks of the facts it had marked "verify". Nothing here is implemented; these are changes to the proposals.

### Design flaws fixed

| # | Problem in the first draft | Fix | Where |
|---|---|---|---|
| 1 | **Two overlapping recovery mechanisms.** SQS redelivery (up to 5 receives) and the watchdog re-enqueue (up to 2) both reacted to a crashed worker, with the same 5-minute timer, so they could race and dispatch the work twice. | The worker deletes the message once it holds the lease. The watchdog is the only recovery path, with one limit (3 re-dispatches). No visibility heartbeat. | D-03, ADR-002, plan §6.3, §8.5–8.7 |
| 2 | **Autoscaling could stop a running execution.** Scaling on visible queue messages with a minimum of 0 ignores work in progress. | Workers hold ECS task scale-in protection while they hold a lease. | ADR-012, plan §6.3, §9.3 |
| 3 | **SSE missed backend-made transitions.** `QUEUED`, cancelling a job that hasn't started, and watchdog failures are not processing events, so an open stream never saw them and never closed. | Every SSE (re)connect starts with a status snapshot, and a new snapshot is sent whenever the execution row changes. | plan §5.4, §7.4 |
| 4 | **Project deletion crossed the ownership boundary unaddressed.** The backend can't write `research` rows, and the checkpoint cleanup was placed in the backend, which can't access the `langgraph` schema. | Foreign keys with `ON DELETE CASCADE` from `research` to `app.project`; S3 cleanup by project prefix; checkpoint and event cleanup in the AI service. | D-01, ADR-004, plan §4.4, §4.6 |
| 5 | **The worker couldn't see the question.** The worker view had no question text. | Question text and parent execution id added to `app.worker_execution_v`. | plan §4.2 |
| 6 | **Deadline race.** The deadline was set by the backend projector, about a second after the worker started using it. | The worker computes the deadline from its first start; the backend copies it from the start event. | plan §4.2 |
| 7 | **Parallel LLM calls could jointly overspend the budget**, and the guard only ran between nodes. | In-process reservations per execution; the guard (budget, time, cancellation, lease) runs before every provider call and every node. | plan §6.4, §6.6 |
| 8 | **The network defence was overstated.** NACLs do not filter traffic to the metadata and ECS task-credential endpoints. | Documented the limit; the application-level SSRF guard is the only control for those addresses. | ADR-012, SEC-12 |
| 9 | **Inconsistent enums.** `CANCELLED` was a completion reason in one list but not the other, and `CRITERIA_MET` vs `SUFFICIENT_EVIDENCE` had no operational difference. | One reason list with a fixed outcome per reason, mapped to spec §6.4. | D-05, ADR-005, plan §4.5 |
| 10 | **Contradiction about unverified quotes.** The ADR said they are discarded; the schema stored them with a flag. | Unverified quotes are never stored; a claim whose origin quote fails is dropped. | ADR-006, plan §4.3 |
| 11 | **S3 was needed in Phase 3 but only planned for Phase 5.** | `ObjectStorage` and the local S3 emulator move to Phase 3. | plan Phase 3 |
| 12 | **DoD item 11 (unresolved questions) had no producer before Phase 6.** | The report's *Unresolved Questions* section is filled deterministically from Phase 3. | plan §6.7 |

### Recommendations changed by verified facts

| Topic | Fact checked | Change |
|---|---|---|
| Local AWS emulation (D-13) | Since March 2026 LocalStack needs an account and auth token; its Community edition is archived. | ElasticMQ for SQS and moto server for S3. |
| Structured output (D-09) | Bedrock has offered native JSON-schema structured outputs for Claude since February 2026. Current Claude models need inference profile IDs. | Native structured outputs first, forced tool use as fallback; inference profiles; new region and data-residency question (Appendix A-2). |
| API edge (D-14) | CloudFront VPC origins can reach an internal ALB in a private subnet. | Internal ALB through a VPC origin instead of a public ALB with a shared-secret header. |
| Java stack (D-19) | Spring Boot 4.0 supports Java 25, and it manages JUnit 6 and Jackson 3. | JUnit 6 instead of the spec's JUnit 5; Jackson 3 compatibility check for libraries. |
| pgvector (D-10) | RDS has offered pgvector 0.8.0 since November 2024 (PostgreSQL 17.1+). | Target RDS PostgreSQL 17; no longer an open question. |

### Smaller changes

- Phase 3 is split into milestones 3a (real plan and sources) and 3b (claims, statuses, cited report), because it was the largest phase. Migrations renumbered accordingly.
- Spring Session JDBC on AWS from the start, so deployments don't log users out (D-07).
- `provider_call.model_params` added for spec §9.4 reproducibility; `job_run.heartbeat_at` removed as redundant.
- Event sequence ordering now explicitly relies on the `job_run` row lock; checkpoint writes by a stale worker recorded as a Phase 2 test item (R-07).
- Wording fixes: virtual threads don't make SSE cheaper (servlet async already does); Converse is authorized by `bedrock:InvokeModel`.

### Still unverified

- Mermaid diagrams have not been rendered; they need a check on GitHub or in an IDE preview.
- Titan Text Embeddings V2 and the chosen Claude models in your region (needs the region first).
- Bedrock's current data-use terms (Phase 3).
- moto server's S3 fidelity for our use (Phase 3) and CloudFront VPC origins with long-lived SSE (Phase 8).
