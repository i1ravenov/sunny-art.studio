# Sunny Art — Configurable Agent Teams: Architecture Proposal

**Status:** **Partly approved** (2026-12-19). D-20 and D-28 to D-33 are approved with your clarifications (§0) and written into the canonical documents. D-34 to D-39 are deferred; the post-MVP parts of this document remain a proposal. Nothing is implemented yet.
**Extends:** [model-routing-and-byok.md](model-routing-and-byok.md) (provider-independent gateway, model routing, BYOK, embeddings; D-20 approved, D-21 to D-27 still open). This document covers agent teams and revises that proposal where the two meet (§17).
**ADR:** [ADR-015](decisions/ADR-015-configurable-agent-teams.md) (accepted for D-28 to D-33). **Decisions:** D-28 to D-33 approved, D-34 to D-39 deferred (§18).

---

## 0. Approval record (2026-12-19)

You approved **D-20 and D-28 to D-33** with the clarifications below. They are written into this document, ADR-013, ADR-015, the data model, the AI service design and the Phase 3 roadmap. **D-34 to D-39 stay deferred.** The remaining sections still describe the long-term design; where a section goes beyond the MVP it says so.

| Decision | Your clarifications | Where it is written |
|---|---|---|
| D-20 LLM gateway | Every LLM call records `execution_id`, `agent_instance_id`, `agent_run_id`, role (`role_key` and `role_version`), provider, model and task type. The gateway does not depend on LangGraph. System-level calls (for example embeddings or evaluation) are supported without inventing agent identities. | §8.6; ADR-013; ai-service-design §6.4; data model `provider_call` |
| D-28 Configuration hierarchy | Archetype → Role → Team Specification → Agent Instance → Agent Run. A versioned configuration snapshot is frozen for every execution. Custom roles must not expand archetype capabilities, tools or output schemas. | §3, §5.3, §11; ADR-015 |
| D-29 Dispatcher | Work is dispatched by capability (work type), never by hard-coded role names. Concurrency limits stay under our own explicit control. Phase 3 uses one built-in team equivalent to the planned research pipeline. | §8.2, §8.3; ADR-015 |
| D-30 Execution lease | One lease per execution; all its agents run in the same worker. Phase 3 load tests measure database lock contention, transaction latency, event ordering and fencing correctness. | §8.7; ADR-002 clarification; plan Phase 3 |
| D-31, D-32 Evidence and communication | All agent outputs pass the same evidence validation and citation checks. Agents communicate exclusively through validated research artifacts; no free-form agent-to-agent chat. | §9; ADR-006 clarification; ADR-015 |
| D-33 Agent persistence | Minimal `agent_instance` and `agent_run` persistence in Phase 3: agent identity, role and configuration snapshot, task type, result, timestamps, model and provider, available token and cost usage. Idempotency and fencing preserved. Existing research artifacts are referenced, never duplicated. Agent statuses stay separate from execution statuses. No team configuration UI and no user-configurable teams in Phase 3. | §7.3, §15; data model §4.3; plan Phase 3 |
| Execution budget | "The total execution spend must never exceed the approved execution budget. Increasing the number of agents does not increase that budget." Reservations are concurrency-safe; unspent allocations return to the shared execution budget. | §12 |

**Scope boundaries (your decision):** BYOK, multiple providers, custom roles, dynamic agent creation and distributed execution across workers are not part of the MVP. **Amazon Bedrock AgentCore is not part of the current implementation scope**; Sunny Art keeps LangGraph and its own orchestration. Phase 1 and Phase 2 are unchanged.

## 1. Summary

Sunny Art should eventually let users choose how many agents work on an execution, which predefined (and later custom) roles they play, how they collaborate, which model each one uses, what instructions and tools each one gets, and what share of the budget each one may spend.

**Recommendation in short:**

- **Agents are configured, not coded.** Platform code provides a small set of **role archetypes** (planner, researcher, claim extractor, report writer, …): each has fixed output schemas, prompts and allowed tools. A **role** is a versioned definition built on one archetype. A **team specification** lists slots (role, count, model, instructions, tool limits, budget share) and a **collaboration pattern**. At execution start the team is resolved, snapshotted, and turned into **agent instances**; each piece of work an instance does is an **agent run**.
- **The orchestrator is generic.** A pattern is a versioned LangGraph template whose stages ask for *kinds of work*. A dispatcher matches work items to whichever instances can do that kind of work and fans out with LangGraph's `Send`, under our own concurrency limits. No list of agents is written into the orchestrator.
- **Collaboration goes through a shared blackboard, not chat.** Agents read typed context assembled from the research database and write typed artifacts that pass the same deterministic checks as today. There is no free-form agent-to-agent conversation, and one agent's output is untrusted data to every other agent.
- **Evidence integrity doesn't depend on the team.** Quote verification, rule-based verification statuses and citation validation (D-11) run on every artifact whichever agent produced it. Team configuration changes who does the LLM work, never the rules that judge it.
- **One lease per execution stays.** All agents of an execution run inside the worker that holds the execution's lease (D-03), so fencing, sequence numbers and recovery are unchanged.
- **The MVP stays manageable.** Phase 3 builds its planned graph on these seams with one built-in default team (one instance per predefined role), which behaves exactly like the planned pipeline. User-facing team configuration, custom roles, dynamic agent creation, BYOK and other providers are post-MVP.

## 2. Findings: where the current design meets agent teams

