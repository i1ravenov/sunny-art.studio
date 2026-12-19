# Sunny Art — Service Boundaries and Responsibilities

**Status:** Architecture baseline from Phase 0. Implemented in Phase 1: the database roles and grants of §3.2 rule 1, and the backend's public API for users and projects. Messaging and events are not implemented yet.
**Depends on decisions:** D-01, D-03, D-12 (approved). Parts that depend on an open decision may change when it is decided; see [decisions-for-approval.md](decisions-for-approval.md).
**Origin:** moved from [implementation-plan.md](implementation-plan.md) §3 on 2026-12-18. Section numbers are kept, so a reference such as "§8.5" points to the same text wherever it lives; the [document map](overview.md#document-map) lists where each section is.

---

## 3. Service boundaries and responsibilities

### 3.1 Responsibility matrix

| Concern | Java backend | Python AI service | React frontend |
|---|---|---|---|
| Users, sessions, authentication | **Owns** | — | Login redirect, sends CSRF header |
| Projects and research questions | **Owns** (CRUD) | Reads through a worker view | UI |
| Execution lifecycle (status transitions) | **Authority** (state machine) | Reports facts through events. Never writes `app.*` | Displays |
| Execution configuration and limits | Validates, applies defaults and caps, snapshots | **Enforces** during the run (budget guard, policies) | Limits form |
| Job dispatch | Outbox plus SQS publish | Consumes, leases, acknowledges | — |
| Research artifacts (plans, sources, claims, evidence, reports) | Read-only API | **Sole writer** | Explorers, report viewer |
| Document upload | Validation, S3 storage, metadata, enqueues ingestion | Extraction, chunking, embedding | Upload UI |
| Web search and fetching | — | **Owns** (SSRF-guarded) | Opens original links |
| LLM and embedding calls | Never | **Sole caller** | — |
| Usage and cost | Aggregation, per-user limits, display | Records every provider call with estimates | Usage view |
| Progress delivery | SSE plus polling endpoints | Emits events | Subscribes |
| Citation validation | — | Deterministic validator | Renders validated citations |
| Quality evaluation | — | Benchmark harness | — |

### 3.2 Boundary rules

1. **Each table has exactly one writing service.** Database roles enforce this: `sunny_backend` can write `app.*` and read `research.*`; `sunny_ai` can write `research.*` and `langgraph.*` and can only read the views `app.worker_execution_v` and `app.worker_document_v` (plus `flyway_schema_history` for its readiness check); `sunny_migrator` owns the DDL. The one sanctioned exception: deleting a project cascades through foreign keys into the `research` rows that belong to it (§4.6).
2. Cross-schema reads target only tables, columns and views documented in `docs/architecture/data-model.md`. Those are the contract; everything else is private.
3. The backend translates `research.processing_event` rows into **public API DTOs**. The Python event schema is never exposed to the browser directly (an anti-corruption layer).
4. The backend never calls Bedrock or search providers. The AI service never serves browser traffic.
5. All cross-service payloads (SQS messages, event payloads, the execution config snapshot, the report document) are defined in `contracts/` as versioned JSON Schema (D-12).
