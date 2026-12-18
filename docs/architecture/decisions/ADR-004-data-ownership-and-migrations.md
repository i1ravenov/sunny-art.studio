# ADR-004: Data ownership, schemas and migrations

- **Status:** **Accepted** (2026-12-18), approved as D-01
- **Date:** 2026-12-18
- **Decision IDs:** D-01
- **Related:** ADR-001, ADR-002, ADR-008; plan §3, §4

## Context

PostgreSQL is the primary source of truth (spec §11.5). The specification lists "Persistence" as a Java responsibility (§11.2), yet requires the Python workflow to persist intermediate results, chunks and embeddings and to run RAG queries (§6.1, §8.3, §8.4, §23.5).

## Problem

Who may write which data? Who owns the schema migrations? And how do we keep a shared database from becoming hidden coupling?

## Considered alternatives

| Option | Pros | Cons |
|---|---|---|
| A. **Shared database, schema-level ownership, one migration owner** | Atomic artifact writes; no duplicate modeling; Java can serve reads directly; simple operations | The `research` schema becomes a cross-service contract |
| B. Python sends all artifacts to Java over HTTP; only Java writes | A single writer | Java models every AI artifact; large payloads (text, embeddings); writes not atomic with workflow state; chatty |
| C. Python returns artifacts in SQS messages | Asynchronous | Size limits, ordering, dual writes; same duplicate modeling as B |
| D. A separate database per service | Strong isolation | Contradicts the single source of truth; reads need cross-service calls or replication |

## Decision

Adopt **A**:

| Schema | Writer | Readers | DDL owner |
|---|---|---|---|
| `app` | Backend (`sunny_backend` role) | Backend. The AI service reads only the views `app.worker_execution_v` and `app.worker_document_v`. | Flyway (backend) |
| `research` | AI service (`sunny_ai` role) | Backend (read-only, through `JdbcClient` read models) | Flyway (backend) |
| `langgraph` | AI service (checkpointer) | AI service only | The `langgraph-checkpoint-postgres` library (documented exception) |

Rules:

1. Each table has exactly one writing service. **Database grants enforce this.**
2. Migrations live in `backend/src/main/resources/db/migration` and run through Flyway (`sunny_migrator` role). The Python service checks at readiness that `flyway_schema_history` has reached the minimum version it expects (its role gets read access to that table).
3. Cross-schema reads are limited to tables, columns and views documented in `docs/architecture/data-model.md`. Undocumented columns are private and may change freely.
4. The backend maps `research` rows to public DTOs and never exposes them verbatim.
5. A CI **schema-drift test** runs the migrations and checks that the columns the Python repositories use (declared in one module) exist with the expected types.
6. **Project deletion is the one cross-boundary write.** `research` tables reference `app.project` (and `app.research_execution` where relevant) with `ON DELETE CASCADE`. Deleting a project in the backend removes its research rows in the same transaction. PostgreSQL runs referential actions with the privileges of the referencing table's owner, so the backend role still has no `DELETE` grant on `research` (confirmed by the Phase 1 grant test). S3 objects are removed by project prefix afterwards, and checkpoints by the AI service. Deleting a single document is *not* a cascade: it goes through a message to the AI service, which keeps the evidence quotes (D-18g).

## How it works

Database roles turn an architectural rule into an enforced constraint: a bug that makes Python write `app.project` fails with "permission denied" instead of silently corrupting data. Keeping all migrations in one tool and one ordered history removes the "which service migrates first" problem.

## Consequences and trade-offs

- A change to `research` tables needs a coordinated migration plus Python change, and possibly backend read-model changes. These are reviewed together in one pull request in the monorepo.
- The backend depends on the shape of the `research` schema. This is accepted: it is documented, versioned through migrations and checked in CI.
- Role bootstrap adds a small step to local setup and AWS provisioning.

## Revisit when

The AI service needs to scale or deploy on a cadence the shared schema blocks, or a second backend team takes ownership of parts of the schema.