| # | Finding | Consequence | Proposal |
|---|---|---|---|
| T-1 | The research workflow is a fixed graph of nodes (research-workflow §6.6). "Agent" has no definition beyond an LLM task. | A configurable team needs a model of roles, instances and work, and an orchestrator that is not a fixed list of nodes. | Archetype → role → team slot → instance → run (§3), and a pattern-plus-dispatcher orchestrator (§8). |
| T-2 | Evidence integrity rests on deterministic gates: verified quotes, rule-based statuses, citation validation (ADR-006, accepted). | If a team or a custom role could change those gates, research quality would depend on configuration. | Invariant: every agent's output passes the same gates; roles cannot define new output schemas (D-31). |
| T-3 | The product requires bounded, observable and reproducible workflows (CLAUDE.md §3, §5). | Free-form multi-agent conversation is unbounded in cost, hard to reproduce, and lets a prompt injection in one source spread to every agent. | Blackboard plus typed work items; agent messages, when added, are typed records treated as untrusted data (D-32). |
| T-4 | One `job_run` lease per execution with fencing on every write (D-03, accepted). | Running agents in separate workers would need a lease per agent run and a new recovery design. | All agents of an execution run in the lease holder's process; distribution is a deferred decision (D-30, D-39). |
| T-5 | Every write transaction locks the execution's `job_run` row, which also serializes event sequence numbers. | Many parallel agents serialize on that row lock. Transactions are short, so this is acceptable at the planned parallelism, but it is the first limit to watch. | Keep transactions short; measure lock wait in Phase 3 load tests; parallelism caps (§12). |
| T-6 | LangGraph runs `Send` branches in parallel and saves completed branches' writes, but a step is transactional: if one branch raises, none of that step's state updates apply. LangGraph's `max_concurrency` setting exists, but its docs don't define what it limits. | An exception in one agent would discard its siblings' state updates; parallelism can't rely on `max_concurrency` alone. | Agent runs catch their own failures and record them (§10); concurrency is enforced by our own semaphores (§8.3). Database artifacts are already idempotent, so re-running is safe. |
| T-7 | The budget guard is per execution, with in-process reservations for parallel calls (ai-service-design §6.4). | A good base, but there is no per-agent allocation and no per-agent usage record. | Budget hierarchy and `provider_call.agent_run_id` (§12). |
| T-8 | Content-processing nodes have no tools; tools (search, fetch, retrieval) are deterministic nodes (ai-service-design §6.5). | Per-agent tool permissions must not weaken this. | Tools are executed only by platform code on an agent's behalf, checked against the agent's effective permissions (§13). |
| T-9 | `ExecutionConfig` v1 snapshots limits only. | Reproducing a team run needs the resolved team, roles and routing. | Additive optional `team` and `modelRouting` blocks (§16). |
| T-10 | The BYOK proposal used "agent" to mean a role and routed by `AGENT` target. | Ambiguous once several instances share a role. | Routing targets become `ROLE`, `TASK`, plus team slot and instance (§17). |
| T-11 | More agents multiply LLM calls. | The total execution spend must never exceed the approved execution budget. Increasing the number of agents does not increase that budget. | The execution budget stays fixed; more agents means a smaller share each; concurrency-safe reservations; limits on instances and parallelism (§12). |

## 3. Concepts

| Concept | Defined by | What it is |
|---|---|---|
| **Role archetype** | Platform code (versioned) | A kind of agent behavior: the tasks it performs, their prompts and Pydantic output schemas, the work-item types it accepts, the maximum tool set, model capability requirements. Examples: `PLANNER`, `RESEARCHER`, `CLAIM_EXTRACTOR`, `REPORT_WRITER`. |
| **Role** | Data: the platform catalogue (predefined) or a user (custom, later) | A named, versioned, immutable definition on one archetype: display name, description, extra instructions, a tool set no larger than the archetype's, a default model, a budget weight. |
| **Team specification** | Data: system templates, or users and projects (later) | Versioned, immutable: a collaboration pattern plus a list of **slots**. A slot is a role, a number of instances, and optional model, instructions, tool narrowing, budget share and concurrency. |
| **Collaboration pattern** | Platform code (versioned LangGraph template) | How work flows between stages: for example `STANDARD_PIPELINE` (MVP), later `REVIEW_LOOP`, `ORCHESTRATED`. |
| **Agent instance** | Created at execution start from the snapshot (later also by the orchestrator, within policy) | One concrete agent in one execution, with its effective model selection, instructions, tool permissions and budget allocation. Several instances may share a role. |
| **Work item** | The orchestrator, from artifacts | A typed unit of work: "plan the execution", "write queries for subquestion S", "extract claims for subquestion S", "write the report". |
| **Agent run** | The dispatcher | One instance working on one work item in one iteration, one attempt. LLM calls and tool calls belong to a run. |
| **Blackboard** | The `research` schema | Plans, sources, chunks, claims, evidence, assessments, reports: the shared state every agent reads (through context builders) and writes (through validators). |

## 4. Architecture overview

