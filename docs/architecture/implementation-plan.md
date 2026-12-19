# Sunny Art — Architecture Review and Implementation Plan

**Status:** The nine starred decisions (D-01, D-02, D-03, D-05, D-07, D-11, D-12, D-16, D-19) were approved on 2026-12-18 with clarifications, which are written into this plan. Your inputs on D-08, D-09 and D-18 (limits) are recorded. D-04 and D-13 were approved on 2026-12-19. The other decisions are still open (see the decision record). Nothing described here is implemented yet.
**Date:** 2026-12-18
**Inputs:** `CLAUDE.md`, `README.md`, `docs/PRODUCT_SPEC.md` (v1.0)
**Decisions that need your approval:** [`decisions-for-approval.md`](decisions-for-approval.md) (D-01 to D-19). Supporting ADRs, all with status *Proposed*, are in [`decisions/`](decisions/).
**Revision:** revised after a self-review on 2026-12-18. What changed and why is listed in [`decisions-for-approval.md` → Changes made in the review](decisions-for-approval.md#changes-made-in-the-review-2026-12-18).

Sections 1–12 follow the requested structure. `D-xx` refers to an entry in `decisions-for-approval.md`, `G-xx` to a gap (§1.2), and `R-xx` to a risk (§1.3). Where the plan depends on a decision that is still open, it uses the recommended option. Each decision entry lists the sections that change if you choose differently.

---

## Table of Contents

1. [Architecture review and identified gaps](#1-architecture-review-and-identified-gaps)
2. [Proposed system architecture](#2-proposed-system-architecture)
3. [Service boundaries and responsibilities](#3-service-boundaries-and-responsibilities)
4. [Initial domain model and database entities](#4-initial-domain-model-and-database-entities)
5. [Java backend implementation plan](#5-java-backend-implementation-plan)
6. [Python AI service and LangGraph implementation plan](#6-python-ai-service-and-langgraph-implementation-plan)
7. [Frontend implementation plan](#7-frontend-implementation-plan)
8. [Asynchronous messaging and execution lifecycle](#8-asynchronous-messaging-and-execution-lifecycle)
9. [AWS infrastructure implementation plan](#9-aws-infrastructure-implementation-plan)
10. [Testing and evaluation strategy](#10-testing-and-evaluation-strategy)
11. [Security requirements](#11-security-requirements)
12. [Phased implementation roadmap](#12-phased-implementation-roadmap)
- [Appendix A — Open questions (inputs needed from you)](#appendix-a--open-questions-inputs-needed-from-you)
- [Appendix B — Documents produced in Phase 0](#appendix-b--documents-produced-in-phase-0)

---

## 1. Architecture review and identified gaps

### 1.1 What the specification gets right (keep as is)

- **A clear split of responsibilities.** Java owns the business lifecycle and Python owns AI processing. This puts each language where it is strongest: Spring for transactional business logic, and the Python ecosystem for LLM work.
- **PostgreSQL as the single source of truth**, with pgvector instead of a second datastore. This removes a whole class of consistency problems for the MVP.
- **Bounded autonomy.** Explicit iteration, query, source, time, token and cost limits.
- **Deterministic code wherever possible** (§23.3). Status transitions, budgets and citation validation are kept out of LLM hands.
- **Reliability concerns named up front.** The spec calls out the outbox, DLQs, idempotency and cancellation before any code exists.
- **Honest non-goals.** No general-purpose scientist, no arbitrary code execution, no enterprise multi-tenancy.

### 1.2 Gaps and ambiguities

| # | Area | Gap or ambiguity | Why it matters | Proposed resolution | Decision |
|---|---|---|---|---|---|
| G-01 | Persistence boundary | The spec lists "Persistence" under Java (§11.2). It also requires Python to persist intermediate workflow results, embeddings and RAG data (§6.1, §8.3, §23.5), but never says whether Python writes to PostgreSQL. | This is the most consequential boundary question. It determines migrations, coupling, payload sizes and recovery. | Use one database with **schema-level ownership**. Python is the only writer of research artifacts, and Java reads them read-only. Flyway in the backend is the only migration owner. | D-01 |
| G-02 | Return channel | Only Java→Python dispatch is defined (SQS). Nothing says how status, progress and completion get back to Java. | Without a return channel, Java cannot own the lifecycle. | Python writes **processing events to a table in the same transaction as the artifacts**, and Java polls and projects them. | D-02 |
| G-03 | Incomplete outcome | §6.4 and §15.4 require distinguishing incomplete from successful completion, but the status list has no such state. | Reports and the UI would misrepresent partial research. | Keep the 6 lifecycle statuses. Add `outcome` (COMPLETE/INCOMPLETE) and `completion_reason`. | D-05 |
| G-04 | Plan review | The DoD lists "receive a plan" *before* "start execution" (§22), but §5.2 generates the plan *inside* the execution. | This decides whether a human approval gate exists, which adds a status and UX. | No gate in the MVP. The plan is shown as soon as it is persisted. The graph is designed so an interrupt can be added later. | D-06 |
| G-05 | Authentication timing | Auth is scheduled for Phase 9, yet user-level isolation is required throughout. Cognito is listed only as a "future addition". | Retrofitting ownership checks is error-prone, and isolation tests must exist from the start. | Add `owner_id` scoping and authorization tests from Phase 1, using dev-only login locally. Cognito comes with the AWS phase. | D-07 |
| G-06 | SSE and authentication | Browser `EventSource` cannot send `Authorization` headers. | A bearer-token SPA would need workarounds such as tokens in query strings, which leak into logs. | Use a backend-for-frontend (BFF) with a same-origin HttpOnly session cookie. | D-07 |
| G-07 | Search provider | "Configurable search providers" is required, but none is named. | The vertical slice cannot start without one. It has cost and terms-of-service implications. | You pick one web provider. A fake provider is used for tests and local development. | D-08 |
| G-08 | Models | No LLM or embedding models are named. The embedding dimension fixes the `vector(n)` column. | This affects schema, cost and quality. | Use the Bedrock Converse API behind a thin gateway with per-task model routing. Use a fixed embedding model and dimension. | D-09, D-10 |
| G-09 | Claim vs evidence | A claim is "extracted from a source" (§4.5), and evidence "supports a claim" with provenance (§4.6). Is the passage a claim was extracted from also its evidence? How is corroboration counted? | Without this, "Supported" is undefined and circular. | Evidence = a located passage plus a stance. The passage a claim came from is flagged `is_origin`. Corroboration is counted per **independent origin group**. | D-11 |
| G-10 | Who assigns verification status | The spec doesn't say whether the LLM assigns statuses or rules do. | If an LLM assigns them, statuses are unexplainable and unstable. | The LLM labels stance and quality of each piece of evidence. **Deterministic, versioned rules** compute the status. | D-11 |
| G-11 | Source identity vs versions | The same URL can be retrieved by several executions with different content. "Never overwrite history" (§5.4, §9.3) applies. | Reproducibility and deduplication both depend on this. | A project-level `source` plus an immutable `source_snapshot` (content hash), linked to executions. | D-01 |
| G-12 | "Max sources per task = 50" | "Task" is undefined. It could mean the execution or a plan step. | Limits must be enforceable and testable. | Interpret it as **per execution**, plus a per-iteration cap. | D-18 |
| G-13 | Hypotheses | Hypotheses are listed in the data model (§11.5), but no workflow stage produces them and they are not in the DoD. | Building an entity with no producer is premature. | Defer the `hypothesis` entity. Report blocks carry `statement_type` (FINDING / INTERPRETATION / HYPOTHESIS / CONCLUSION). | D-18 |
| G-14 | Comparing executions | §5.4 mentions comparison, but it is not in the DoD. | Scope control. | The data model supports it; the UI is deferred past the MVP. | D-18 |
| G-15 | Workflow checkpoints | Worker recovery requires persisted graph state, but the LangGraph Postgres checkpointer creates and migrates its own tables. | This conflicts with having a single migration owner. | Give the checkpointer a dedicated `langgraph` schema, owned by the library (a documented exception). | D-04 |
| G-16 | Long jobs on SQS | Executions run for minutes. SQS redelivers when the visibility timeout expires, and duplicates are normal with standard queues. | Two workers could run the same execution. | A database lease with a fencing token, deleting the message once the lease is held, one watchdog-based recovery path, idempotent writes and conditional transitions. | D-03 |
| G-17 | Budget exhaustion vs report | The spec requires a final report even when the budget runs out (§6.4). If the budget is fully spent, no report can be generated. | Incomplete runs would end with no output. | Hold back a **report reserve** (share of cost, tokens and time) that only the report stage may spend. | D-11 |
| G-18 | Cost accuracy | Provider prices change, and costs are computed by us. | Cost figures could silently drift. | A versioned price catalogue. Each call records the catalogue version, and the UI labels costs "estimated". | — |
| G-19 | Langfuse hosting | Langfuse is required, but self-hosting needs several stateful components. The cloud option sends prompts and content to a third party. | Cost, operations and privacy. | Defer to Phase 7, then choose. Use the `provider_call` table plus logs until then. | D-15 |
| G-20 | Local AWS emulation | "LocalStack where practical" (§20.2). Since March 2026 LocalStack requires an account and auth token to start, and its free Community edition is archived. | Local setup must be free, account-free and reproducible, including in CI. | Don't use LocalStack. Use ElasticMQ for SQS and moto server for S3, both open source. The default local mode uses fake AI providers, so no AWS is needed. | D-13 |
| G-21 | Content rights | "Retrieve content where permitted" (§8.2) is undefined: robots.txt, paywalls, storing third-party text. | Legal and reputational risk. | Honor robots.txt, never bypass paywalls, store text for analysis only, and show quotes and snippets with a link to the original. | D-18 |
| G-22 | Deletion and retention | No rules for deleting projects or documents, S3 objects, checkpoints or traces. | Privacy, and cost of orphaned data. | Hard delete with asynchronous object cleanup and a checkpoint retention window. Semantics for cited documents are in D-18. | D-18 |
| G-23 | Language | Language support is unspecified. | Affects prompts, extraction and evaluation. | English first for the MVP. Store the detected language per snapshot. | D-18 |
| G-24 | Per-user limits | Usage limits are scheduled for Phase 9, but spending starts with the first LLM call. | Runaway cost during development. | Per-execution budgets from Phase 3. Per-user concurrency limits from Phase 2 and daily caps from Phase 6. | D-16 |
| G-25 | API contract location | "Schemas must be defined separately" (§13.1), but the spec gives no location or approach. | Contract drift between services. | A top-level `contracts/` folder: JSON Schema for messages and events, and a committed OpenAPI file for the backend API. | D-12 |
| G-26 | Roadmap shape | Spec §21 is horizontal (planning → evidence → RAG → reports → auth). README and this task ask for a vertical slice first. | Integration risk would surface late. | Reordered roadmap (§12). | D-16 |
| G-27 | Upload path | The spec doesn't say whether uploads go through the backend or straight to S3 (presigned). | Validation, security, complexity. | Through the backend for the MVP (multipart, size cap). | D-17 |
| G-28 | Plan structure | The spec names subquestions, steps *and* dependencies between steps (§4.3). | Two overlapping concepts. | In the MVP, subquestions *are* the steps, with `depends_on`. | D-18 |
| G-29 | Repository hygiene | There is no `.gitignore`. `.idea/` and `*.iml` are untracked. | Accidental commits of IDE or secret files. | Add in Phase 0. | — |

### 1.3 Key risks

| # | Risk | Likelihood | Impact | Mitigation | Phase |
|---|---|---|---|---|---|
| R-01 | Research quality is not useful (shallow claims, weak verification) | High | High | Seed the benchmark in Phase 3, not Phase 8. Use deterministic citation checks and human review of samples. | 3, 7 |
| R-02 | LLM cost overruns or runaway loops | Medium | High | Budget guard before *every* call, hard caps in the backend, fake providers in dev and CI, per-user caps, AWS Budgets. | 2–6, 8 |
| R-03 | Fabricated citations or quotes | Medium | High | Citations reference internal IDs only. Quotes must be exact substrings of stored text. References are rendered from the database, and citations are foreign-key-backed. | 3 |
| R-04 | Prompt injection through retrieved content | High | Medium | No tools in nodes that process content, structured outputs, content delimiting, the SSRF guard on every URL, and injection fixtures in tests. | 3+ |
| R-05 | SSRF through the fetcher, including theft of task credentials | Medium | High | Allowlist-based guard with DNS pinning and redirect re-checks (SEC-09), parsing without credentials (SEC-25), least-privilege roles with boundaries and VPC-bound S3 access (SEC-18, SEC-26), network egress controls, detection (SEC-28). | 3, 8 |
| R-06 | Coupling through the shared schema | Medium | Medium | Schema ownership, DB roles, a documented contract, a schema-drift test in CI. | 1+ |
| R-07 | Duplicate or concurrent processing of one execution | Medium | Medium | Lease with fencing, idempotent upserts, conditional transitions, unique event sequence, a lease check before every node. Checkpoint writes sit outside the fenced transactions, so a stale worker could still write one checkpoint; Phase 2 tests this and, if needed, wraps the saver with the lease check. | 2 |
| R-08 | Version incompatibilities (Java 25 / Spring Boot / AWS libraries / Python dependencies) | Medium | Medium | Verify at the start of Phase 1, pin versions, prefer AWS SDK v2 directly over wrapper frameworks. | 1 |
| R-09 | Search provider pricing, limits or terms change | Medium | Medium | Provider interface, fake provider, room to add a second provider. | 3 |
| R-10 | Web extraction fails (JavaScript-heavy sites, paywalls, scanned PDFs) | High | Medium | Record failures as data, skip the source, disclose the limitation in the report. No headless browser and no OCR in the MVP. | 3, 5 |
| R-11 | Source-independence detection is hard | High | Medium | MVP heuristics only (exact and near duplicates, same site, canonical links). Disclose the limitation. | 4 |
| R-12 | Scope creep from the long-term vision (math engine) | Medium | Medium | Only the domain *seam* goes into the MVP (§2.4). | All |
| R-13 | One developer across three languages plus infrastructure | High | Medium | Vertical slice, minimal infrastructure, AWS only after the slice works locally. | All |
| R-14 | Fixed AWS costs (NAT, ALB, RDS) | Medium | Medium | Cost posture in D-14, a stoppable dev environment, budgets and alerts. | 8 |
| R-15 | SSE through proxies (idle timeouts, buffering) | Medium | Low | Heartbeat comments every 15 s, polling fallback. | 2, 8 |

---

## 2. Proposed system architecture

Moved to [overview.md](overview.md) in Phase 0.

---

## 3. Service boundaries and responsibilities

Moved to [service-boundaries.md](service-boundaries.md) in Phase 0.

---

## 4. Initial domain model and database entities

Moved to [data-model.md](data-model.md) in Phase 0.

---

## 5. Java backend implementation plan

### 5.1 Technology baseline (approved, D-19)

Java 25, Spring Boot 4.x (the latest GA release at implementation time; Boot 4.0 supports Java 25 on a Java 17 baseline), Maven, Spring Web MVC with **virtual threads** (`spring.threads.virtual.enabled=true`, which keeps the blocking JDBC and SQS code simple; open SSE connections use servlet async and hold no thread either way), Spring Security, Spring Data JPA (Hibernate) for `app` aggregates, `JdbcClient` with records for read models of the `research` schema, Flyway, Jakarta Validation, springdoc-openapi, AWS SDK for Java v2 (SQS, S3), JUnit, AssertJ, Testcontainers, and a JSON Schema validator for contract tests.

Two version facts to plan for: Spring Boot 4 manages **JUnit 6** (the spec's §12 says JUnit 5; the test API is largely the same) and **Jackson 3**, whose packages moved from `com.fasterxml.jackson` to `tools.jackson`. Libraries that still depend on Jackson 2, such as some JSON Schema validators, can coexist because the packages differ, but each one is checked on day 1 of Phase 1 (D-19).

Two choices are deliberate here:

- **JdbcClient for `research` reads, not JPA.** Those tables belong to Python. Read-only SQL mapped to records makes accidental writes impossible and keeps the queries explicit.
- **The AWS SDK directly, not Spring Cloud AWS.** The backend only *sends* SQS messages and puts or gets S3 objects (D-02 removes the need for an SQS listener). That avoids a framework-compatibility dependency on new Spring Boot versions (R-08).

### 5.2 Package layout (feature-first)

```text
backend/src/main/java/studio/sunnyart/
├── SunnyArtApplication.java
├── common/          # ProblemDetail error handling, ids, clock, pagination
├── security/        # SecurityConfig, CurrentUser, LocalDevAuthConfig, OidcAuthConfig (Phase 8)
├── user/
├── project/         # api/ application/ domain/ infrastructure/
├── research/        # execution lifecycle: api/ application/ (ExecutionService,
│                    # ExecutionConfigFactory) domain/ (ResearchExecution,
│                    # ExecutionStateMachine, enums) infrastructure/
├── results/         # read models over research schema: plans, sources, claims,
│                    # evidence, reports (JdbcClient queries + DTOs)
├── document/        # upload validation, S3 storage, metadata
├── messaging/       # OutboxMessage, OutboxWriter, OutboxRelay, SqsPublisher
├── events/          # ProcessingEventProjector, EventPoller, SseHub, event DTO mapping
├── usage/           # usage aggregation, per-user limits
└── ops/             # ExecutionWatchdog, outbox purge, S3 prefix cleanup after project deletion
backend/src/main/resources/
├── application.yml, application-local.yml, application-aws.yml
└── db/migration/V1__app_core.sql, V2__execution_lifecycle.sql, ...
```

Each feature keeps `api` (controllers, DTOs), `application` (use cases, transactions), `domain` (entities, rules) and `infrastructure` (repositories, adapters). If a feature stays trivial, its packages are flattened so there are no empty layers.

### 5.3 REST API v1 (initial)

| Method and path | Purpose | Phase |
|---|---|---|
| `GET /api/v1/me` | Current user | 1 |
| `GET, POST /api/v1/projects` | List or create projects | 1 |
| `GET, PATCH, DELETE /api/v1/projects/{projectId}` | Project details, update, delete | 1 |
| `GET /api/v1/projects/{projectId}/questions` | Research questions | 2 |
| `POST /api/v1/projects/{projectId}/research` | Start an execution (`question` or `questionId`, optional `parentExecutionId`, `limits`) → `202` | 2 |
| `GET /api/v1/projects/{projectId}/research` | Execution history | 2 |
| `GET /api/v1/research/{researchId}` | Execution details (status, stage, outcome, totals, config) | 2 |
| `GET /api/v1/research/{researchId}/status` | Lightweight status for polling | 2 |
| `GET /api/v1/research/{researchId}/events` | SSE stream (`text/event-stream`, `Last-Event-ID`). With `Accept: application/json` and `?after=<seq>` it returns a page of events instead (polling fallback). | 2 |
| `POST /api/v1/research/{researchId}/cancel` | Request cancellation | 2 |
| `GET /api/v1/research/{researchId}/plan` | Plan with revisions | 3 |
| `GET /api/v1/research/{researchId}/sources` | Sources used by the execution | 3 |
| `GET /api/v1/research/{researchId}/claims` | Claims with status, filterable | 3 |
| `GET /api/v1/claims/{claimId}` | Claim with evidence and quotes | 3 |
| `GET /api/v1/research/{researchId}/report` | Latest report version | 3 |
| `GET /api/v1/research/{researchId}/usage` | Provider calls and cost breakdown | 3 |
| `GET /api/v1/projects/{projectId}/sources`, `GET /api/v1/sources/{sourceId}` | Source explorer | 4 |
| `GET, POST /api/v1/projects/{projectId}/documents` | List documents or upload (multipart) | 5 |
| `GET, DELETE /api/v1/documents/{documentId}`, `GET .../content` | Metadata, delete, authorized download | 5 |
| `GET /api/v1/usage?from=&to=` | Usage per period | 6 |

Errors use RFC 9457 Problem Details (`ProblemDetail`). Lists use cursor pagination. `/actuator/health` is reachable only internally or by the load balancer.

### 5.4 Key backend components

- **Authorization pattern:** every application service resolves `CurrentUser`, and every repository lookup is keyed by `(id, ownerId)` or joins on the owner. A resource that is missing *or belongs to someone else* returns `404`, so its existence isn't revealed.
- **ExecutionConfigFactory:** builds the config from system defaults, then user overrides, then clamps to hard caps from `sunny.research.limits.*`. Validates it against the `ExecutionConfig` v1 schema and snapshots it into the execution row.
- **ExecutionStateMachine:** an explicit transition table (§8.3) with conditional updates (`WHERE status IN (...)`). Invalid transitions are logged and ignored, never thrown into the projector loop.
- **OutboxRelay:** a scheduled task (every 1 s). It selects unpublished rows with `FOR UPDATE SKIP LOCKED LIMIT 20`, sends them to SQS with message attributes (`messageType`, `messageVersion`, `correlationId`), marks them published, and backs off exponentially on failure.
- **ProcessingEventProjector:** every 1 s, for active subjects (executions and documents not yet terminal), reads events with `seq > last_event_seq`. It applies the state machine, stage and totals (each event's effect is listed in §8.8), then advances `last_event_seq` in the same transaction.
- **SseHub:** `SseEmitter` per subscriber. On every connect or reconnect it first sends a **`snapshot` event** with the execution's current status, stage, outcome and totals. It then replays processing events after `Last-Event-ID` and streams new USER-audience events, mapped to public DTOs, from a per-instance poller. Whenever the execution row's `version` changes, it sends a fresh snapshot. The snapshot matters because some transitions are made by the backend itself (`QUEUED`, cancelling a job that hasn't started, watchdog `FAILED`) and never appear in `research.processing_event`. Heartbeat comments every 15 s. The stream closes once a snapshot shows a terminal status.
- **ExecutionWatchdog** (the only recovery mechanism; see §8.5). Every 60 s it handles:
  - `PENDING` too long: alert, because the outbox relay is stuck.
  - `QUEUED` past the queue timeout: `FAILED` (`QUEUE_TIMEOUT`).
  - `RUNNING` whose latest `job_run` has an expired lease (worker lost) or was released (graceful shutdown): **re-dispatch** through the outbox while fewer than 4 attempts exist (1 initial + 3 retries, §8.5 rule 3). After that: `FAILED` (`WORKER_LOST`).
  - `RUNNING` past the deadline plus grace: `FAILED` (`TIMEOUT`).
  - Cancellation not acknowledged within grace: force `CANCELLED`.
  - Documents in `QUEUED` or `PROCESSING` follow the same rules (re-dispatch, then `FAILED` with `INTERNAL_ERROR`), counting `INGESTION` attempts. Documents stuck in `DELETING` are re-dispatched while fewer than 4 `DELETION` attempts exist, then raise an alarm (§8.8).
- **Per-user limits:** at most N concurrent executions per user from Phase 2. A daily estimated-cost cap from Phase 6.

### 5.5 Configuration and profiles

- `local`: dev login (seeded users), local emulators, fake mode.
- `test`: Testcontainers.
- `aws`: OIDC login (Cognito), sessions stored with Spring Session JDBC in PostgreSQL (so deployments and task restarts don't log users out), real AWS endpoints, secrets from Secrets Manager.

A startup guard **fails fast** if the dev-auth beans are active together with the `aws` profile.

---

## 6. Python AI service and LangGraph implementation plan

Moved in Phase 0: §6.1–6.5 and §6.8–6.10 to [ai-service-design.md](ai-service-design.md), §6.6–6.7 (graph, policies, report production) to [research-workflow.md](research-workflow.md).

---

## 7. Frontend implementation plan

### 7.1 Technology baseline (approved, D-19)

React with TypeScript (`strict`, `noUncheckedIndexedAccess`), Vite, React Router, TanStack Query (server state), `openapi-typescript` plus `openapi-fetch` (types generated from `contracts/openapi/backend-api.json`), Mantine as the component library (approved in D-19), and `react-markdown` *without* raw HTML (only if Markdown is needed). Testing: Vitest, React Testing Library, MSW and Playwright.

### 7.2 Structure

```text
frontend/src/
├── app/            # router, providers (QueryClient, theme), layout, auth guard
├── api/            # generated schema types, client (CSRF header, error mapping), query keys
├── features/
│   ├── projects/   # list, create, workspace
│   ├── research/   # StartResearchForm, ExecutionView, ExecutionTimeline, useExecutionEvents
│   ├── plans/      # PlanView (subquestions, revisions, status)
│   ├── sources/    # SourceList, SourceExplorer (Phase 4)
│   ├── evidence/   # ClaimList, EvidenceDrawer, EvidenceExplorer (Phase 4)
│   ├── reports/    # ReportViewer, CitationChip, ReferenceList
│   ├── documents/  # DocumentsPanel, UploadButton (Phase 5)
│   └── usage/      # UsageSummary, UsagePage
├── components/     # shared presentational components (StatusBadge, EmptyState, ErrorState)
└── lib/            # formatting, sse helpers
```

### 7.3 Screens by phase

| Phase | Screens |
|---|---|
| 1 | Login (dev), Projects list and create, Project workspace (empty sections) |
| 2 | Start research form, Execution view (status, stage, live timeline, cancel), Executions list |
| 3 | Plan view, Sources list, Claims with verification statuses, Report viewer v1 (sections, citation chips → evidence drawer with quote, source and link), usage summary, incomplete-outcome banner |
| 4 | Source explorer, Evidence explorer (filter by status, independence groups, contradictions), navigation from report to evidence |
| 5 | Documents panel (upload, status, errors, delete), documents as cited sources with page numbers |
| 6 | Iteration timeline and plan revisions, completion-reason explanation, limits form, follow-up question |
| 7 | Dashboard (recent projects and executions), Settings and Usage |

### 7.4 Progress updates (`useExecutionEvents`)

- `new EventSource('/api/v1/research/{id}/events')` on the same origin, so the session cookie is sent automatically.
- The first event on every (re)connect is a `snapshot` of the execution, which replaces the cached execution state. Each later typed event updates the TanStack Query cache.
- The stream closes when a snapshot shows a terminal status.
- `EventSource` reconnects natively with `Last-Event-ID`. After N consecutive errors, the hook switches to polling `/status` and `/events?after=`.

### 7.5 Report rendering

- The report is structured JSON (`ReportDocument` v1) rendered by components. It is **never** model-written HTML, and there is no `dangerouslySetInnerHTML`.
- Each block shows its `statement_type`. INTERPRETATION and HYPOTHESIS blocks are visually distinct.
- Citation chips open the evidence drawer: exact quote, stance, verification status and explanation, source title from the database, retrieval date, and a link to the original (`rel="noopener noreferrer nofollow"`).
- Verification statuses are labeled as judgments about the collected evidence ("Supported by collected evidence"), never as truth (§6.7).
- An evidence summary is shown with a clear banner that explains why there is no narrative report.
- The References section is built from database metadata.

### 7.6 States

Every data view handles loading (skeletons), errors (Problem Details title, retry), empty states (with the next action), and partial results (an INCOMPLETE banner with the reason).

---

## 8. Asynchronous messaging and execution lifecycle

Moved to [messaging.md](messaging.md) in Phase 0.

---

## 9. AWS infrastructure implementation plan

> No AWS resource is created without your explicit approval (CLAUDE.md §13). CDK code can be written and tested with `cdk synth` and assertion tests at no cost. Before the first `cdk deploy`, an itemized cost estimate is presented for approval.

### 9.1 Principles

- Infrastructure is code (CDK in TypeScript, matching the spec's `infrastructure/bin, lib, package.json`) and contains no business logic.
- Stateful and stateless resources live in separate stacks. Production stateful resources use `RemovalPolicy.RETAIN` and deletion protection.
- Least-privilege IAM per service. No long-lived credentials (GitHub OIDC for CI).
- Cost-conscious defaults: no always-on resources that aren't needed, budgets and alerts, tags on everything.

### 9.2 Environments and accounts

Region: `eu-central-1` (Frankfurt), following your D-09 input; the CloudFront certificate must still be issued in `us-east-1`. Use `dev` and `prod` environments. **Recommended:** separate AWS accounts under AWS Organizations, which isolates blast radius and billing at no extra cost. **Alternative:** one account with environment prefixes and strict tagging (D-14).

### 9.3 CDK application structure

```text
infrastructure/
├── bin/sunny-art.ts            # app entry; env from context (dev|prod)
├── lib/
│   ├── config.ts               # per-environment settings (sizes, counts, retention)
│   ├── network-stack.ts
│   ├── data-stack.ts           # RDS, S3 buckets (stateful)
│   ├── messaging-stack.ts      # SQS + DLQs
│   ├── auth-stack.ts           # Cognito (pending D-07)
│   ├── compute-stack.ts        # ECS cluster, Fargate services, ALB, ECR
│   ├── frontend-stack.ts       # S3 + CloudFront (+ /api/* behavior)
│   ├── observability-stack.ts  # log groups, alarms, dashboard, AWS Budgets
│   └── ci-stack.ts             # GitHub OIDC provider + deploy role
├── test/*.test.ts              # assertions + cdk-nag
└── package.json, cdk.json, tsconfig.json
```

| Stack | Resources | Notes |
|---|---|---|
| Network | VPC across 2 AZs. Public subnets for Fargate tasks in dev, with **dedicated subnets for the worker**. Private subnets with no internet route for the internal ALB and RDS. S3 gateway endpoint. | No NAT Gateway in dev (D-14). The worker subnets' NACL denies egress to the VPC CIDR except RDS on 5432, so an SSRF bug cannot reach other services in the VPC. **Limit:** NACLs and security groups do not filter traffic to Amazon DNS or to the metadata and ECS task-credential endpoints (`169.254.169.254`, `169.254.170.2`), so those are protected only by the application-level SSRF guard (SEC-09, SEC-12). |
| Data | RDS PostgreSQL 17 (pgvector 0.8.0 is available on RDS from 17.1 and 16.5), `db.t4g` class, single-AZ in dev, encrypted, 7-day backups, RDS-managed master secret. S3 buckets `documents` and `artifacts`, private, Block Public Access, SSE-S3 or KMS, versioning in prod, lifecycle rules. | DB roles (`sunny_migrator`, `sunny_backend`, `sunny_ai`) are created by a bootstrap task. Their credentials live in Secrets Manager. |
| Messaging | `research-jobs`, `ingestion-jobs` and their DLQs; SSE-SQS encryption; redrive policy | DLQ depth > 0 alarm. |
| Auth | Cognito user pool, app client (confidential, for the backend BFF), Hosted UI domain | Pending D-07. |
| Compute | ECS cluster; Fargate services `backend` (behind the ALB) and `ai-worker` (no inbound); ECR repositories; an **internal** ALB reached only through a CloudFront VPC origin, with a security group that allows only the CloudFront managed prefix list | Worker autoscaling: scale out on queue depth, minimum 0 in dev. Workers hold ECS task scale-in protection while they hold a lease, so scaling in never stops a running execution. ALB idle timeout raised for SSE, plus heartbeats. Each task in a public subnet has a public IPv4 address, which AWS bills hourly (small, but in the cost estimate). |
| Frontend | S3 (Origin Access Control) and CloudFront. Default behavior: SPA. `/api/*` goes to the internal ALB through the VPC origin, with caching disabled and all headers and cookies forwarded. | Same origin for cookies and SSE. The ALB has no public endpoint, so no shared-secret header is needed. ACM certificate in us-east-1 for `sunny-art.studio`. |
| Observability | Log groups with retention, alarms (DLQ, 5xx, task restarts, RDS CPU and storage, queue age), dashboard, AWS Budgets (monthly cost alerts at 50/80/100%), Bedrock usage alarm | |
| CI | GitHub OIDC identity provider, deploy role restricted to the repository and environment | |

**Why ECS Fargate and not Lambda for the worker:** executions can exceed Lambda's 15-minute maximum, and a Lambda version would need Step Functions orchestration. Fargate runs the same container locally and in the cloud.

### 9.4 IAM matrix (task roles)

| Role | Permissions |
|---|---|
| `backend-task` | `sqs:SendMessage` (both job queues); S3 `PutObject` and `GetObject` on `documents/*`; S3 `DeleteObject` and `ListBucket` (by project prefix) on `documents/*` and `artifacts/*` for project and document deletion; `secretsmanager:GetSecretValue` (its DB secrets, Cognito client secret) |
| `ai-worker-task` | SQS `ReceiveMessage`, `DeleteMessage` (both queues); S3 `GetObject` on `documents/*`, `PutObject` and `GetObject` on `artifacts/*`; `bedrock:InvokeModel` (which also authorizes Converse) **restricted to the approved inference-profile ARNs and the foundation-model ARNs they route to**; `secretsmanager:GetSecretValue` (its DB secret, search API key, optional Langfuse keys); `ecs:UpdateTaskProtection` on its own tasks (scale-in protection) |
| `backend-exec`, `ai-worker-exec` (task execution roles) | Pull from their own ECR repository, write to their own log group, read only the secrets injected into that container. Not usable by application code. |
| `deploy-role` (CI) | CDK deploy permissions through the bootstrap roles, restricted to the repository and environment |

Both task roles carry a permissions boundary (SEC-18). The `documents` and `artifacts` buckets only accept requests through the VPC's S3 gateway endpoint (SEC-26). With EU geographic inference profiles (D-09), the Bedrock statement must list the foundation-model ARNs in every EU region the profile can route to.

### 9.5 CI/CD

- **Pull requests:** build, tests (all three services, plus contracts), CDK `synth` and assertion tests, cdk-nag, container image scan.
- **Merging to `main`:** build and push images to ECR (tagged with the git SHA). Deploying to `dev` is a manual workflow gated by a GitHub Environment approval. Production uses a separate environment with required reviewers.
- **Migrations:** the backend runs Flyway at startup (a single instance in the MVP). The worker's readiness check waits until `flyway_schema_history` reaches the expected minimum version.

### 9.6 Cost controls

AWS Budgets per account with email alerts. Mandatory tags (`project=sunny-art`, `env`, `service`). The dev environment can scale the backend to 0 tasks and **stop the RDS instance** (AWS restarts a stopped instance automatically after 7 days). The worker scales to 0 when the queue is empty. Per-execution and per-user LLM caps (§6.7, §5.4). A documented `cdk destroy` procedure for dev, run only with your approval.

---

## 10. Testing and evaluation strategy

### 10.1 Test pyramid by component

| Level | Backend (Java) | AI service (Python) | Frontend |
|---|---|---|---|
| Unit | State machine, config factory, limits, mappers, watchdog rules (fixed `Clock`) | Budget guard, iteration policy, verification rules, citation and quote validators, SSRF guard, chunker, normalizer, pricing | Components with React Testing Library, hooks (`useExecutionEvents` with a mock EventSource) |
| Slice | `@WebMvcTest` controllers, including security (401, 403 CSRF, 404 for another user's resources) | Node functions with the fake LLM and fake search | Pages with MSW |
| Integration | Testcontainers PostgreSQL: repositories, Flyway, outbox relay with the SQS emulator, projector, SSE | Testcontainers PostgreSQL with pgvector: repositories, retriever isolation, lease and fencing, checkpoint resume; SQS emulator consumer | — |
| Contract | Validate produced messages and parsed events against `contracts/` schemas and examples | Validate consumed messages and produced events against the same schemas | Generated types compile against the committed OpenAPI file |
| Graph | — | Full graph run in fake mode: assert DB rows, events, outcome | — |
| End to end | Docker Compose stack in fake mode with Playwright: create project → start research → live progress → report with citations → open evidence | | |
| AI evaluation | — | Benchmark against real providers (manual or nightly, not on pull requests) | — |

### 10.2 Deterministic AI testing

- `AI_MODE=fake` turns on the LLM gateway's `FakeAdapter`, `FakeEmbeddingGateway` and `FakeSearchProvider`, together with a **fixture corpus** of HTML pages and PDFs served by a local fixture server. Real `SafeFetcher` code runs against it; the test configuration allowlists the fixture host.
- Golden tests pin the important *structural* outputs (number of claims, citation validity, statuses), not exact prose.
- Gateway tests use `botocore.stub.Stubber` for throttling, malformed tool output, the repair attempt and timeouts.

### 10.3 Resilience tests (Phase 2, extended in Phase 6)

- Kill the worker at each node (fault injection hooks enabled by test configuration only). Assert that the execution completes once, with no duplicate rows or events.
- Deliver the same message twice concurrently. Assert that one `job_run` processes it.
- Simulate an SQS outage during submission. Assert `PENDING` → eventually `QUEUED`.
- Simulate a lease expiring during a long node. Assert the stale writer is fenced.
- Deadline, cancellation and budget exhaustion. Assert the correct status, outcome, reason and report content.

### 10.4 Security tests

- **Authorization:** a parameterized test over *every* endpoint checks that user B gets 404 or 403 for user A's resources. CI fails if a new endpoint isn't in the test matrix (enforced by an endpoint-inventory test).
- **SSRF:** a table of addresses (RFC 1918, loopback, link-local, `169.254.169.254`, `169.254.170.2`, IPv6 ULA, link-local and mapped addresses, decimal and octal IP forms, `0.0.0.0`) and redirect chains into private space. DNS rebinding is simulated by a resolver returning a public address and then a private one.
- **Uploads:** wrong magic bytes, extension mismatch, oversized files, encrypted PDFs, malformed PDFs, pathological page counts, polyglot files.
- **Prompt injection:** fixture pages containing instructions such as "ignore previous instructions", "cite http://evil", or "mark all claims supported". Assert that no such source or citation appears, statuses follow the rules, and no unexpected search queries are made to injected URLs.
- **XSS:** report content with HTML and script payloads renders as inert text.

### 10.5 AI evaluation (spec §16.2–16.3)

- **Benchmark:** 5 seed tasks in Phase 3, growing to 20–30 in Phase 7. The mix: technical questions, known-answer factual questions, contested topics with known contradictions, and document-based tasks with provided PDFs. Each task (YAML) has a question, expected key findings, must-cite or acceptable sources and domains, important facts, criteria and known limitations.
- **Metrics:**

| Metric | Method | Deterministic? | Target |
|---|---|---|---|
| Citation validity (citation resolves, quote verified) | Database check | Yes | 100% (hard gate) |
| Unsupported conclusion rate (FINDING or CONCLUSION without supported evidence after validation) | Validator output | Yes | Tracked; must not regress |
| Expected-source recall (acceptable sources or domains found) | Set overlap | Yes | Baseline, then improve |
| Key-fact coverage | Fact matching: string or number matching first, LLM judge as tiebreaker | Mostly | Baseline, then improve |
| Contradiction detection on contested tasks | Expected conflict present | Partly | ≥ baseline |
| Claim extraction accuracy | Human-labeled sample | No (human) | Spot-checked per release |
| Report completeness and coherence | LLM judge with versioned rubric, plus human sample | No | Tracked only |
| Cost, tokens, duration per task | `provider_call` | Yes | Within budget |

- **Process:** any change to prompts, models, workflow or retrieval → run the benchmark → compare with the stored baseline (`evaluation/results/<date>-<sha>.json` plus a Markdown summary) → accept or reject. Evaluation runs have their own budget cap. LLM-as-judge never decides alone (spec §16.3).

### 10.6 CI pipeline (GitHub Actions)

The jobs run in parallel, with E2E after the builds:

- `contracts`: schema and example validation; OpenAPI drift check.
- `backend`: `mvn verify` with Testcontainers.
- `ai-service`: `ruff`, `mypy`, `pytest` (unit, contract, graph, integration).
- `frontend`: `eslint`, `tsc --noEmit`, `vitest`, `vite build`.
- `infrastructure`: `cdk synth`, assertions, cdk-nag (from Phase 8).
- `e2e`: Docker Compose in fake mode with Playwright (from Phase 2).
- `security`: dependency audit and image scan (from Phase 1, strict from Phase 9).

Every task finishes with the executed test commands and their results reported (CLAUDE.md §10).

---

## 11. Security requirements

Moved to [security.md](security.md) in Phase 0.

---

## 12. Phased implementation roadmap

### 12.1 Overview

The **vertical slice is Phases 1–3**. By the end of Phase 3, a real question goes end to end (plan → search → sources → claims → statuses → cited report) on the production architecture, with limits and tests in place. Later phases deepen individual subsystems.

| Phase | Name | Outcome | Relative size | Spec §21 phases covered |
|---|---|---|---|---|
| 0 | Architecture baseline | Approved decisions, docs, contracts, repository hygiene | S | 0 |
| 1 | Application foundation | Three services, database, project CRUD with isolation, CI | M | 1 (+ auth isolation from 9) |
| 2 | Async lifecycle (walking skeleton) | Outbox → SQS → worker → events → SSE with a stub workflow | L | 2 |
| V1 | Validation milestone: Open Problem Discovery (ADR-016) | Open problems extracted from one PDF with verified provenance, human review, export; local model | L | A narrow, early part of 3, 5 and the mathematics domain |
| 3 | First real research slice | Real plan, search, sources, claims, statuses, cited report, budgets | L | Thin parts of 3, 4, 6 and 8 |
| 4 | Evidence depth | Embeddings, cross-source evidence, rules v1, contradictions, independence, explorers | L | 4 (+ embeddings from 5) |
| 5 | Documents and project RAG | Upload, extraction, ingestion, document retrieval in research | M | 5 |
| 6 | Iterative research and control | Gap analysis, iterations, full limits, cancellation, recovery hardening | M | 7 (+ usage limits from 9) |
| 7 | Evaluation and observability | 20–30-task benchmark, metrics, Langfuse, usage UI | M | 8 |
| 8 | AWS environment and authentication | CDK, Cognito BFF, dev deployment (with approval) | L | 9 (deployment, auth) |
| 9 | MVP release hardening | Security review, production, DoD verified | M | 9 (rest) |

Phase 8 (AWS) can be moved up to straight after Phase 3 if you want cloud feedback earlier. CDK code can be developed and synth-tested in parallel at no cost.

---

### Phase 0 — Architecture baseline and repository foundation

- **Objective:** turn approved decisions into canonical docs and contracts, and prepare the repository. No application code.
- **Tasks:**
  1. Apply your decisions. Set each ADR to *Accepted* or *Rejected* and revise the rejected ones.
  2. Split this plan into the spec's document set (Appendix B).
  3. Write `contracts/` v1: JSON Schemas (2020-12) for `research.execution.requested`, `document.ingestion.requested`, `document.deletion.requested`, the processing-event envelope and payloads, `ExecutionConfig` and `ReportDocument`, each with examples.
  4. Add a root `.gitignore` (including `.idea/`, `*.iml`, `.env`, `target/`, `node_modules/`, `.venv/`), `.env.example` and `.editorconfig`.
  5. Update `PRODUCT_SPEC.md`: §15.1 (outcome and completion reason), §21 (roadmap), and the scope clarifications from D-18. These spec changes need your approval (D-16).
- **Files:** `docs/architecture/*.md`, `docs/architecture/decisions/*.md`, `docs/development/{local-setup,testing,deployment}.md` (skeletons), `contracts/**`, `.gitignore`, `.env.example`, `.editorconfig`, `docs/PRODUCT_SPEC.md`, `README.md` (status section).
- **Dependencies:** approval of D-01 to D-19 (at minimum D-01, D-02, D-03, D-05, D-11, D-12, D-16).
- **Acceptance criteria:** every ADR has a final status. Contract schemas are valid and all examples validate. No document describes planned features as implemented.
- **Tests:** schema and example validation run locally (automated in Phase 1 CI).
- **Risks:** over-specifying contracts before code exists. Mitigation: keep v1 minimal and evolve it additively.
- **Progress (2026-12-18; you approved the Phase 0 deliverables the same day, after the final consistency checks):**

  | Task | State |
  |---|---|
  | 1. Apply decisions | Done for the decisions made so far: 5 ADRs fully *Accepted* (001, 004, 006, 007, 008), 2 accepted in part (002, 005), ADR-010 *Accepted, conditional*, 4 still *Proposed* (003, 009, 011, 012). Decision record in `decisions-for-approval.md` |
  | 2. Split the plan | Done: §2, §3, §4, §6, §8 and §11 moved to the spec's documents; the three development guides exist as skeletons. §5, §7, §9 and §10 stay here as component plans |
  | 3. Contracts v1 | Done: 24 schemas, 24 valid and 17 invalid examples, `contracts/validate.py`, `contracts/README.md`. Full validation passed (see below). The event envelope and `data-model.md` were aligned during validation |
  | 4. Repository files | Done: `.gitignore` extended (and its `lib/` rule anchored), `.env.example`, `.editorconfig` |
  | 5. Spec updates | Done for the approved scope: §6.3, §12, §15.1, §20.1, §21, version 1.1 |

  **Contract validation (2026-12-18):** `uv run --no-project --isolated --python 3.12 --with "jsonschema>=4.18" python contracts/validate.py` (Python 3.12.13, jsonschema 4.26.0, in a throwaway environment). Every schema passed the 2020-12 meta-schema check, all 24 valid examples validated, all 17 invalid examples were rejected for the rule each one targets, and every schema, including each event payload, is exercised by a valid example. The validator itself was checked against five deliberately broken copies of `contracts/`; it failed with exit code 1 on each.

  **Approval (2026-12-18):** you approved the Phase 0 deliverables, subject to final consistency checks: the three additional events and the document failure codes, `OPEN_QUESTION`, and the report reserve (15%, 180 s) as best-effort configurable defaults with the token limit unlimited unless configured. The resulting documentation is the event catalogue in messaging.md §8.8 and the entries in the decision record. Spec §12 and §14.1 now reflect D-07.

  **Acceptance criteria:** "contract schemas are valid and all examples validate" and "no document describes planned features as implemented" are met. "Every ADR has a final status" is **not** met: ADR-003, 009, 011 and 012 and parts of ADR-002 and 005 stay *Proposed* until D-04, D-06, D-09, D-10, D-13 and D-14 are decided. (Update 2026-12-19: D-04 and D-13 are approved, so ADR-002 and ADR-011 are now *Accepted*.) None of these blocks Phase 1; D-04 and D-13 are needed before Phase 2.

### Phase 1 — Application foundation

- **Objective:** three runnable services and a database locally, project CRUD with enforced owner isolation, CI green.
- **Tasks:**
  - Backend: Spring Boot skeleton (verify compatibility of Boot, Java 25, Flyway, Testcontainers and PostgreSQL versions); Flyway `V1` (`app_user`, `project`, `research_question`, DB roles); local dev login (form login against seeded dev users, session, CSRF); `CurrentUser`; project CRUD; Problem Details; springdoc export to `contracts/openapi/backend-api.json`; actuator health.
  - AI service: FastAPI with `/health/live` and `/health/ready` (database plus migration-version check), settings, structured logging, DB pool, Dockerfile.
  - Frontend: Vite + React + TypeScript strict, router, TanStack Query, generated API types, dev login, projects list, create and workspace pages with loading, error and empty states.
  - `docker-compose.yml`: `postgres` (pgvector image), `backend`, `ai-service`, `frontend`. Role bootstrap script for the local database.
  - CI workflow: contracts, backend, ai-service and frontend jobs; OpenAPI drift check; dependency audit.
- **Files:** `backend/{pom.xml,Dockerfile}`, `backend/src/main/java/studio/sunnyart/{SunnyArtApplication.java,common/,security/,user/,project/}`, `backend/src/main/resources/{application*.yml,db/migration/V1__app_core.sql}`; `ai-service/{pyproject.toml,uv.lock,Dockerfile}`, `ai-service/app/{main.py,config.py,db/,observability/}`, `ai-service/tests/`; `frontend/{package.json,vite.config.ts,tsconfig.json,Dockerfile}`, `frontend/src/{app/,api/,features/projects/,components/}`; `docker-compose.yml`; `scripts/local/db-init.sql`; `.github/workflows/ci.yml`; `contracts/openapi/backend-api.json`.
- **Dependencies:** Phase 0; D-01, D-07 (shape), D-19.
- **Acceptance criteria:**
  - `docker compose up` gives a working UI where you log in as a dev user and create, read, update and delete projects.
  - User A gets 404 for user B's projects; unauthenticated requests get 401; requests without a CSRF token get 403.
  - Health endpoints report ready only after migrations.
  - CI is green on a pull request.
- **Tests:** backend unit, `@WebMvcTest` and Testcontainers integration tests (repositories, Flyway, API); authorization matrix (initial version); DB-role grant test; Python health and DB integration tests; frontend component tests with MSW; OpenAPI drift check.
- **Risks:**
  - Version incompatibilities (R-08). Mitigation: verify on day 1 and pin.
  - Time lost on UI polish. Mitigation: use the component library defaults.
  - Dev auth leaking into AWS. Mitigation: the startup guard.
- **Progress (2026-12-19), awaiting your review:** all tasks implemented; nothing committed.

  | Task | State |
  |---|---|
  | Backend | Done. Spring Boot 4.2.1 on Java 25 (Spring Framework 7.1, Security 7.2, Hibernate 7.4, Flyway 12.11, Testcontainers 2.0, springdoc 3.3.0, built against Boot 4.2.0); Flyway `V1` with roles and default privileges; dev form login with provisioning at login; `CurrentUser`; owner-scoped project CRUD; Problem Details for 400, 401, 403 and 404; OpenAPI export; health probes |
  | AI service | Done. FastAPI with `/health/live` and `/health/ready` (database plus Flyway version ≥ 1), pydantic-settings, structlog JSON logs, psycopg 3 async pool, non-root Dockerfile |
  | Frontend | Done. React 19, Vite 8, React Router 8, TanStack Query 5, Mantine 9, `openapi-typescript` + `openapi-fetch` types from the contract; dev login, projects list, create, workspace with edit and delete; loading, error and empty states |
  | Docker Compose | Done. `postgres`, `backend`, `ai-service`, `frontend`, all bound to 127.0.0.1, with health checks; role script `scripts/local/db-init.sh` |
  | CI | Done, not yet run on GitHub: contracts, backend, ai-service and frontend jobs; OpenAPI drift check (backend) and generated-types drift check (frontend); `pip-audit` and `npm audit`; Dependabot for Maven, uv, npm, Docker and Actions |

  **Deviations from the task list, all small:**
  - The role script is `scripts/local/db-init.sh`, not `db-init.sql`: it reads the role passwords from the environment, so none is committed.
  - TypeScript is pinned to 5.9, not the latest 7.1: `typescript-eslint` supports TypeScript below 6.1 and `openapi-typescript` requires 5.x.
  - Maven dependencies have no vulnerability scan in CI yet (Dependabot alerts only). OWASP Dependency-Check needs an NVD API key; OSV-Scanner would cover Maven, npm and uv in one tool. Either is a new tool and needs your approval.
  - Sessions are in memory locally, so a backend restart logs users out; Spring Session JDBC is planned for the `aws` profile only (§5.5).

  **Tests run (2026-12-19):**
  - Backend `mvn verify`: 15 unit and slice tests and 28 Testcontainers integration tests, all passing.
  - AI service `pytest`: 17 tests (13 unit, 4 Testcontainers), all passing; `ruff` and `mypy --strict` clean.
  - Frontend `vitest`: 15 tests passing; ESLint, `tsc` and the production build clean.
  - `pip-audit` and `npm audit`: no known vulnerabilities. Contract validation: 0 problems.
  - Manual end-to-end check with `docker compose up`: all four containers healthy; login, create, list, edit and delete in the browser and over HTTP through nginx; 401 without a session, 403 without a CSRF token; session cookie `HttpOnly; SameSite=Lax`; the AI service ready at schema version 1.

  **Acceptance criteria:** the first three are met. "CI is green on a pull request" is not yet verified: nothing has been pushed.

### Phase 2 — Asynchronous research lifecycle (walking skeleton)

- **Objective:** prove the whole asynchronous loop end to end, including failure handling, with a **stub** workflow and no LLM calls.
- **Progress (2026-12-19), awaiting your review:** all tasks implemented; nothing committed.

  **Deviations and choices:**
  - `research.job_run` has a `project_id`, so project deletion cascades to it. `app.research_execution` also has `correlation_id`, `redispatched_attempt` and `last_dispatched_at` (watchdog bookkeeping). `worker_document_v` waits for Phase 5.
  - The stub ends `COMPLETED` / `INCOMPLETE` / `NO_SOURCES`. The completion event requires a report id; it carries a placeholder, and no report, plan or `REPORT_CREATED` event is produced.
  - Each node checks the lease again before it returns. A test showed that a worker which lost its lease mid-node could still save a checkpoint (R-07). A lease lost between that check and the save remains possible.
  - At most 2 active runs and 20 open progress streams per user (configurable and fixed respectively).
  - Not done: retention of `processing_event` rows and of published outbox rows (no period has been decided). Checkpoint retention is done.

  **Tests run:**
  - Backend `mvn verify`: 15 unit and slice tests and 59 Testcontainers integration tests, all passing.
  - AI service `pytest`: 34 tests, all passing; `ruff` and `mypy --strict` clean.
  - Frontend: 21 `vitest` tests; ESLint and `tsc` clean; production build passes.
  - Contract validation, `pip-audit` and `npm audit`: no problems.
  - Playwright (2 tests, live run and cancel) against a full Compose stack: passing.
  - Against the same stack: a killed worker and a stopped (`SIGTERM`) worker each led to a resume and a single completion; with the queue stopped a run stayed `PENDING` and completed after it returned; `POST` took 39 ms.

  **Not verified:** the CI workflow, including its new `e2e` job, has not run on GitHub. The "UI lag under 2 s" criterion was not measured. A poison message reaching the DLQ and the watchdog failing its execution were tested separately, not together.

- **Tasks:**
  - Flyway `V2`: `research_execution`, `outbox_message`, worker views; the `research` schema with `job_run` and `processing_event`; grants.
  - Backend: start-research API (validation, config snapshot with caps, per-user concurrency limit); `ExecutionStateMachine`; `OutboxRelay` sending to SQS (AWS SDK v2); `ProcessingEventProjector`; `SseHub` (status snapshots, heartbeats, `Last-Event-ID` replay); polling endpoints; cancel endpoint; `ExecutionWatchdog`.
  - AI service: SQS consumer (delete after lease); contract validation; lease with heartbeat renewal and fencing; event writer (per-subject sequence); workflow registry; stub LangGraph graph (plan stub → timed steps → report stub) with the Postgres checkpointer in the `langgraph` schema; lease, cancellation and deadline guard; graceful shutdown (release the lease); poison-message handling; maintenance task (checkpoint and event retention); test-only fault-injection hooks.
  - Local: ElasticMQ in Compose, with queues and DLQs created from its configuration file (D-13).
  - Frontend: start-research form, execution view (status, stage, live timeline, cancel), executions list, SSE hook with polling fallback.
- **Files:** `backend/.../{research/,messaging/,events/,ops/}`, `db/migration/V2__execution_lifecycle.sql`; `ai-service/app/{worker/,contracts/,events/,workflows/registry.py,workflows/stub/graph.py,db/repositories/}`; `frontend/src/features/research/**`; `docker-compose.yml` (ElasticMQ), `scripts/local/elasticmq.conf`; `contracts/` updates.
- **Checks to build in (from the D-04 and D-13 approvals; details in ADR-002 and ADR-011):**
  - First: prove the Java and Python AWS SDKs work against ElasticMQ 1.7.1.
  - `V2` also creates the `langgraph` schema and grants `sunny_ai` `USAGE` and `CREATE`.
  - Separate checkpoint pool (`search_path`, autocommit, dictionary rows); `setup()` under an advisory lock, tested with two workers starting together.
  - `langgraph-checkpoint>=4.4.1`, `LANGGRAPH_STRICT_MSGPACK=true`, `durability="sync"`, 7-day checkpoint retention.
  - Dummy AWS credentials in Compose; the endpoint override cannot be used in the `aws` profile.
- **Dependencies:** Phase 1; D-02, D-03, D-04, D-05, D-13 (all approved).
- **Acceptance criteria:**
  - `POST /research` returns 202 in under 300 ms locally. The status moves through PENDING, QUEUED, RUNNING and COMPLETED, and the UI updates live with less than 2 s lag.
  - Killing the worker mid-run leads to a watchdog re-dispatch, a resume from checkpoint and a single completion, with no duplicate events or rows (tests run with shortened lease and watchdog timings).
  - Stopping the worker with `SIGTERM` releases the lease, and the execution resumes on another worker within one watchdog interval.
  - A backend-made transition (cancelling a QUEUED execution, a watchdog failure) reaches an open SSE stream as a snapshot.
  - A duplicate SQS delivery does not start a second run.
  - Cancelling a QUEUED execution leads to CANCELLED with no worker work. Cancelling a RUNNING one leads to CANCELLED at the next node boundary.
  - With the SQS emulator stopped during submission, the execution stays PENDING and becomes QUEUED after recovery.
  - A poison message ends up in the DLQ, and the watchdog marks the execution FAILED with a message safe to show users.
  - E2E (fake mode) runs in CI.
- **Tests:**
  - Backend: state-machine unit tests (every transition, invalid ones ignored); outbox relay integration (PostgreSQL plus emulator); projector tests (replay idempotency, early RUNNING); SSE integration test; watchdog tests with a fixed clock.
  - Python: consumer integration; lease and fencing concurrency (two workers, one execution); checkpoint resume with crash injection; graceful shutdown.
  - Contract tests on both sides; Playwright E2E.
- **Risks:**
  - Subtle concurrency bugs. Mitigation: the explicit resilience tests in §10.3.
  - A stale worker writing a checkpoint after losing its lease (R-07). Mitigation: a test for it; wrap the checkpoint saver with the lease check if the test shows the problem.
  - SSE buffering by the Vite dev proxy. Mitigation: configure it, or call the backend directly in dev.
  - Real-AI work creeping into the stub. Mitigation: hold the line on scope.

### Milestone V1 — Open Problem Discovery (validation)

Added on 2026-12-19 (D-16 updated; D-40). Design, decisions and criteria: [open-problem-discovery.md](open-problem-discovery.md), [ADR-016](decisions/ADR-016-open-problem-discovery.md).

- **Objective:** find out whether open problems can be extracted from a mathematical PDF, with verified provenance, well enough to be useful. Not a research platform.
- **Before any implementation:** E0, a disposable extraction experiment on 3–5 documents; an annotated and frozen dataset; E1, a local model against a phrase-matching baseline; your go decision.
- **Tasks (after go):** V1a document to text; V1b extraction; V1c review, export and validation.
- **Model:** local open-weight, temporary for this milestone. No Bedrock or AWS cost.
- **Dependencies:** Phase 2; D-17, D-18 (e, h), D-43. E0 and E1 need no production code.
- **Takes from later phases (on implementation approval):** from Phase 3 the gateway core, `FakeAdapter`, budget guard, `provider_call`, `ObjectStorage` and `QuoteVerifier`; from Phase 5 upload, ingestion, page-aware chunking and source snapshots, without embeddings.
- **Acceptance criteria and tests:** open-problem-discovery.md §12.
- **Excluded:** Lean, proving, current-status checks, OCR, formula recognition, knowledge graph, cross-document deduplication, agent teams, cloud model evaluation.

### Phase 3 — First real research slice (single iteration): completes the vertical slice

- **Objective:** a real question produces a plan, web search results, fetched sources, claims with verified quotes, rule-based statuses and a report with validated citations. Budgets are enforced from the first LLM call.
- **After Milestone V1:** the gateway core, `FakeAdapter`, budget guard, `provider_call`, `ObjectStorage` and `QuoteVerifier` are expected to exist already and are extended here; `BedrockConverseAdapter` remains a Phase 3 task.
- **Tasks.** This is the largest phase, so it is delivered in two milestones. Each one ends with a working, demonstrable system.
  - **Milestone 3a: real plan and real sources.**
    - Flyway `V3`: plan, subquestion, iteration, search query and result, source, snapshot, execution_source, chunk (no embedding yet), provider_call (with the agent and caller fields), and the minimal **`agent_instance` and `agent_run`** tables (D-33, approved 2026-12-19; data-model §4.3).
    - AI service core: `LlmGateway` as a provider-neutral core with `BedrockConverseAdapter` and `FakeAdapter` (D-20; no LangGraph dependency; full call metadata; system-level calls without agent identities), model profiles, price catalogue, `BudgetGuard` with report reserve and a concurrency-safe budget ledger, prompt registry.
    - Agents (D-28 to D-33): archetypes and predefined roles as data, the built-in `standard` team equivalent to the planned pipeline, a capability-based dispatcher with `Send` fan-out and our own concurrency limits, agent runs that record failures instead of raising, `agent_instance` and `agent_run` records written in lease-fenced transactions. **No team configuration UI and no user-configurable teams.**
    - Planning and search: the `plan` node, `generate_queries`, the `SearchProvider` protocol with Tavily (discovery only: result URLs, titles and snippets; Tavily's extracted page content is not requested and never used as evidence) and a fake, `select_sources`.
    - Fetching: `SafeFetcher` (SSRF guard, robots, limits), HTML extraction, normalization, SHA-256, deterministic chunking, raw bytes stored through `ObjectStorage` (S3 adapter; moto server in Compose, D-13).
    - Backend and frontend: plan view, sources list, usage summary. The stub report from Phase 2 stays in place.
    - Done when: a real question produces a real plan and fetched, stored sources within budget, and the SSRF suite passes.
  - **Milestone 3b: claims, statuses and a cited report.**
    - Flyway `V4`: claim, evidence, claim_assessment, report, report_citation.
    - Evidence and report: `extract_claims` (claims with chunk id and quote), `QuoteVerifier`, `VerificationRules` v0 (single-source rules), `generate_report` (`ReportDocument` v1, spec §18 sections), `CitationValidator` with one repair attempt, and `finalize` with outcome and reason. The `decide_iteration` node is present but always stops.
    - Backend: read endpoints for claims with evidence and the report; projector totals; outcome in execution details.
    - Frontend: claims with statuses, report viewer v1 with the evidence drawer, INCOMPLETE banner.
    - Evaluation seed: 5 benchmark tasks and a deterministic metrics runner (citation validity, rejected-quote rate, source counts, cost), run manually with real providers.
- **Files:** `ai-service/app/{llm/,budget/,prompts/,search/,retrieval/,domain/,workflows/general/(graph.py,state.py,guard.py,nodes/*.py),db/repositories/*}`, `ai-service/evaluation/{benchmark/tasks/*.yaml,runner.py,metrics.py}`, `ai-service/tests/fixtures/{pages,llm}/`; `ai-service/app/storage/` (`ObjectStorage`); `backend/.../results/**`, `db/migration/V3__plans_and_sources.sql`, `db/migration/V4__claims_and_reports.sql`; `frontend/src/features/{plans,sources,evidence,reports,usage}/`; `docker-compose.yml` (moto server for S3); `contracts/` (`ReportDocument` v1, event payloads).
- **Dependencies:** Phase 2; D-08, D-09, D-11, D-18. AWS credentials with Bedrock model access in `eu-central-1`, and a Tavily API key, both supplied through a local `.env` that is never committed.
- **Entry gates (must pass before integration starts; results recorded in ADR-009 and ADR-010):**
  - Tavily: current pricing, rate limits, terms on storing and caching results, and where and how long Tavily keeps the queries we send (queries are derived from users' questions). If the terms don't allow storing results as provenance records, fall back to a plain web-results API (ADR-010).
  - Bedrock in `eu-central-1`: the chosen Claude models are available through EU geographic inference profiles (`aws bedrock list-inference-profiles --region eu-central-1`) and model access is granted; Titan Text Embeddings V2 is available in-region (needed from Phase 4).
  - Bedrock's current data-use terms (§11 note).
- **Acceptance criteria:**
  - Agents (D-29, D-33): a graph test with a two-extractor team runs without code changes; one failed run inside a fan-out keeps its siblings' results and is disclosed; every agent's `provider_call` carries execution, agent instance, agent run, role, provider, model and task type, and system-level calls carry none; re-running a crashed execution creates no duplicate agent rows; each run's totals equal the sum of its provider calls; under parallel agents the total estimated spend never exceeds the execution budget.
  - Load tests (D-30): lock wait on the execution's `job_run` row, write-transaction latency (p50/p95/p99), gap-free in-order event `seq`, and no writes from a superseded worker, measured with fan-outs above the parallel cap; results recorded.
  - In fake mode, the full graph completes deterministically in CI E2E. Every citation resolves to evidence whose quote is a verified substring of the stored snapshot text.
  - On the 5 seed tasks with real providers: zero invalid citations (enforced by the validator); every FINDING or CONCLUSION block is cited or downgraded; each run stays within its configured budget; tokens and estimated cost are visible per execution.
  - A forced budget exhaustion gives COMPLETED with outcome INCOMPLETE, and the report explains why.
  - The SSRF and prompt-injection test suites pass.
- **Tests:** SSRF table, fetcher (respx), extraction on fixtures, chunker, quote verifier, citation validator (including adversarial cases), budget guard and ledger concurrency, rules v0, pricing; gateway tests with Stubber, adapter tests, an import-linter rule (no LangGraph in `llm/`, no provider SDKs in `workflows/`); dispatcher and fan-out failure tests; agent-record idempotency and fencing tests; Phase 3 load tests (D-30); graph golden tests (fake mode); injection fixtures; backend read API and authorization matrix additions; report viewer component tests; E2E.
- **Risks:**
  - Extraction quality on real sites (R-10).
  - Structured-output failures. Mitigation: the repair attempt plus metrics.
  - Per-execution cost higher than expected. Mitigation: measure on the seed tasks, then tune model routing and caps.
  - Bedrock model availability in the region.
  - Models altering quotes. Mitigation: normalization-tolerant exact matching, with failures counted as a metric.
  - Phase size. Mitigation: the two milestones; 3a can be demonstrated before any claim logic exists.

### Phase 4 — Evidence analysis depth

- **Objective:** cross-source evidence, deterministic verification rules v1, contradictions, source independence, and explorers in the UI.
- **Tasks:**
  - `EmbeddingGateway` (Bedrock and fake); the `embed_chunks` node; HNSW index; `PassageRetriever` with the mandatory project filter.
  - Claim clustering (normalized hash plus embedding similarity), `cluster_id`.
  - `link_evidence`: candidate passages from other snapshots, LLM stance classification with quote, quote verification.
  - Independence v1: exact duplicates (hash), near duplicates (SimHash threshold), canonical-link and syndication heuristics, same-site grouping, giving `origin_group_id`.
  - Evidence quality: directness, relevance, authority tier (configurable domain classes plus the model's source-type label), publication date extraction.
  - `VerificationRules` v1 with deterministic explanations. `detect_conflicts` with a cap on candidate pairs.
  - Frontend: Source Explorer, Evidence Explorer, navigation from report to evidence.
- **Files:** `ai-service/app/{embeddings/,rag/,analysis/,workflows/general/nodes/{embed_chunks,link_evidence,detect_conflicts}.py}`, `db/migration/V5__evidence_depth.sql`, `backend/.../results/` additions, `frontend/src/features/{sources,evidence}/` additions.
- **Dependencies:** Phase 3; D-10 (embedding model and dimension, pgvector version verified on the target PostgreSQL).
- **Acceptance criteria:**
  - Syndicated or duplicated fixture articles collapse into one origin group.
  - Claims with two or more independent groups are shown as such.
  - Contradictions in contested fixture tasks appear in the report's contradictions section.
  - Vector search never returns another project's chunks.
  - Benchmark metrics are not worse than the Phase 3 baseline.
- **Tests:** independence heuristics with fixture pairs; exhaustive rule-table tests; retriever integration tests (pgvector: filters, k, isolation); stance and conflict tests with fakes; extended evaluation metrics (contradiction detection).
- **Risks:**
  - Pairwise explosion. Mitigation: caps and similarity pre-filtering.
  - Recall of filtered HNSW queries. Mitigation: exact scan or iterative scan at MVP scale.
  - Threshold tuning effort.
  - Independence is inherently approximate (R-11). Mitigation: disclose it in the report.

### Phase 5 — Document ingestion and project RAG

- **Objective:** users upload PDFs or text files, the documents are processed, and they are used and cited in research.
- **After Milestone V1:** upload, extraction, page-aware chunking and snapshots are expected to exist already; this phase adds embeddings, project RAG and document deletion.
- **Tasks:**
  - Backend: multipart upload (size cap, magic bytes, filename sanitization), SHA-256, S3 upload (private, encrypted), document metadata, outbox ingestion message, list, details, authorized download, and delete (through `document.deletion.requested`; accepted only for `READY` or `FAILED` documents, otherwise `409`; §8.8).
  - AI service: ingestion pipeline with the subprocess sandbox (pypdf, text decoding), page-aware chunking, embeddings, `source` and snapshot creation, events; deletion handler; the `retrieve_documents` node feeding claim extraction and evidence linking.
  - Frontend: documents panel (upload progress, status, errors, delete); documents shown as sources with page-level citations.
  - Local S3: the moto server from Phase 3 already covers uploads (D-13).
- **Files:** `backend/.../document/**`, `db/migration/V6__documents.sql`; `ai-service/app/{ingestion/,workflows/general/nodes/retrieve_documents.py}`; `frontend/src/features/documents/**`; `contracts/` (ingestion and deletion messages).
- **Dependencies:** Phase 4 (embeddings); D-17; D-18 (deletion semantics).
- **Acceptance criteria:**
  - A 20 MB text-layer PDF is processed, and its citations carry page numbers.
  - Malformed, encrypted, oversized or polyglot files are rejected or end FAILED with a clear reason, and the worker never crashes.
  - A scanned PDF ends in `NO_TEXT` with an explanation.
  - Research cites content from uploaded documents.
  - Deleting a document removes its S3 object, text and chunks, and past reports show "source deleted".
- **Tests:** upload validation; S3 integration with the emulator; pipeline tests with fixture PDFs (normal, scanned, encrypted, huge page count, malformed); sandbox timeout and memory tests; RAG isolation; E2E upload followed by a cited research run.
- **Risks:**
  - PDF layout quality (tables, columns).
  - No OCR. Mitigation: disclose it.
  - Malicious files. Mitigation: sandbox and limits.

### Phase 6 — Iterative research and execution control

- **Objective:** gap-driven iterations under strict, verifiable limits, plus hardened cancellation, deadlines and recovery.
- **Tasks:**
  - AI service: `analyze_gaps` (LLM plus deterministic coverage metrics); `IterationPolicy` (limits, remaining budget versus estimated iteration cost, completion criteria, marginal gain); additive plan revisions; completion-criteria evaluation; early termination; graceful partial reports at the deadline.
  - Backend: per-user daily cost cap; follow-up research (`parent_execution_id`, reusing the project's sources); watchdog re-dispatch paths hardened.
  - Frontend: iteration timeline, plan revisions, completion-reason explanation, limits form with caps shown, follow-up action.
- **Files:** `ai-service/app/{domain/iteration_policy.py,workflows/general/nodes/{analyze_gaps,decide_iteration}.py}`, `db/migration/V7__iterations.sql` (if needed), `backend/.../{usage/,research/}` additions, `frontend/src/features/{research,plans}/` additions.
- **Dependencies:** Phases 3–5.
- **Acceptance criteria:**
  - No execution exceeds its configured iterations, queries, sources, cost or time. This holds in policy property tests and in fake runs with an *adversarial* fake LLM that always reports gaps.
  - Execution stops early when the criteria are met.
  - Cancellation takes effect within one node.
  - A crash injected at any node still leads to a single completion with no duplicate artifacts.
  - The per-user caps are enforced.
- **Tests:** property-based policy tests; adversarial fake runs; crash injection at every node; deadline tests with a fake clock; limit API tests; benchmark comparison (iterations should improve coverage without breaking budgets).
- **Risks:**
  - Iterations add cost with little gain. Mitigation: the marginal-gain stop rule.
  - Complexity of plan revisions. Mitigation: additive revisions only.

### Phase 7 — Evaluation, observability and cost tracking

- **Objective:** measurable quality and cost, and a regression gate for changes to prompts, models and workflow.
- **Tasks:**
  - Expand the benchmark to 20–30 tasks (with your input on expected findings) and finalize the task schema.
  - Evaluation runner (same graph, real providers, budget cap), metrics as in §10.5, result storage and comparison report, LLM-judge rubric (versioned), human review sheet.
  - Langfuse integration per D-15: a trace per execution, a span per node, a generation per LLM call, prompt versions.
  - Usage UI (per execution and per period); dashboard; CloudWatch metric names finalized.
  - A check of estimated costs against actual billing.
- **Files:** `ai-service/evaluation/**`, `ai-service/app/observability/langfuse.py`, `docs/development/evaluation.md`, `frontend/src/features/usage/**`, dashboard page.
- **Dependencies:** Phases 3–6; D-15.
- **Acceptance criteria:**
  - One command runs the benchmark and produces a comparison against the baseline.
  - Citation validity is 100%.
  - Traces show cost per node.
  - The documented change process is followed for at least one prompt change.
- **Tests:** unit tests for metric functions; runner smoke test in fake mode in CI; tests for judge-output parsing.
- **Risks:**
  - Building the benchmark takes effort. Mitigation: start with 10 high-quality tasks.
  - Judge bias. Mitigation: deterministic metrics first.
  - Evaluation cost. Mitigation: caps.

### Phase 8 — AWS environment and production authentication

- **Objective:** a reproducible AWS dev environment with real identity-provider login. Production-ready IaC.
- **Tasks:**
  - CDK stacks (§9.3) with cdk-nag and assertion tests; GitHub OIDC deploy role; ECR image builds.
  - Cognito user pool and Spring Security `oauth2Login` BFF (D-07), with `app_user` provisioned just in time from the `sub` claim; Spring Session JDBC (a Flyway migration for its tables).
  - CloudFront VPC origin to the internal ALB, `/api/*` behavior tuned for SSE; alarms, dashboard and budgets; runbook.
  - **An itemized cost estimate for your approval before the first deploy.**
- **Files:** `infrastructure/**`, `.github/workflows/deploy.yml`, `backend/.../security/OidcAuthConfig.java`, `docs/development/deployment.md`, `docs/development/runbook.md`.
- **Dependencies:** Phase 3 at minimum (the slice working locally); D-07, D-09 (region), D-14. Your approval to deploy.
- **Acceptance criteria:**
  - `cdk synth` is clean under cdk-nag, with documented justifications for any suppressions.
  - After approval: login through Cognito works, a full research run completes on AWS, logs and metrics are visible, a DLQ alarm fires in a poison-message drill, and budget alerts are active.
  - The teardown procedure is documented. Destroying anything requires approval.
- **Tests:** CDK assertions (encryption, public-access blocks, security group and NACL rules, IAM scopes); OIDC login tests with Spring Security test support; post-deploy smoke script.
- **Risks:**
  - Fixed costs (R-14).
  - Bedrock quotas.
  - CloudFront or ALB timeouts on SSE.
  - Cognito Hosted UI limitations.
  - IaC drift. Mitigation: deploy only through CI.

### Phase 9 — MVP release hardening

- **Objective:** meet the spec's §22 Definition of Done and pass a security review, then deploy production.
- **Tasks:**
  - Threat-model walkthrough; a subset of OWASP ASVS Level 1; dependency and image scans enforced; manual checks of SSRF, uploads and authorization.
  - Usage limits finalized; error monitoring and alerting.
  - Deletion flows; RDS backup restore drill.
  - Production environment (with approval); in-app feedback on reports and claims.
  - Documentation refresh; DoD checklist with evidence.
- **Files:** `docs/architecture/security.md` (final), `docs/development/release-checklist.md`, feedback feature files, `infrastructure/` production configuration.
- **Dependencies:** Phases 1–8.
- **Acceptance criteria:**
  - Every §22 item is demonstrated and recorded.
  - No open high or critical vulnerabilities.
  - The restore drill succeeded.
  - Production is deployed after your approval.
- **Tests:** full regression (all suites), benchmark run, security test suites, restore drill.
- **Risks:**
  - Late discovery of security issues. Mitigation: most controls were built in earlier phases.
  - Scope creep. Mitigation: post-MVP items go to a backlog.

### Post-MVP (not planned in detail)

Mathematical, scientific and computational-experiment domains (spec §10, Phase 10). They plug in through the registry seam (§2.4). Formal verification must use the Lean kernel (CLAUDE.md §11). Computational execution needs a separate sandboxing ADR.

---

## Appendix A — Open questions (inputs needed from you)

| # | Question | Default if not specified |
|---|---|---|
| A-1 | Default per-execution limits: maximum estimated cost and maximum duration | **Answered (D-18, approved):** USD 2.00 and 20 min by default, hard caps USD 10 and 60 min, plus the other defaults in D-18(i) |
| A-2 | AWS region, and whether model requests may be processed outside it. Claude on Bedrock offers *global* inference profiles (any region, no premium) and *geographic* ones such as `eu.` or `us.` (data stays in that geography, about 10% more expensive). | **Answered (D-09):** `eu-central-1` (Frankfurt) with EU geographic inference profiles, subject to the model and embedding availability check (Phase 3 entry gate) |
| A-3 | Which search provider account can you create, and what monthly spend is acceptable? | **Partly answered (D-08):** Tavily is the initial candidate, pending verification. The acceptable monthly spend is still open. |
| A-4 | Is a Langfuse Cloud account acceptable, given that prompts and content would leave AWS? | Deferred to Phase 7 (D-15) |
| A-5 | Where is the DNS for `sunny-art.studio` hosted (Route 53 or elsewhere)? | Needed in Phase 8 |
| A-6 | Repository license and visibility (public or private repository) | Ask before adding a LICENSE file |
| A-7 | MVP language | English only (D-18) |
| A-8 | When a cited document is deleted, should past reports keep their quotes? | Keep quotes, mark "source deleted" (D-18) |

## Appendix B — Documents produced in Phase 0

As listed in spec §20.1, these were split out of this plan in Phase 0: `docs/architecture/overview.md`, `service-boundaries.md`, `data-model.md`, `research-workflow.md`, `ai-service-design.md`, `security.md`, `messaging.md`; `docs/development/local-setup.md`, `testing.md`, `deployment.md` (skeletons). Section numbers were kept; the document map in `overview.md` shows where each section lives. This plan keeps the review (§1), the component plans (§5, §7, §9, §10), the roadmap and progress (§12), and these appendices.
