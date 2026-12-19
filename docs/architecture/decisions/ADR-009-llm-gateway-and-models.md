# ADR-009: LLM gateway and model selection

- **Status:** **Proposed.** The region input is decided (2026-12-18): `eu-central-1` with EU geographic inference profiles, subject to an availability check. The gateway architecture was decided by D-20 on 2026-12-19 ([ADR-013](ADR-013-provider-independent-llm-layer-and-model-routing.md), accepted for D-20) and this ADR is revised to match (see "Revision for D-20"). Still open under D-09: the task-to-model routing candidates, confirmed after the Phase 3 measurement.
- **Date:** 2026-12-18 (revised in the self-review the same day: native structured outputs, inference profiles)
- **Decision IDs:** D-09
- **Related:** ADR-003, ADR-006, ADR-016 (validation milestone V1 uses a local model as a temporary exception; this ADR's Bedrock design is unaffected); plan §6.4, §6.5

## Context

Amazon Bedrock is the initial LLM provider (spec §11.7). The integration must support replacing models, using different models per task, configurable parameters, fallbacks, usage tracking and cost estimation. Outputs must be structured and validated (CLAUDE.md §9 and §11), and every execution has token and cost budgets (spec §15.4).

Facts checked on 2026-12-18:

- Bedrock serves Claude through two endpoints: `bedrock-runtime` (the `Converse` and `InvokeModel` APIs, called with boto3) and the newer `bedrock-mantle` (Anthropic's Messages API shape, called with the `anthropic[bedrock]` SDK). Current Claude models are on both, but some are on `bedrock-runtime` only.
- Current Claude models are called through **inference profile IDs** such as `global.anthropic.claude-sonnet-5-5`. A bare model ID fails for on-demand use in most regions. *Global* profiles route to any region at no premium; *geographic* profiles (`us.`, `eu.`, `jp.`, `au.`) keep traffic in one geography for about 10% more.
- **Structured outputs** (JSON-schema-constrained responses) have been generally available on Bedrock for Claude models since February 2026, in `Converse` through `outputConfig.textFormat`. Bedrock accepts a subset of JSON Schema 2020-12 and rejects unsupported schema features with a 400 error. A response cut off by the token limit is still incomplete JSON.

## Problem

How do we call models so that structured output, retries, budgets, usage accounting and model routing are consistent, testable and independent of any one model family?

## Considered alternatives

| Option | Pros | Cons |
|---|---|---|
| A. **A thin in-house `LlmGateway` over the Bedrock Converse API (boto3); Pydantic schemas; native structured outputs, forced strict tool use as fallback** | Full control over usage records, budget checks, retries and repair; Converse is model-agnostic across Bedrock (spec §11.7 "model replacement") and reaches every Bedrock model; boto3 is needed anyway for S3 and SQS | We write and maintain a few hundred lines; Anthropic-specific features arrive through Converse later than through the Messages API |
| B. The `anthropic[bedrock]` SDK against `bedrock-mantle` (Messages API) | Anthropic's own request shape and features; a well-maintained SDK | Claude-only, so replacing the model family means a second code path; some models are not served there |
| C. LangChain chat models (`langchain-aws`) with `with_structured_output` | Less code; integrations | Another abstraction layer between us and usage and error data; not in the agreed stack; version churn |

## Decision

Adopt **A**:

- `LlmGateway.generate_structured(task, prompt_ref, inputs, schema, ctx) -> StructuredResult[T]`.
- **Region and routing of model traffic (your decision, 2026-12-18):** `eu-central-1` (Frankfurt) with **EU geographic inference profiles** (`eu.` prefix), so prompts and documents are processed only in EU regions. Prices carry the geographic premium (about 10%), which the price catalogue includes. The IAM statement lists the foundation-model ARNs in every EU region the profile can route to. Titan Text Embeddings V2 does not use inference profiles; it is called in-region in `eu-central-1` (AWS documentation lists it there). **Condition:** before Phase 3 integration, confirm with `aws bedrock list-inference-profiles --region eu-central-1` and the console's model access page that the chosen Claude models have EU profiles and access is granted, and that Titan V2 is available in-region. If a model is missing, choose another EU-available model and record it here; global profiles are used only with your approval.
- **Routing by task** (configuration, not code): a stronger model for `PLANNING`, `GAP_ANALYSIS` and `REPORTING` (candidate: a current Claude Sonnet model), and a faster, cheaper model for `CLAIM_EXTRACTION`, `STANCE_CLASSIFICATION` and `CONFLICT_CHECK` (candidate: a current Claude Haiku model). The final choice follows the Phase 3 cost and quality measurement. Inference profile IDs are pinned per environment. Models are called through EU geographic inference profiles, as decided above; global profiles only with your approval. A fallback model per task is optional (platform models only, ADR-013 decision 6).
- **Structured output:** native structured outputs with a schema generated from the Pydantic model. A unit test sends every output schema through Bedrock's supported-subset rules. The strategy is chosen from the model profile's capabilities (ADR-013 decision 3): native schema output, else a strict tool with automatic tool choice (forced tool choice only where the profile allows it; Anthropic documents that its newest models reject forced tool choice), else validated JSON text for qualified models. The output is always validated with Pydantic. A validation error, including output truncated by `maxTokens`, gets one repair attempt carrying the error, then `INVALID_MODEL_OUTPUT`.
- **Resilience:** per-call timeout; bounded exponential backoff with jitter on throttling and 5xx responses.
- **Budget guard** before every call: cancellation, deadline, and a conservative pre-flight estimate against the remaining budget (the report reserve is available only to `REPORTING`). Parallel calls within an execution reserve their estimate first.
- **Accounting:** every call, including failures, writes a `research.provider_call` row: inference profile, model parameters, task, prompt id and version, token usage as reported by Bedrock, latency, and estimated cost from a **versioned price catalogue** (geographic profiles priced with their premium).
- **`FakeAdapter`** (formerly `FakeLlmGateway`) behind the gateway core, for local development, CI and graph tests (deterministic fixtures).
- The embeddings `EmbeddingGateway` follows the same pattern (ADR-003).
- **IAM:** `bedrock:InvokeModel` (which authorizes Converse) on the approved inference-profile ARNs and the foundation-model ARNs they route to.

### Revision for D-20 (2026-12-19)

The gateway is split into a provider-neutral core and provider adapters (ADR-013): `LlmGateway.generate_structured` keeps its signature for nodes; below it, the core does routing, budget checks with concurrency-safe reservations, the structured-output strategy, validation and repair, retries and accounting, and calls a `BedrockConverseAdapter` (or the `FakeAdapter`) through a credential resolver that returns the worker's own IAM role. Every call records execution, agent instance, agent run, role, provider, model and task type; system-level calls record no agent fields. The gateway does not depend on LangGraph. The `FakeLlmGateway` above becomes the `FakeAdapter`.

## How it works

The Converse API normalizes messages, tool definitions and usage reporting across Bedrock models. Structured outputs constrain the model's decoding to the JSON schema, so the response parses into the Pydantic model in the normal case. Pydantic validation stays as a second check, because truncation and schema subset differences can still produce invalid output. Centralizing every call in one gateway makes budget enforcement and cost tracking impossible to bypass by accident.

## Consequences and trade-offs

- The gateway is a small amount of in-house code that has to be maintained.
- Provider-specific features such as prompt caching are added deliberately inside the gateway when they pay off.
- Output schemas must stay inside Bedrock's supported JSON Schema subset; the unit test catches violations before a deploy.
- Moving to another provider means a new adapter behind the same gateway core (ADR-013), with no workflow changes.

## Revisit when

A second provider is added, a feature we need is only available through the Messages API (`bedrock-mantle`), or the evaluation results justify changing the model routing.