```mermaid
flowchart TB
    subgraph BE["Java backend (owns configuration)"]
        RR["Role registry<br/>(catalogue + custom roles)"]
        TC["Team configurations<br/>(user, project templates)"]
        RS["Resolver<br/>team + routing + limits → snapshot"]
    end
    SNAP[("research_execution.config<br/>ExecutionConfig snapshot")]
    subgraph AI["Python AI service (owns orchestration)"]
        OR["Orchestrator<br/>pattern graph (LangGraph)"]
        DP["Dispatcher<br/>work items → instances, Send fan-out,<br/>concurrency limits"]
        AR["Agent runtime<br/>context builder · tool executor · LLM gateway"]
        GT["Deterministic gates<br/>quote verifier · rules · citation validator"]
    end
    BB[("Blackboard: research schema<br/>artifacts, agent instances, agent runs")]
    RR --> RS
    TC --> RS
    RS --> SNAP
    SNAP --> OR --> DP --> AR
    AR -->|candidate artifacts| GT -->|validated writes| BB
    BB -->|typed context| AR
```

## 5. Agent Role Registry

### 5.1 Archetypes and predefined roles (aligned with the existing graph)

| Archetype | Predefined role | Tasks (existing `provider_call.task`) | Work item | Max tools | Phase in MVP |
|---|---|---|---|---|---|
| `PLANNER` | `planner` | `plan.create`, `plan.revise` | Execution | none | 3 (revise: 6) |
| `RESEARCHER` | `researcher` | `queries.generate` | Subquestion | `WEB_SEARCH`, `FETCH_URL`, `PROJECT_RETRIEVAL` (run by platform code, §13) | 3 (retrieval: 5) |
| `CLAIM_EXTRACTOR` | `claim_extractor` | `claims.extract` | Subquestion (with its snapshots) | none | 3 |
| `EVIDENCE_ANALYST` | `evidence_analyst` | `stance.classify` | Claim cluster | `PROJECT_RETRIEVAL` | 4 |
| `CONFLICT_CHECKER` | `conflict_checker` | `conflict.check` | Claim pair batch | none | 4 |
| `GAP_ANALYST` | `gap_analyst` | `gaps.analyze` | Iteration | none | 6 |
| `REPORT_WRITER` | `report_writer` | `report.generate`, `report.repair` | Execution | none | 3 |
| `REVIEWER` (post-MVP) | `reviewer` | `draft.review` | Report draft or claim set | none | Track T3 |

Deterministic steps (source selection, fetching, quote verification, verification rules, citation validation, the iteration policy, finalization) are **not agents**. They are platform steps that run the same way for every team.

### 5.2 Role definition (data)

`roleKey`, `version`, `archetype`, `displayName`, `description`, `instructions` (an addendum, size-limited, placed below the platform's system prompt), `toolPermissions` (a subset of the archetype's), `defaultModel` (a model profile id, optional), `requiredCapabilities` (inherited from the archetype, may only be tightened), `budgetWeight`, `status`. Role versions are immutable; a change creates a new version.

### 5.3 Custom roles (post-MVP, track T6)

A custom role is a **parameterization of an existing archetype**: instructions, a narrower tool set, a model, a weight. It cannot expand the archetype's capabilities, tools or output schemas, or define new tasks (D-28, approved), and it cannot remove the platform's safety instructions. Its output therefore passes the same validators as a predefined role. Truly new behavior (a new archetype) is platform code, reviewed like any other code.

### 5.4 Where definitions live

- Archetypes: AI-service code, versioned with the workflow.
- Predefined roles: a catalogue file. Phase 3 keeps it inside the AI service; from track T1 it is a shared contract under `contracts/catalog/` read by both services.
- Custom roles: `app.agent_role` and `app.agent_role_version`, written by the backend.

## 6. Agent Team Configuration

### 6.1 Team specification (example)

```json
{
  "teamSchemaVersion": 1,
  "pattern": { "key": "STANDARD_PIPELINE", "version": 1 },
  "slots": [
    { "slotKey": "plan",    "role": { "key": "planner", "version": 1 },         "count": 1 },
    { "slotKey": "search",  "role": { "key": "researcher", "version": 1 },      "count": 2, "assignment": "PARTITION_BY_SUBQUESTION" },
    { "slotKey": "extract", "role": { "key": "claim_extractor", "version": 1 }, "count": 3, "maxConcurrentRuns": 2,
      "model": { "profileId": "bedrock-eu-claude-haiku-x" } },
    { "slotKey": "write",   "role": { "key": "report_writer", "version": 1 },   "count": 1,
      "instructions": "Prefer short sections for non-specialist readers." }
  ],
  "limits": { "maxAgentInstances": 8, "maxParallelAgentRuns": 4 },
  "budget": { "allocation": "BY_WEIGHT" }
}
```

### 6.2 Validation

- Every stage of the pattern has at least one slot whose archetype accepts that stage's work type (otherwise the team can't complete the pattern).
- Counts and parallelism stay within the snapshot's limits and the user's plan.
- A slot's tools ⊆ role's tools ⊆ archetype's tools; a slot's instructions are size-limited and only add to the role's.
- A slot's model meets the archetype's capability requirements and the policy (ADR-013).
- Budget shares sum to at most the non-reserved budget (§12).

### 6.3 Templates and levels

| Level | Holds | Available |
|---|---|---|
| System | Built-in templates: `standard` (one instance per role, the MVP behavior), later `parallel-research`, `review-loop` | MVP (`standard` only, not user-visible) |
| User | Saved team specifications and a default | Track T1 |
| Project | A default team specification | Track T1 |
| Execution | The team chosen at start, optionally with overrides of counts and models | Track T1 |

**Team selection picks one whole specification** (execution, else project default, else user default, else system `standard`). Team structures are not merged across levels: merging slot lists from several places would make the effective team hard to predict. Model routing preferences, by contrast, do merge (ADR-013), and an explicit model in the team specification wins over them (§17).

