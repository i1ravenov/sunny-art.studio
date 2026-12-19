# ADR-013: Provider-independent LLM layer and model routing

- **Status:** **Accepted for D-20** (2026-12-19, with the clarifications below): the provider-independent layer (decisions 1–4, 8 and 9). The routing hierarchy (decision 5, D-21) and the fallback and billing rules (decision 6, D-24) remain **Proposed**; Phase 3 implements only the `SYSTEM` routing layer and platform-only fallback.
- **Date:** 2026-12-19
- **Decision IDs:** D-20, D-21, D-24 (platform part)
- **Related:** ADR-009 (gateway design, revised by this proposal), ADR-001, ADR-006, ADR-008, ADR-014, ADR-015; analysis in [model-routing-and-byok.md](../model-routing-and-byok.md)

## Context

The workflow already calls the LLM through a task-based gateway (`generate_structured(task, …)`, ADR-009), so nodes never name a model. Two long-term capabilities are planned: each agent may use its own model, possibly from another provider, and users may bring their own provider credentials (ADR-014). Bedrock stays the only provider in the MVP.

Capabilities differ even within one vendor. Anthropic documents, for example, that its newest models reject forced tool choice and some sampling or thinking settings with a 400, and that some models are served on one Bedrock endpoint but not the other. A design that assumes one model's behavior breaks when the model changes.

## Problem

How do we structure the LLM layer so that new providers, per-agent models and user credentials can be added later without changing agent code, while the MVP stays a Bedrock-only gateway of modest size?

## Considered alternatives

| Option | Pros | Cons |
|---|---|---|
| A. **Provider-neutral gateway core plus thin provider adapters, driven by model profiles** | Budget, validation, repair, retries, fallback and accounting are written once; a provider is a small adapter; capabilities are data, testable without network | A little more structure in Phase 3 than a single Bedrock class |
| B. One gateway implementation per provider (ADR-009 as drafted) | Simplest for one provider | Duplicates the rules that must be identical everywhere (budgets, accounting); behavior drifts between providers |
| C. A third-party multi-provider library (for example LiteLLM or LangChain chat models) | Many providers at once | Another abstraction between us and usage, error and capability data; not in the agreed stack; behavior of structured output and accounting is the library's, not ours |

## Decision

Adopt **A**:

1. **Layers.** Workflow nodes → gateway core (router, budget guard, capability check, structured-output strategy with Pydantic validation and one repair, retries and fallback, accounting) → credential resolver → provider adapter. Adapters translate requests and responses only.
2. **Model profiles.** A versioned catalogue describes each model on each provider endpoint: identifiers, region or geography, context and output limits, capabilities, parameter rules and prices. Each task declares requirements (structured output, minimum context, output size). The router never selects a profile that fails a task's requirements.
3. **Structured output by capability:** native schema-constrained output, else a strict tool with automatic tool choice, else validated JSON text for models qualified for that task. Forced tool choice only where the profile allows it.
4. **Agents state intent, not provider parameters** (output size, reasoning depth); adapters map intent to each model's parameters.
5. **Routing.** A non-overridable policy layer (allowed profiles, task requirements, enablement per environment) and preference rules at scope `SYSTEM`, `USER`, `PROJECT` and `EXECUTION` with target `DEFAULT`, `ROLE` or `TASK`. **Resolution: explicit models in the execution's team specification (instance, then slot, each optionally per task) come first; for everything else, the most specific target wins and, among equal targets, the narrowest scope wins.** *(Revised 2026-12-19 for agent teams, ADR-015: "agent" now means an instance of a role.)* The result is resolved once per execution and snapshotted (`ExecutionConfig.modelRouting`, an additive optional field), with credential ids but never secrets.
6. **Fallback** only on availability failures after retries, only to selections listed for that task that meet its requirements, and never across payers without the user's explicit opt-in (ADR-014). Every fallback is a recorded `provider_call`.
7. **Qualification.** A profile is enabled for a task only after passing that task's evaluation benchmark (Phase 7).
8. **MVP scope.** Phase 3 builds the core, `BedrockConverseAdapter`, `FakeAdapter`, the profiles, task requirements and the `SYSTEM` routing layer, with a credential resolver that always returns the worker's own IAM role. User, project and execution rules, the shared catalogue contract and backend-side resolution come with post-MVP track M1.
9. **Enforcement.** An import-linter rule forbids `workflows/` and `domain/` from importing provider SDKs or adapters.

### Clarifications at approval of D-20 (2026-12-19)

- **Call metadata:** every LLM call records `execution_id`, `agent_instance_id`, `agent_run_id`, the role (`role_key`, `role_version`), provider, model and task type, in its `CallContext` and its `provider_call` row.
- **Independent of LangGraph:** the gateway package imports nothing from LangGraph or the workflows; an import-linter rule enforces it, and the ingestion pipeline and evaluation runner use the same gateway.
- **System-level calls** (embeddings, evaluation, maintenance) use `caller_kind = SYSTEM` with empty agent and role fields; no agent identities are invented. A database check keeps the agent fields all set or all empty.
- **Scope:** Bedrock remains the only provider; BYOK and other providers are not part of the MVP; Amazon Bedrock AgentCore is not part of the current implementation scope.

## How it works

Everything that must be identical for every provider lives in one place, so a new provider can't bypass budgets or accounting. Model differences are data in the catalogue, so they can be tested offline and reviewed like code. Snapshotting the resolved routing makes a run reproducible and keeps settings changes from altering a running execution.

## Consequences and trade-offs

- Slightly more structure in the Phase 3 gateway; no change to its deliverables.
- The catalogue must be maintained as models and prices change; tests compare it with provider discovery APIs where they exist.
- Routing rules add a configuration surface users must understand; the UI must show the resolved model for each agent and why.
- From M1, the backend resolves routing (ADR-001: the backend owns configuration), so the catalogue becomes a shared contract under `contracts/`.

## Revisit when

A second provider is integrated (M3), a needed feature can't be expressed through the neutral request, or evaluation shows per-family prompt variants are needed for most tasks.
