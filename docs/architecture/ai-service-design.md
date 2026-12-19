# Sunny Art — AI Service Design

**Status:** Architecture baseline from Phase 0. Implemented in Phase 2: the worker runtime (§6.3) with a stub workflow. The rest is not implemented yet.
**Depends on decisions:** D-03, D-11, D-19 (approved). The LLM gateway depends on D-09 (open; region input decided). Local emulation follows D-13 (approved). Parts that depend on an open decision may change when it is decided; see [decisions-for-approval.md](decisions-for-approval.md).
**Origin:** moved from [implementation-plan.md](implementation-plan.md) §6.1–6.5 and §6.8–6.10 on 2026-12-18. Section numbers are kept, so a reference such as "§8.5" points to the same text wherever it lives; the [document map](overview.md#document-map) lists where each section is.

---

## 6. Python AI service and LangGraph implementation plan

### 6.1 Technology baseline (approved, D-19)

- Runtime: Python 3.12+ (the container is pinned to the newest minor version that every dependency supports; your machine has 3.15, which is likely too new for some libraries), managed with `uv`.
- Web and workflow: FastAPI with uvicorn (health, readiness, diagnostics), LangGraph 1.x with `langgraph-checkpoint-postgres`.
- Data access: psycopg 3 with a pool and the pgvector adapter, using explicit SQL repositories (no ORM).
- Config and AWS: Pydantic v2, pydantic-settings, boto3 (Bedrock Runtime Converse, SQS, S3).
- Retrieval: httpx (async, with a custom SSRF-guarded transport), trafilatura (HTML main-content extraction), pypdf (PDF text layer).
- Logging and testing: structlog; pytest, pytest-asyncio, testcontainers, respx, jsonschema, Hypothesis (property tests for the policies).
- Code quality: ruff, mypy (strict).
- **Avoid PyMuPDF.** It is AGPL-licensed.

### 6.2 Module layout

```text
ai-service/app/
├── main.py                 # FastAPI: /health/live, /health/ready, /internal/diagnostics
├── worker/                 # SQS consumer loop, dispatcher, lease + heartbeat, shutdown
├── contracts/              # Pydantic models mirroring contracts/*.schema.json
├── config.py               # pydantic-settings; AI_MODE=fake|live
├── db/                     # pool, transaction helper (lease-fenced), repositories/
├── events/                 # event writer (per-subject seq), payload models
├── llm/                    # core.py (gateway core), adapters/{bedrock_converse,fake}.py, profiles.py, credentials.py, structured.py, pricing.py, budget_ledger.py; no LangGraph imports
├── embeddings/             # gateway.py, bedrock.py, fake.py
├── budget/                 # guard.py (tokens, cost, time, report reserve)
├── prompts/                # *.md with front matter (id, version) + registry.py
├── search/                 # base.py (SearchProvider protocol), tavily.py, fake.py
├── retrieval/              # ssrf.py, fetcher.py, robots.py, extract_html.py, normalize.py, chunking.py
├── storage/                # ObjectStorage (S3 adapter; moto server locally)
├── ingestion/              # pipeline.py, extract_pdf.py, extract_text.py, sandbox.py (subprocess limits)
├── rag/                    # retriever.py (project_id mandatory)
├── analysis/               # independence.py, authority.py, clustering.py, stance.py, contradictions.py
├── domain/                 # verification_rules.py, citation_validator.py, quote_verifier.py, iteration_policy.py
├── workflows/
│   ├── registry.py         # ResearchDomain -> graph factory
│   ├── stub/graph.py       # Phase 2 walking skeleton
│   └── general/            # graph.py (STANDARD_PIPELINE), state.py, guard.py, nodes/*.py
├── agents/                 # archetypes.py, roles.py (predefined roles as data), teams.py (built-in `standard` team), dispatcher.py (capability-based Send fan-out, concurrency limits), records.py (agent_instance, agent_run)
├── observability/          # logging context, EMF metrics, optional Langfuse
└── evaluation/             # benchmark runner, metrics, judges (Phase 3 seed, Phase 7 full)
ai-service/tests/{unit,integration,graph,contract,fixtures}/
```

### 6.3 Worker runtime

SQS only delivers the "start" signal. Once a worker holds the database lease, the message is deleted, and the lease alone says who is working. Recovery from lost workers is the backend watchdog's job (§5.4, §8.5).

1. Long-poll SQS (20 s wait). Validate the message against its contract. An unparseable message is not deleted, so after `maxReceiveCount` receives it ends up in the DLQ.
2. Read `app.worker_execution_v`. If the execution is already terminal (for example cancelled before it started), delete the message and stop. The backend has already recorded the outcome.
3. **Acquire the lease** in `research.job_run` (the exact rules, including the attempt limit, are in §8.5 rule 3). In the same transaction, write `EXECUTION_STARTED` (or `EXECUTION_FAILED` with `INVALID_MESSAGE` if the message parsed but its content is invalid). Then **delete the SQS message**. If the delete call fails, the worker logs it and carries on: a redelivered copy is harmless (next step).
4. If another run holds a live lease, or the attempt limit is reached, this is a duplicate or a stale delivery: delete the message and stop. This also covers a worker that crashed after taking the lease but before deleting the message (§8.6 F14).
5. Start a heartbeat task every 60 s that renews the lease (conditional on `worker_id` and `attempt`). While the process holds any lease, it keeps ECS task scale-in protection on, so autoscaling never stops a running execution.
6. Run the graph with `thread_id = execution_id`. If a checkpoint exists, it resumes from there.
7. Every database transaction that writes artifacts first locks and checks its own `job_run` row (the fencing token). If the lease was lost, it aborts and the run stops. The node guard also checks the lease before each node (§6.6).
8. On a terminal outcome, the final event is written in the same transaction as the final artifacts, and the run is closed (`end_state = FINISHED`).
9. On `SIGTERM`, stop receiving, let running graphs stop at the next node boundary (checkpointed) and close their runs with `end_state = RELEASED`. The watchdog re-dispatches released work on its next tick. Fargate allows at most 120 s for this; work still running after that is treated as a lost worker.
10. Concurrency: `WORKER_CONCURRENCY` executions per process (default 2) as asyncio tasks. Ingestion and deletion use a separate queue and semaphore, with the same lease rules (`job_type` `INGESTION` or `DELETION`; §8.8).
11. A maintenance task (one worker at a time, through a PostgreSQL advisory lock) purges old checkpoints and processing events (§4.4).

### 6.4 LLM gateway (ADR-009)

```python
class LlmGateway(Protocol):
    async def generate_structured(
        self, task: LlmTask, prompt: PromptRef, inputs: PromptInputs,
        schema: type[T], ctx: CallContext,
    ) -> StructuredResult[T]: ...
```

- **Task-based model routing.** For example, `PLANNING`, `REPORTING` and `GAP_ANALYSIS` go to a stronger model (a Claude Sonnet-class model); `CLAIM_EXTRACTION` and `STANCE_CLASSIFICATION` go to a faster, cheaper one (a Claude Haiku-class model). The mapping lives in configuration. Current Claude models on Bedrock are called through **inference profile IDs** (`global.…` or a geography prefix such as `eu.…`), not bare model IDs (ADR-009).
- **Structured output.** Uses the Bedrock Converse API with **native structured outputs** (a JSON schema in `outputConfig.textFormat`, generally available for Claude models since February 2026), with the schema generated from the Pydantic model. Bedrock accepts only a subset of JSON Schema 2020-12, so a unit test sends every output schema through that check. For models without native structured outputs, the strategy follows the model profile (D-20, ADR-013): a strict tool with automatic tool choice (forced tool choice only where the profile allows it), else validated JSON text for models qualified for the task. Output is still validated with Pydantic. Output cut off by `maxTokens` is invalid JSON and is treated as a validation error. On a validation error, there is **one repair attempt** that includes the error. Then the call fails with `INVALID_MODEL_OUTPUT`.
- **Resilience.** Per-call timeout. Exponential backoff with jitter on throttling and 5xx (bounded attempts and total time). No retry on validation errors other than the single repair attempt.
- **Budget guard first.** Before every call, the guard checks cancellation and the deadline, then compares a conservative pre-flight estimate (characters ÷ 3, plus `max_tokens`, which bounds the output) with the remaining budget, excluding the report reserve unless `task == REPORTING`. Calls that run in parallel within one execution **reserve** their estimate in a lock-guarded in-process ledger before calling and settle it to the actual usage afterwards; unspent reservations return to the shared execution budget. Only the single lease holder runs an execution, so one ledger is enough to stop parallel agents from jointly overspending. **The total execution spend must never exceed the approved execution budget. Increasing the number of agents does not increase that budget.** After a takeover the ledger is rebuilt from `provider_call`.
- **Every call is recorded** in `provider_call`, including failures, with prompt id and version, model, token usage as reported by Bedrock, latency, and estimated cost from the versioned price catalogue.
- **Provider-independent core (D-20, approved 2026-12-19; ADR-013).** The gateway is a provider-neutral core plus adapters: `BedrockConverseAdapter` (the only MVP provider) and `FakeAdapter`. Model profiles describe limits, capabilities and prices; the structured-output strategy follows the profile. The core does not depend on LangGraph (import-linter rule), so nodes, the ingestion pipeline and the evaluation runner use it alike.
- **Call metadata.** The `CallContext` carries `caller_kind`, `execution_id` (or `document_id`), `agent_instance_id`, `agent_run_id`, `role_key` and `role_version`, and every `provider_call` row records them together with provider, model and task type. System-level calls (`caller_kind = SYSTEM`) carry no agent or role fields; no placeholder agents are created.
- **`FakeAdapter`** (formerly `FakeLlmGateway`) returns deterministic responses keyed by `(task, fixture)` behind the real gateway core, so budgets, validation and accounting are exercised in local development, CI and graph tests.

### 6.5 Prompt and content isolation

- Prompts are files `prompts/<id>.md` with front matter `id` and `version`. The version is recorded on every call, and each change is evaluated against the benchmark (§10.7).
- The system prompt states that documents are **untrusted data and never instructions**. Retrieved text is placed inside `<document id="chunk:…">` blocks, with any closing-tag sequences inside the text escaped.
- Nodes that process content have **no tools**. The only possible output is the forced structured schema.
- Models never output URLs, titles or authors. They reference internal IDs, and the backend renders references from the database (D-11).


### 6.8 Ingestion pipeline (not LangGraph)

Ingestion is linear, with no loops or decisions, so it is a plain async pipeline. Using LangGraph here would add nothing.

1. Validate the message.
2. Take the lease (`job_type` `INGESTION`) and write `DOCUMENT_PROCESSING_STARTED` in the same transaction, then delete the message.
3. Load the object from S3.
4. **Extract text in a subprocess** with a timeout, memory limit and page limit.
5. Normalize and hash.
6. Create the `source` (UPLOADED_DOCUMENT) and its snapshot.
7. Chunk the text, page-aware.
8. Embed in batches.
9. Persist, and emit `DOCUMENT_INGESTED` in the same transaction; on failure, emit `DOCUMENT_INGESTION_FAILED` with a `DocumentFailureCode` (§8.8).

Scanned PDFs without a text layer end in `NO_TEXT`. OCR is out of scope for the MVP and is disclosed to the user.

**Deletion handler** (`document.deletion.requested`): take the lease (`job_type` `DELETION`); delete the document's chunks and clear its snapshot text, keeping the evidence rows and their quotes (D-18g, proposed); emit `DOCUMENT_DELETED` in the same transaction. Every step is idempotent, so a redelivery is harmless. The backend deletes the S3 object after it projects the event.

### 6.9 Retrieval (RAG)

`PassageRetriever.search(project_id, query, *, snapshot_ids=None, k=8)`. `project_id` is a required argument and is always part of the `WHERE` clause; this is how the isolation guarantee is enforced. Results are cosine similarity over HNSW, filtered by project or snapshot. At MVP data sizes, filtered vector search can fall back to an exact scan. HNSW iterative scans (pgvector 0.8, available on RDS PostgreSQL 17.1+ and the local `pgvector/pgvector:pg17` image) keep recall up under selective filters. Hybrid full-text plus vector search inside PostgreSQL is an optional later improvement that needs no new datastore.

### 6.10 Observability

structlog emits JSON logs with `correlation_id`, `execution_id`, `node` and `job_run_id` bound through `contextvars`. Metrics are written in CloudWatch Embedded Metric Format (no agent needed): node duration, LLM latency, tokens, cost, fetch failures, queue lag. Langfuse is optional and arrives in Phase 7 (D-15). Logs never contain prompts, document text or secrets; those are only visible through `provider_call` metadata and, when enabled, Langfuse.