## 7. Agent Instance and Agent Run models

### 7.1 Materialization

At execution start the AI service reads the snapshot and creates one `agent_instance` per slot and count, with the effective model selection, instructions hash, tool permissions and budget allocation. In the MVP, instances are created only from the snapshot (`created_by = CONFIG`).

**Dynamic creation (track T7).** An orchestrating agent may propose a new instance through a typed spawn request (role, reason, requested budget). Deterministic admission control accepts it only if the snapshot's policy allows that role to be spawned, the instance limit and budget allow it, and the role's tools are permitted. Accepted instances are recorded with `created_by = ORCHESTRATOR`, the parent instance and the reason. The orchestrating model never creates agents directly.

### 7.2 Lifecycle

```mermaid
stateDiagram-v2
    [*] --> READY: materialized from snapshot (or admitted spawn)
    READY --> ACTIVE: first run starts
    ACTIVE --> ACTIVE: further runs
    ACTIVE --> DONE: pattern needs no more work from it
    READY --> DONE: never needed (no work of its type)
    ACTIVE --> EXHAUSTED: its budget allocation is spent
    ACTIVE --> FAILED: required work failed after retries and reassignment
    READY --> CANCELLED: execution cancelled
    ACTIVE --> CANCELLED: execution cancelled
```

Agent runs: `QUEUED → RUNNING → SUCCEEDED | FAILED | SKIPPED | CANCELLED`. A run is identified by `(agent_instance_id, work_item_type, work_item_ref, iteration_no, attempt)`, so a re-run after a crash is idempotent.

These are **not execution statuses**. The execution state machine (§8.3 of messaging.md, ADR-005) is unchanged; agent and run states are tracked separately and summarized in the execution's progress.

### 7.3 Minimal persistence in Phase 3 (D-33, approved)

Phase 3 records the built-in team's agents in two tables (definitions in data-model §4.3):

- **`agent_instance`**: one row per agent of the execution, created when the execution starts: agent identity, the team specification and slot it came from, role key and version, archetype, provider and model, tool permissions and an instructions hash (the frozen configuration of that agent), status and timestamps.
- **`agent_run`**: one row per piece of work: the capability (work type) and work item, iteration, attempt, the `job_run` attempt that ran it, status, failure code, references to the artifacts it produced (ids only, never content), token and estimated-cost totals summarized from its provider calls, and timestamps.

Rules: both tables are written only inside lease-fenced transactions; natural unique keys make every write idempotent; a run's totals are written in the same transaction that closes it and always equal the sum of its `provider_call` rows; agent and run statuses are separate from the execution's status and never drive the execution state machine. No team configuration UI and no user-configurable teams in Phase 3.

## 8. Orchestration in LangGraph

### 8.1 Patterns and stages

A pattern is a versioned LangGraph template. Its stages request work types; they don't name agents. `STANDARD_PIPELINE` matches the planned research graph:

```mermaid
flowchart LR
    P["plan<br/>(work: EXECUTION → PLANNER)"] --> Q["queries<br/>(SUBQUESTION → RESEARCHER) ×N"]
    Q --> S["search · select · fetch<br/>(platform steps)"]
    S --> X["extract<br/>(SUBQUESTION → CLAIM_EXTRACTOR) ×N"]
    X --> V["verify · assess<br/>(deterministic gates)"]
    V --> D{"decide iteration<br/>(policy)"}
    D -->|continue| Q
    D -->|stop| W["write report<br/>(EXECUTION → REPORT_WRITER)"]
    W --> C["validate citations<br/>(deterministic)"] --> F["finalize"]
```

### 8.2 Dispatcher

For a stage, the dispatcher lists the stage's work items (for example one per open subquestion), finds instances whose archetype declares the capability that work type needs, assigns items by the slot's strategy (`PARTITION_BY_SUBQUESTION`, `ROUND_ROBIN`, `LEAST_LOADED`), and returns one `Send` per run. LangGraph runs them in parallel; a reducer merges their results (ids only, as the state already holds ids). The orchestrator therefore works with any number of instances, including one. **Patterns and the dispatcher never refer to role names** (D-29): they match capabilities, and role keys are labels recorded for reporting and routing. Phase 3 uses one built-in team, `standard`, equivalent to the planned research pipeline.

### 8.3 Controlled parallelism

Parallelism stays under our own explicit control (D-29); LangGraph's `max_concurrency` is not relied on:

1. Per execution: `maxParallelAgentRuns` (a semaphore in the lease holder).
2. Per instance: `maxConcurrentRuns` from the slot (default 1).
3. Per provider credential and model: the gateway's rate limiter (model-routing proposal §7.4).
4. Per worker process: the existing `WORKER_CONCURRENCY` for executions.

### 8.4 Failure inside a fan-out

Each run catches its own exceptions, records the run as `FAILED` with a code, and returns a result to the reducer. Nothing raises out of a `Send` branch except cancellation and lease loss, which must stop the whole execution anyway. This avoids LangGraph discarding sibling branches' state updates when one branch raises (T-6).

### 8.5 Checkpoints and resume

Checkpoints and idempotent artifact writes work as planned (D-04, approved). On resume, completed runs are found in `agent_run` (status `SUCCEEDED`) and their work items are not dispatched again; unfinished runs start a new attempt.

### 8.6 LLM gateway boundary (D-20, approved)

