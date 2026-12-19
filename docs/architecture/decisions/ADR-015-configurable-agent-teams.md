# ADR-015: Configurable agent teams

- **Status:** **Accepted** for D-28 to D-33 (2026-12-19, with the clarifications below). The deferred parts (D-34 to D-39: team configuration feature, budget allocation details, collaboration patterns, custom roles, dynamic creation, distributed runs) remain **Proposed**.
- **Date:** 2026-12-19
- **Decision IDs:** D-28 to D-33 (approved); D-34 to D-39 (deferred)
- **Related:** ADR-002, ADR-005, ADR-006, ADR-009, ADR-013, ADR-014; analysis in [agent-teams.md](../agent-teams.md)

## Context

The long-term product lets users choose how many agents work on an execution, their roles, how they collaborate, and each agent's model, instructions, tools and budget, with custom roles and dynamic agent creation later. The current research workflow is a fixed LangGraph pipeline whose evidence integrity rests on deterministic gates (ADR-006), with one lease per execution (ADR-002). LangGraph supports runtime fan-out with `Send` and keeps completed branches' writes on resume, but a step is transactional (one raising branch discards the step's state updates) and its `max_concurrency` setting is not precisely documented.

## Problem

How do we make the agent team configurable, including future custom roles and dynamic agents, without making evidence integrity, cost limits, reproducibility or security depend on the configuration, and without enlarging the MVP?

## Considered alternatives

| Option | Pros | Cons |
|---|---|---|
| A. **Archetypes in code, roles and teams as versioned data; pattern graphs with a work-item dispatcher; blackboard communication** | No hardcoded agent list; outputs keep fixed schemas and pass the same gates; bounded and reproducible; fits the existing graph | Custom roles can only parameterize existing archetypes |
| B. Free-form multi-agent conversation (agents message each other, a manager agent decides) | Very flexible | Unbounded cost and length; hard to reproduce; injected content spreads between agents; outputs have no fixed schema to validate |
| C. Keep the fixed graph and add a few configuration flags | Least work | Can't express several agents per role, per-agent models or budgets, or new patterns without code changes |

## Decision

Adopt **A**:

1. **Layering:** role archetype (platform code: tasks, prompts, output schemas, work types, maximum tools) → role (immutable versioned data on one archetype) → team specification (immutable versioned data: pattern plus slots) → agent instance (per execution) → agent run (one work item, one attempt).
2. **Orchestration:** versioned pattern graphs whose stages request work types; a dispatcher assigns work items to any number of matching instances and fans out with `Send`. Parallelism is enforced by our own limits: per execution, per instance, per credential and model, per worker.
3. **Failures:** a run catches and records its own failure; nothing but cancellation and lease loss leaves a fan-out branch. Optional work that fails is retried, reassigned to a sibling instance or disclosed; required stages fail the execution with the existing failure codes. No new execution statuses or failure codes.
4. **Ownership:** one lease per execution covers all its agents (ADR-002 unchanged).
5. **Evidence invariant:** every agent's output passes the same deterministic gates (ADR-006); roles and teams cannot change output schemas or verification rules.
6. **Communication:** a blackboard of validated artifacts plus typed work items; typed agent notes later; content from other agents is untrusted data and cannot change instructions, tools, budgets or routing.
7. **Configuration and reproducibility:** the backend resolves one whole team specification (execution, project, user, system default), merges routing preferences (ADR-013), and snapshots the resolved team with role versions and hashes, models, tool permissions and budget allocations into `ExecutionConfig` (additive fields).
8. **Budgets and usage:** execution limits stay the outer bound. **The total execution spend must never exceed the approved execution budget. Increasing the number of agents does not increase that budget.** Reservations are concurrency-safe (one in-process ledger in the lease holder, reserve before a call, settle after it); unspent allocations return to the shared execution budget. Per-instance caps by slot weight or share come with D-35 (deferred). `provider_call` records `caller_kind`, `agent_instance_id`, `agent_run_id`, `role_key` and `role_version`.
9. **MVP scope:** Phase 3 builds its planned graph on this structure with predefined roles and one built-in `standard` team equivalent to the planned pipeline, and records agents in minimal `agent_instance` and `agent_run` tables (D-33). No team configuration UI and no user-configurable teams in Phase 3. Team configuration by users, other patterns, custom roles, dynamic creation, BYOK, other providers and distributed execution across workers are post-MVP and not part of the MVP.
10. **Security:** effective tool permissions = archetype ∩ role ∩ slot, checked by platform code on every tool call; instructions sit below the platform's system prompt and can't widen permissions; dynamic creation only through deterministic admission control.

### Clarifications at approval (2026-12-19)

- **D-28:** a versioned configuration snapshot is frozen for every execution (in Phase 3: the `ExecutionConfig` snapshot plus the `agent_instance` rows written at start). Custom roles must not expand archetype capabilities, tools or output schemas.
- **D-29:** work is dispatched by capability (work type), never by hard-coded role names; concurrency limits stay under our own explicit control; Phase 3 uses one built-in team equivalent to the planned research pipeline.
- **D-30:** Phase 3 load tests measure database lock contention, transaction latency, event ordering and fencing correctness.
- **D-31, D-32:** all agent outputs pass the same evidence validation and citation checks; agents communicate exclusively through validated research artifacts, with no free-form agent-to-agent chat.
- **D-33:** minimal persistence records agent identity, role and configuration snapshot, task type, result, timestamps, model and provider, and available token and cost usage; it preserves idempotency and fencing, references existing artifacts instead of duplicating payloads, and keeps agent statuses separate from execution statuses.
- **Scope:** Amazon Bedrock AgentCore is not part of the current implementation scope; Sunny Art keeps LangGraph and its own orchestration. D-34 to D-39 remain deferred.

## How it works

Because behavior lives in archetypes with fixed schemas, a team can vary who does the LLM work and how much, but every result still passes quote verification, rule-based statuses and citation validation. The dispatcher sees only work types and instances, so the number of agents is data. All agents run under the execution's lease, so the existing recovery, fencing and event ordering apply unchanged.

## Consequences and trade-offs

- Slightly more structure in Phase 3's graph; the default team behaves exactly like the planned pipeline.
- Truly new agent behavior needs a new archetype in code; users can't define arbitrary agents.
- All of an execution's agents share one worker; very large teams may later need distributed runs (D-39).
- Agent progress events need a processing-event envelope v2 when the feature becomes user-visible (T1).

## Revisit when

Teams need agents with genuinely new behavior faster than archetypes can be added, one worker per execution becomes a bottleneck, or a collaboration pattern needs model-chosen tool use (which needs its own security review).
