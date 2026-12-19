# Sunny Art — System Architecture Overview

**Status:** Architecture baseline from Phase 0. Phase 1 (application foundation) is implemented: the three services, PostgreSQL, dev login and projects; see the progress note in [implementation-plan.md](implementation-plan.md) Phase 1. Phase 2 (the asynchronous lifecycle with a stub workflow) is implemented too; see its progress note. Everything from Phase 3 on is not implemented yet.
**Depends on decisions:** D-01, D-02, D-03 (approved). The edge and AWS parts depend on D-14 (open). Parts that depend on an open decision may change when it is decided; see [decisions-for-approval.md](decisions-for-approval.md).
**Origin:** moved from [implementation-plan.md](implementation-plan.md) §2 on 2026-12-18. Section numbers are kept, so a reference such as "§8.5" points to the same text wherever it lives; the [document map](overview.md#document-map) lists where each section is.

## Document map

The architecture was first written as one plan and split into these documents in Phase 0. Section numbers are kept everywhere.

| Section | Topic | Document |
|---|---|---|
| §1 | Architecture review, gaps, risks | [implementation-plan.md](implementation-plan.md) |
| §2 | System architecture | this document |
| §3 | Service boundaries | [service-boundaries.md](service-boundaries.md) |
| §4 | Domain model and database | [data-model.md](data-model.md) |
| §5 | Backend implementation plan | [implementation-plan.md](implementation-plan.md) |
| §6.1–6.5, §6.8–6.10 | AI service design (runtime, gateway, ingestion, retrieval, observability) | [ai-service-design.md](ai-service-design.md) |
| §6.6–6.7 | Research graph, deterministic policies, report production | [research-workflow.md](research-workflow.md) |
| §7 | Frontend implementation plan | [implementation-plan.md](implementation-plan.md) |
| §8 | Messaging and execution lifecycle | [messaging.md](messaging.md) |
| §9 | AWS infrastructure plan | [implementation-plan.md](implementation-plan.md) |
| §10 | Testing and evaluation strategy | [implementation-plan.md](implementation-plan.md) |
| §11 | Security requirements | [security.md](security.md) |
| §12 | Phased roadmap | [implementation-plan.md](implementation-plan.md) |
| — | Decisions and their status | [decisions-for-approval.md](decisions-for-approval.md), [decisions/](decisions/README.md) |
| — | Per-agent model selection and BYOK (2026-12-19; D-20 approved, the rest open) | [model-routing-and-byok.md](model-routing-and-byok.md) |
| — | Configurable agent teams (2026-12-19; D-28 to D-33 approved, the rest deferred) | [agent-teams.md](agent-teams.md) |
| — | Message, event, config and report schemas | [`contracts/`](../../contracts/README.md) |

---

## 2. Proposed system architecture

### 2.1 Component overview

```mermaid
flowchart LR
    U[Browser] -->|HTTPS| EDGE["CloudFront (AWS) / nginx (local)"]
    EDGE -->|static assets| SPA[React SPA]
    EDGE -->|/api/* REST + SSE| BE[Java backend<br/>Spring Boot]

    BE -->|read/write app schema<br/>read research schema| PG[(PostgreSQL + pgvector)]
    BE -->|original uploads| S3[(S3)]
    BE -->|outbox relay| Q[[SQS: research-jobs, ingestion-jobs<br/>+ DLQs]]

    Q --> W[Python AI service worker<br/>FastAPI + LangGraph]
    W -->|write research schema<br/>+ processing_event| PG
    W -->|raw artifacts| S3
    W --> BR[Amazon Bedrock<br/>LLM + embeddings]
    W --> SP[Search provider API]
    W -->|SSRF-guarded fetcher| WEB[(Public web)]
    W -.->|optional, Phase 7| LF[Langfuse]

    PG -.->|events polled by projector| BE
```

### 2.2 Architectural style

- **One deployable per language.** There is one Spring Boot application (a modular monolith organized by feature), one Python service (deployed as a worker with a small HTTP surface), and one SPA. Nothing is split further in the MVP (CLAUDE.md §5, spec §23.1).
- **Communication paths:**

  | From → To | Mechanism | Why |
  |---|---|---|
  | Frontend → Backend | REST/JSON plus SSE on the same origin, with a session cookie | Simple. Works with `EventSource`. No tokens in JavaScript. |
  | Backend → AI service | SQS commands with thin messages, sent through a transactional outbox | Durable, asynchronous, retries and DLQ included (spec §11.6). |
  | AI service → Backend | `research.processing_event` rows, written in the same transaction as the artifacts, polled by the backend | Atomic with the artifacts, so Python needs no second outbox. Also works for SSE across several backend instances (D-02). |
  | Backend → AI service, synchronous | **None on the research path** | Avoids temporal coupling. FastAPI exposes health, readiness and diagnostics only. An OpenAPI contract will be added if a synchronous need appears. |

- **Data:** one PostgreSQL database with three schemas:
  - `app`: written by the backend only.
  - `research`: written by the AI service only. The backend reads it.
  - `langgraph`: the checkpointer's private schema, managed by the library.

  Ownership is enforced with separate database roles (D-01).

### 2.3 From request to report (happy path)

1. The user calls `POST /api/v1/projects/{id}/research` with a question and optional limit overrides.
2. In one transaction, the backend authorizes the user, validates the request, snapshots the effective configuration (defaults plus overrides, clamped to hard caps), and inserts `research_question` (if new), `research_execution` (`PENDING`) and an `outbox_message`. It returns `202 Accepted` with the execution id.
3. The outbox relay publishes `research.execution.requested.v1` to SQS and sets the status to `QUEUED` (conditional update).
4. A worker receives the message, validates it, acquires the job lease and emits `EXECUTION_STARTED` in one transaction, then deletes the SQS message. From here on the database lease, not the queue, records who is working on the execution (§8.5). The projector sets the status to `RUNNING`.
5. The LangGraph workflow runs. Each node writes its artifacts and events in one transaction. The checkpointer saves state after each node.
6. The backend projector reads new events per execution, applies status, stage and totals, and pushes user-visible events to SSE subscribers.
7. The report is generated, validated deterministically and persisted. Then `EXECUTION_COMPLETED` is written with outcome, completion reason and totals.
8. The projector sets the status to `COMPLETED`. The UI fetches the report, which the backend reads from the `research` schema.

### 2.4 Domain extensibility seam (minimal)

- `research_execution.domain` is an enum with the single value `GENERAL_RESEARCH` in the MVP.
- In Python, `WORKFLOW_REGISTRY: dict[ResearchDomain, GraphFactory]` holds one entry, `workflows/general/`.
- No plugin framework and no abstract domain interfaces. Domain-specific abstractions get extracted when a second domain is actually implemented, so the abstraction is shaped by two real cases rather than guessed.