- **Independent of LangGraph.** The gateway package (`llm/`) imports nothing from LangGraph or from `workflows/`; an import-linter rule enforces it. Nodes, the ingestion pipeline and the evaluation runner all call the same gateway.
- **Call metadata.** Every call carries a `CallContext` and every `provider_call` row records: `caller_kind` (`AGENT` or `SYSTEM`), `execution_id` (or `document_id` for ingestion), `agent_instance_id`, `agent_run_id`, `role_key` and `role_version` (together the role id), provider, model (profile or inference profile id) and task type (`provider_call.task`, for example `claims.extract`).
- **System-level calls** (embeddings during ingestion, evaluation judges, maintenance) use `caller_kind = SYSTEM` with the agent and role fields empty. No placeholder agents are created; a database check requires the agent fields to be all set for `AGENT` and all empty for `SYSTEM`.

### 8.7 Lease, fencing and load measurement (D-30, approved)

All agents of an execution run in the worker that holds the execution's `job_run` lease. Every write by any agent, including `agent_instance` and `agent_run` rows, goes through the existing lease-fenced transaction (lock and check the execution's `job_run` row first). Phase 3 load tests measure, with fan-outs above the parallel cap:

- lock wait on the execution's `job_run` row (database lock contention);
- write-transaction latency (p50, p95, p99);
- event ordering: per-subject `seq` stays gap-free and in commit order;
- fencing correctness: a worker whose lease was taken over writes nothing after the takeover, including agent rows.

The results go into the Phase 3 notes and decide whether the parallel cap needs adjusting; D-39 (distributed runs) is revisited only if these limits bind.


## 9. Communication and shared context

1. **Blackboard (MVP).** Agents communicate only through artifacts in the `research` schema: the planner's subquestions become the researchers' work items, the researchers' sources become the extractors' inputs, and so on. Every write passes the deterministic validators before other agents can see it.
2. **Context builders.** For each archetype a deterministic context builder selects what the agent sees (for example, the report writer sees claims, verified quotes, assessments and limitations, but not raw web pages), sized to the selected model's context window (model-routing proposal §7.3).
3. **Agent notes (track T3).** Collaboration patterns such as review loops add typed notes (`CRITIQUE`, `HANDOFF`, `QUESTION`) with references to artifacts, stored in `research.agent_note` and shown in the execution's history.
4. **Containment.** Content written by another agent is **untrusted data**: it is placed in delimited blocks like retrieved documents, it can't change instructions, tools, budgets or routing, and only the deterministic orchestrator assigns work. A prompt injection that reaches one agent can at most produce bad candidate artifacts, which the gates and the citation rules still check.

## 10. Lifecycle and failure handling

