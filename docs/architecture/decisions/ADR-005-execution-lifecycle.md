# ADR-005: Execution lifecycle and status model

- **Status:** **Accepted** for D-05 (2026-12-18, with the clarification below). The D-06 part (no plan-approval gate) is still **Proposed**.
- **Date:** 2026-12-18
- **Decision IDs:** D-05, D-06
- **Related:** ADR-002; plan §4.5, §8.3

## Context

Spec §15.1 defines the statuses `PENDING`, `QUEUED`, `RUNNING`, `COMPLETED`, `FAILED` and `CANCELLED`, and allows intermediate progress states to be represented separately. Spec §6.4 and §15.4 require distinguishing successful completion from incomplete execution (iteration limit, budget, time). The DoD (§22) lists "receive a generated research plan" before "start an asynchronous research execution".

## Problem

1. How do we represent an *incomplete* completion without a status explosion?
2. How is cancellation of a running workflow represented?
3. Does the user approve the plan before the investigation proceeds?

## Considered alternatives

| Topic | Options |
|---|---|
| Incomplete outcome | **`COMPLETED` + `outcome` (COMPLETE/INCOMPLETE) + `completion_reason`** · extra statuses (`COMPLETED_PARTIAL`, `TIMED_OUT`, `BUDGET_EXCEEDED`) |
| Cancellation | **`cancel_requested_at` flag; the status changes when the worker acknowledges** · a `CANCELLING` status |
| Plan approval | **No gate; the plan is visible immediately** · a gate (`AWAITING_PLAN_APPROVAL`, LangGraph interrupt) |
| Retrying a failed execution | **A new execution with `parent_execution_id`** · resetting the failed execution to `PENDING` |

## Decision

- **Lifecycle status** keeps exactly the spec's 6 values and describes only *where the job is*. The backend applies it through an explicit transition table with conditional updates (plan §8.3).
- **`current_stage`** (PLANNING … FINALIZING) shows progress within `RUNNING`.
- **`outcome` and `completion_reason`** are set with `COMPLETED`, and each reason fixes the outcome: `CRITERIA_MET` → COMPLETE; `ITERATION_LIMIT`, `NO_NEW_EVIDENCE`, `BUDGET_EXHAUSTED`, `TIME_LIMIT`, `NO_SOURCES` → INCOMPLETE (mapping to spec §6.4 in plan §4.5).
- **Technical failures end in `FAILED`, never in `COMPLETED` + `INCOMPLETE`** (clarification at approval). `FAILED` carries a `failure_code` (`PROVIDER_UNAVAILABLE`, `SEARCH_UNAVAILABLE`, `INVALID_MODEL_OUTPUT`, `WORKER_LOST`, `TIMEOUT`, `QUEUE_TIMEOUT`, `INVALID_MESSAGE`, `INTERNAL_ERROR`) and a message safe to show users. `CANCELLED` keeps the partial artifacts. Neither has a completion reason. A failed call for a single item (one source, one subquestion) is skipped and disclosed; the execution fails only when a stage cannot produce its required result.
- **Cancellation** sets `cancel_requested_at`. A job that is `PENDING` or `QUEUED` is cancelled by the backend immediately. A `RUNNING` job stops at the next node boundary when the worker emits `EXECUTION_CANCELLED`. The watchdog forces `CANCELLED` after a grace period.
- **No plan-approval gate in the MVP.** Planning is a separate first node that persists the plan and emits `PLAN_CREATED`. A gate can be added later as a LangGraph interrupt plus one new status, without restructuring.
- **Retries never rewrite history.** A retry is a new execution linked through `parent_execution_id`.
- **Agent statuses are separate (clarification, D-33, approved 2026-12-19).** Agent instances and agent runs ([ADR-015](ADR-015-configurable-agent-teams.md)) have their own statuses in `research.agent_instance` and `research.agent_run`. They never drive the execution state machine and add no execution status or failure code; a required stage that fails ends the execution with the existing failure codes.

## How it works

Separating *lifecycle* (is the job alive, and did it end normally?) from *outcome* (how complete is the research?) keeps the state machine small. The line between the two is simple: running out of a research limit is a normal ending with an incomplete outcome; a broken provider, a lost worker or invalid model output is a failure. Six states and about a dozen transitions can be tested exhaustively. The UI and reports combine both fields, for example "Completed — incomplete: budget exhausted".

## Consequences and trade-offs

- Spec §15.1 needs a small amendment that documents `outcome` and `completion_reason` (D-16).
- Users can't edit the plan before research starts. They can cancel and start a new execution instead.
- Filters such as "show incomplete runs" need two fields, which is a trivial cost.

## Revisit when

Users ask to steer research before it starts, or long-running human-in-the-loop steps are introduced.