| Situation | Handling | Effect on the execution (D-05) |
|---|---|---|
| A provider call fails transiently | Gateway retries, then fallback per policy (ADR-013) | None if it recovers |
| An agent run fails on an *optional* item (one subquestion's extraction) | Retry the run once; if the team has a sibling instance of the same role, reassign; otherwise mark `FAILED`, disclose it in the limitations | Continues; disclosed (single-item rule) |
| A *required* stage can't produce its result (no plan, no report possible) | Retries and reassignment exhausted | `FAILED` with the existing failure code (`PROVIDER_UNAVAILABLE`, `INVALID_MODEL_OUTPUT`, …), evidence summary as in ADR-006 decision 8 |
| An instance spends its allocation | Instance `EXHAUSTED`; its remaining items go to siblings with allocation left, or are skipped and disclosed | Continues; may end `INCOMPLETE` (`BUDGET_EXHAUSTED`) |
| Execution budget or deadline reached | Guard routes to the report stage (unchanged) | `COMPLETED`/`INCOMPLETE` |
| Cancellation | Guard before every run and call; running runs stop at their next call | `CANCELLED` (unchanged) |
| Worker lost | Lease expires; watchdog and re-dispatch as today; resume skips succeeded runs | Unchanged |

Whether a stage is required comes from the pattern, not from the team, so a team configuration can't make a required stage optional. **No new execution status and no new failure code is needed for teams.**

## 11. Configuration levels, snapshot and reproducibility

- **Every execution has a frozen, versioned configuration** (D-28). In Phase 3 that is the existing `ExecutionConfig` snapshot (limits) plus the `agent_instance` rows written at start, which record the built-in team (`standard`, version 1), each agent's role version, model and tool permissions; the workflow and prompt versions are recorded as today. From track T1, when users choose teams, the backend writes the resolved team into the snapshot itself:
- The backend resolves, at execution creation: the team specification (§6.3), routing preferences (ADR-013, revised in §17), limits (D-18) and team limits, and writes one snapshot.
- The snapshot contains: the pattern key and version; each slot with role key, version and content hash; effective models (profile ids and catalogue version), credential ids (never secrets), instructions hashes, tool permissions, budget allocations; `maxAgentInstances` and `maxParallelAgentRuns`; spawn policy (later); workflow and prompt versions are recorded as today.
- Role versions, team versions, catalogue versions, prompts and patterns are immutable once used, so the snapshot plus the code version reproduces the configuration exactly. (LLM outputs themselves are not deterministic; reproducibility here means the same configuration, recorded inputs and recorded outputs.)
- "Run again with the same team" creates a new execution with `parent_execution_id` and a copy of the snapshot, revalidated against current policy (a model may have been disabled since).

## 12. Budget allocation and usage tracking per agent

**Allocation hierarchy:**

1. The execution's limits (cost, tokens if configured, time; D-18) stay the outer bound.
2. The report reserve (best effort, ADR-006 decision 6) is held back for the report-writing stage.
3. The rest is divided among slots by weight or explicit share, then evenly among a slot's instances.
4. Each call reserves its pre-flight estimate against both the instance's allocation and the execution total.

**The total execution spend must never exceed the approved execution budget. Increasing the number of agents does not increase that budget.**

- **Concurrency-safe reservations.** One lease holder runs the execution, so a single in-process budget ledger guarded by a lock holds every reservation: a call reserves its estimate before it starts (rejected if the instance cap or the execution total would be exceeded), and settles to the actual usage when it ends. Parallel agents therefore can't jointly overspend. After a takeover, the new lease holder rebuilds the ledger from `provider_call`.
- **Unspent allocations return** to the shared execution budget: when a run settles below its reservation, or an instance finishes with allocation left, the difference is available to other agents.
- **Phase 3** enforces the execution budget (and the report reserve) with these reservations; per-instance caps come with D-35 (deferred).

**Usage tracking:** `provider_call` gains `caller_kind`, `agent_instance_id`, `agent_run_id`, `role_key` and `role_version` (§8.6), and each `agent_run` stores totals summarized from its calls (§7.3). Per-agent and per-role totals are aggregations over `provider_call`, which stays the single source of usage and cost. Artifacts already reference the provider call that created them (`created_by_call_id`), so provenance to an agent needs no change to the artifact tables. Search queries reference their provider call too; fetched sources get the run through `execution_source` from track T1.

## 13. Security boundaries and per-agent tool permissions

| Tool | Risk class | Executed by | Available |
|---|---|---|---|
| `WEB_SEARCH` | External, paid | Platform search provider (ADR-010) | MVP |
| `FETCH_URL` | External, SSRF-sensitive | `SafeFetcher` with the SSRF guard (SEC-09) | MVP |
| `PROJECT_RETRIEVAL` | Internal data | Retriever, always filtered by project (§6.9) | Phase 5 |
| `CODE_EXECUTION` | High | A sandbox, separate decision | Long-term (scientific track) |
| `LEAN_CHECK` | High | Lean kernel sandbox (CLAUDE.md §11) | Long-term (mathematical track) |

- **Effective permissions** = archetype maximum ∩ role ∩ slot. They are recorded on the instance and in the snapshot.
- **The model never executes anything.** In the MVP, tools are run by platform steps on the agent's behalf (as planned). When an archetype later lets a model request tools, every request goes through a `ToolExecutor` that checks the instance's permissions, validates arguments, applies the SSRF guard, rate limits and budget, and records the call. There is no shell tool and no tool defined by users.
- **Instructions are not authority.** Role and slot instructions are placed below the platform's system prompt and can't widen tools, budgets or data access. They are size-limited and stored with the version that used them.
- **Isolation.** Custom roles and team specifications are owner-scoped like every other resource; executions can use only their owner's roles, teams and credentials (ADR-014).
- **Untrusted inter-agent content** as in §9.

New requirements for security.md (on approval): SEC-35 tool permissions checked by platform code per call; SEC-36 instructions can't override system rules or widen permissions; SEC-37 inter-agent content treated as untrusted data; SEC-38 dynamic agent creation only through admission control.

## 14. Implications by area

| Area | Implication |
|---|---|
| **PostgreSQL** | New `app` tables for custom roles and team specifications (T1, T6); new `research` tables `agent_instance` and `agent_run` (§15, timing D-33); `provider_call` gains agent references. Existing artifact tables unchanged. |
| **Contracts** | Role catalogue and team specification schemas; `ExecutionConfig` additive blocks; processing-event envelope v2 for agent events (§16). |
| **Java / Python boundary** | Backend: role registry for custom roles, team CRUD and validation, resolution and snapshot, per-agent views and usage, plan limits. Python: archetypes, orchestrator, dispatcher, context builders, tool executor, instance and run records, admission control for spawns. Consistent with ADR-001 (backend owns configuration and lifecycle; Python owns orchestration). |
| **LangGraph** | Patterns as graph templates; `Send` fan-out with a reducer; failures returned, not raised; concurrency by our own semaphores; subgraphs available for richer patterns later. |
| **Execution state machine and events** | No new execution statuses or failure codes. Agent progress through new event types in envelope v2 (track T1); until then the existing stage events describe progress. |
| **D-09 and ADRs** | See §17. |

## 15. Data model changes (proposed, with timing)

| Change | Schema / owner | When |
|---|---|---|
| `research.agent_instance`, minimal (columns in data-model §4.3) | `research` / AI service | **Phase 3 (D-33, approved)** |
| `research.agent_run`, minimal (columns in data-model §4.3) | `research` / AI service | **Phase 3 (D-33, approved)** |
| `provider_call` + `caller_kind`, `agent_instance_id`, `agent_run_id`, `role_key`, `role_version` | `research` / AI service | **Phase 3 (D-20, D-33, approved)** |
| `agent_instance` + `credential_id`, `budget_allocation`, `parent_instance_id`, `spawn_reason`, `created_by = ORCHESTRATOR` | `research` / AI service | T1, T4, T7 |
| `execution_source` + `agent_run_id` | `research` / AI service | T1 |
| `app.agent_team`, `app.agent_team_version` (immutable spec, jsonb validated against the team schema); defaults on project and user settings; `research_execution.team_version_id` (provenance; the snapshot is authoritative) | `app` / backend | T1 |
| `app.model_routing_rule` targets `DEFAULT`, `ROLE`, `TASK` (was `AGENT` in the BYOK proposal) | `app` / backend | T2 |
| `research.agent_note` | `research` / AI service | T3 |
| `app.agent_role`, `app.agent_role_version` (custom roles, immutable versions) | `app` / backend | T6 |

## 16. Contract changes

| Contract | Change | When |
|---|---|---|
| `contracts/catalog/agent-roles.v1` (schema and data) | Archetypes' public metadata and predefined roles, shared by both services | T1 |
| `contracts/config/agent-team-spec.v1.schema.json` | The user-facing team specification (§6.1) | T1 |
| `ExecutionConfig` v1 | Additive optional `team` (resolved team, §11) and `modelRouting` (ADR-013); optional limits `maxAgentInstances`, `maxParallelAgentRuns`. All additive, so v1 stays | T1/T2 |
| `processing-event` envelope **v2** | New event types `AGENT_RUN_STARTED`, `AGENT_RUN_COMPLETED`, `AGENT_RUN_FAILED` (USER), `AGENT_INSTANCE_CREATED` (INTERNAL, for spawns); optional `agentInstanceId` and `agentRunId` on the envelope. Adding event types to the closed enumeration is a breaking change, so v2 with consumers accepting v1 and v2 (ADR-008) | T1 |
| `ReportDocument` v1 | No change. The deterministic methodology section lists the team and the models used | — |
| Public API (OpenAPI) | Role catalogue, team CRUD, execution team view, per-agent usage | T1 (T6 for custom roles) |

## 17. Changes to existing decisions and proposals

| Decision / document | Status today | Change | Needs |
|---|---|---|---|
| D-09 / ADR-009 | Proposed (region decided) | Gateway architecture decided by D-20 (approved 2026-12-19, ADR-013); ADR-009 revised accordingly. Still open under D-09: the task-to-model routing candidates, confirmed after the Phase 3 measurement | Your confirmation that D-09 is otherwise closed |
| D-21 / ADR-013 | Proposed | Routing targets become `DEFAULT`, `ROLE`, `TASK` (was `AGENT`). Precedence: explicit choices in the team specification (instance, then slot, each optionally per task) come first; routing preferences (target first, then scope) fill in the rest. Applied to the proposal documents on 2026-12-19 and marked as revised | Your decision on D-21 |
| D-26 (BYOK sequencing) | Proposed | Superseded by the combined plan in §19 | Your decision |
| ADR-006 (accepted) | Accepted | Clarification: the deterministic gates apply to every artifact whatever agent, role or team produced it; roles can't define output schemas (D-31) | Applied 2026-12-19 (D-31 approved) |
| ADR-002 (accepted) | Accepted | Clarification: one lease per execution covers all agent runs; agent runs are not separately leased; no behavior change (D-30) | Applied 2026-12-19 (D-30 approved) |
| ADR-005 (accepted) | Accepted | Clarification: agent and run states are separate from execution status; no new statuses or failure codes | Applied 2026-12-19 (D-33 approved) |
| ADR-004 (accepted) | Accepted | Amendment at T1/T6: ownership of the new tables as in §15 | At T1 |
| ADR-008 (accepted) | Accepted | Amendment at T1: new shared contracts and envelope v2, following its own evolution rules | At T1 |
| D-18 (i) (approved limits) | Approved | No change to approved values. Two new limits (`maxAgentInstances`, `maxParallelAgentRuns`) need values (D-35) | Before T1 |
| D-06 (plan approval gate) | Open | No change; a future gate could also show the team before work starts | — |
| security.md | Baseline | SEC-35 to SEC-38 (§13) | At T1 |
| **ADR-015 (new)** | — | Configurable agent teams | Proposed |

## 18. Decisions

### 18.1 Decided before Phase 3 (approved 2026-12-19, with the clarifications in §0)

| ID | Decision | Approved content |
|---|---|---|
| D-20 | Provider-independent gateway (BYOK proposal) | Approved: gateway core plus adapters, independent of LangGraph, full call metadata, system-level calls without agent identities (§8.6) |
| D-28 | Concepts and layering | Archetype (code) → role (data, versioned) → team specification (data, versioned) → instance → run. "Agent" means an instance. |
| D-29 | Orchestration model | Pattern graphs whose stages request work types, a dispatcher that fans out with `Send` over any number of instances, our own concurrency limits. Phase 3 builds its planned graph this way with the built-in `standard` team, which reproduces the planned pipeline. |
| D-30 | Execution ownership | One lease per execution covers all its agents; no per-agent leases. |
| D-31 | Evidence invariant | All agents' outputs pass the same deterministic gates; roles and teams can't change output schemas or verification rules (clarifies ADR-006). |
| D-32 | Communication | Blackboard plus typed work items; no free-form agent chat; inter-agent content is untrusted data. |
| D-33 | Record agent instances and runs from Phase 3 | Approved: minimal `agent_instance` and `agent_run` persistence in Phase 3 (§7.3), no team UI or user-configurable teams |

### 18.2 Can be deferred

| ID | Decision | Needed before |
|---|---|---|
| D-21 (revised) | Routing hierarchy with role and team precedence | T2 (only the system layer in Phase 3) |
| D-22 | Embedding spaces (BYOK proposal) | Phase 4 |
| D-34 | Team configuration as a product feature: templates, levels, whole-spec selection, UI, agent events v2 | T1 |
| D-35 | Budget allocation policy details and values for `maxAgentInstances` and `maxParallelAgentRuns` (proposal: weights, caps with return to pool; values to be measured in Phase 3 and Phase 7) | T1 |
| D-36 | Collaboration patterns beyond the pipeline (review loop, agent notes) | T3 |
| D-37 | Custom roles as archetype parameterizations | T6 |
| D-38 | Dynamic agent creation through admission control | T7 |
| D-39 | Running agent runs across several workers (per-run leases) | Only if one worker per execution becomes a bottleneck (Phase 3 load tests, §8.7) |
| D-23, D-25, D-27 | BYOK credentials, billing, third-party providers (BYOK proposal) | T4, T5 |

### 18.3 Existing decisions that change

Applied on 2026-12-19: ADR-009 revised for D-20; clarifications added to accepted ADR-006 (decision 9), ADR-002 (agents within an execution) and ADR-005 (agent statuses). D-21 and D-26 were revised as proposals. No approved decision changed its substance.

## 19. Phased implementation plan

The MVP roadmap is unchanged except for the approved D-33 persistence in Phase 3. "Within scope" means the work was already planned and only its internal structure follows this design. Amazon Bedrock AgentCore is not in scope.

| When | Work | Scope impact |
|---|---|---|
| **Phase 3** (within scope) | Gateway core with Bedrock and fake adapters (D-20); archetypes and predefined roles `planner`, `researcher`, `claim_extractor`, `report_writer` as data; the built-in `standard` team; `STANDARD_PIPELINE` with dispatcher and `Send` fan-out over subquestions (claim extraction per subquestion is already planned); execution-level parallel cap as an internal setting; runs that return failures instead of raising; call context with agent ids and system-level calls (D-20). **D-33 (approved):** `agent_instance`, `agent_run` and the new `provider_call` columns in `V3`. Load tests for lock contention, transaction latency, event ordering and fencing (D-30). No team UI or user-configurable teams. | D-33's approved addition only |
| **Phase 4** (within scope) | Roles `evidence_analyst` and `conflict_checker` for the planned nodes; D-22 embeddings | None |
| **Phase 6** (within scope) | `gap_analyst`, `plan.revise`; iterations reuse the dispatcher; instance-level budget caps if D-35 is decided by then, otherwise execution-level only | None |
| **Phase 7** (within scope) | The planned benchmark also compares team templates and records per-role results (the qualification gate for later model choices) | None |
| **T1** (post-MVP) | Configurable teams with predefined roles: team specification contract and catalogue, templates, user, project and execution levels, multiple instances per role, team limits, agent events (envelope v2), per-agent progress and usage in the UI | New feature |
| **T2** | Per-agent model selection with platform (Bedrock) models (the BYOK proposal's M1), naturally delivered with or right after T1 | New feature |
| **T3** | Collaboration patterns: `REVIEW_LOOP` with a `reviewer` role and agent notes | New feature |
| **T4** | Credential vault and Bedrock BYOK (BYOK proposal M2) | New feature, paid resource, security review |
| **T5** | A second provider through one new adapter (M3) | New provider |
| **T6** | Custom roles | New feature, safety review |
| **T7** | Dynamic agent creation by an orchestrating agent | New feature, safety review |
| Optional | BYOK embeddings (M4); distributed agent runs (D-39) | On demand |

Recommended order: T1 with T2, then T3, then T4 and T5, then T6 and T7. Where these go relative to spec Phase 10 (specialized domains) is your decision.

**Acceptance criteria worth fixing now (Phase 3):**

- A graph test runs `STANDARD_PIPELINE` with a team of two `claim_extractor` instances and one `researcher`, with no code change: instance count, assignment and results follow the specification.
- A test makes one extraction run fail inside the fan-out: sibling results are kept, the failure is recorded and disclosed, and the execution completes.
- The execution-level parallel cap holds under a fan-out larger than the cap (test with the fake adapter).
- Every artifact produced in a team run passes the same gates as in a single-instance run (golden test).
- Every `provider_call` of an agent carries execution, agent instance, agent run, role, provider, model and task type; system-level calls carry none of the agent fields (database check and test).
- Re-running a crashed execution creates no duplicate `agent_instance` or `agent_run` rows; a superseded worker writes no agent rows after takeover; each run's totals equal the sum of its provider calls.
- Under parallel agents, total estimated spend never exceeds the execution budget (concurrency test of the budget ledger).
- Load-test report: `job_run` lock wait, write-transaction latency percentiles, event `seq` ordering, fencing correctness (§8.7).

## 20. Risks

| Risk | Mitigation |
|---|---|
| Over-engineering the MVP | Only the seams that Phase 3's planned graph needs anyway; one built-in team; no user-facing configuration before T1 |
| Cost multiplication with many agents | Fixed execution budget, shares instead of additions, instance and parallelism limits |
| Quality varies with team choices | Deterministic gates unchanged (D-31); benchmark comparison of templates (Phase 7); qualified models only |
| Prompt injection spreading between agents | Blackboard with validators; inter-agent content as untrusted data; no agent can change instructions, tools or routing |
| Lock contention on the execution's lease row | Short transactions; measure in Phase 3; parallelism caps; D-39 if it ever becomes a bottleneck |
| Reproducibility gaps | Immutable role, team, catalogue, prompt and pattern versions; full snapshot |
| Custom roles weakening safety | Parameterization of archetypes only; instructions below system rules; no new tools or schemas |
| Dynamic agent creation running away | Admission control against snapshot policy, limits and budget; recorded parent and reason |
