# Sunny Art — Per-Agent Model Selection and Bring Your Own Key: Impact Analysis

**Status:** **Proposal, awaiting your approval** (2026-12-19). Nothing described here is implemented, and nothing here changes the scope of the current phases. The canonical documents (data model, security, ADRs) are unchanged until you approve; §12 lists what would change in each.
**Proposed decisions:** D-20 to D-27 (§15), recorded as open in [decisions-for-approval.md](decisions-for-approval.md).
**Proposed ADRs:** [ADR-013](decisions/ADR-013-provider-independent-llm-layer-and-model-routing.md) (provider-independent LLM layer and model routing), [ADR-014](decisions/ADR-014-user-supplied-provider-credentials.md) (user-supplied provider credentials).
**D-20 approved (2026-12-19)** with clarifications (call metadata, no LangGraph dependency, system-level calls): see [ADR-013](decisions/ADR-013-provider-independent-llm-layer-and-model-routing.md) and [agent-teams.md](agent-teams.md) §0. D-21 to D-27 remain open.
**Revised by:** [agent-teams.md](agent-teams.md) (2026-12-19): "agent" now means an agent instance of a role; routing targets are `DEFAULT`, `ROLE` and `TASK`, and explicit models in a team specification take precedence; D-26 is superseded by the combined plan in agent-teams.md §19.
**Builds on:** D-09 and [ADR-009](decisions/ADR-009-llm-gateway-and-models.md) (gateway design, still proposed; region decided), [ADR-003](decisions/ADR-003-vector-storage.md) (embeddings, proposed), ADR-001, ADR-004, ADR-005, ADR-008, ADR-012, [security.md](security.md), [ai-service-design.md](ai-service-design.md) §6.4.

---

## 1. Summary

Two long-term capabilities are proposed:

1. **Per-agent model selection.** Each AI agent (planner, claim extractor, report writer and so on) can use its own model, possibly from another provider.
2. **Bring Your Own Key (BYOK).** A user connects credentials for a supported provider and pays that provider directly.

**Recommendation in one paragraph.** Keep Amazon Bedrock as the only provider in the MVP, and keep the Phase 3 scope as it is. Make one design change now, inside the Phase 3 gateway that will be built anyway: split the gateway into a provider-neutral core and **provider adapters**, describe every model by a **model profile** (capabilities, limits, prices), and have every agent ask for a *task*, never for a model or provider. With that seam in place, per-agent selection is a routing-configuration feature and BYOK is a credential feature. Both arrive after the MVP without touching agent code. Credentials are stored with **envelope encryption under AWS KMS** in PostgreSQL and decrypted only by the AI worker. Bedrock BYOK uses a **role in the user's AWS account with an external ID**, not a stored secret. Embeddings stay **platform-managed and separate from generative routing**, because every vector in one search must come from the same embedding model.

**What changes before the MVP:** only the internal structure of the Phase 3 gateway and a few corrections to the D-09 design (§2), plus a separate embedding table in Phase 4 if you approve D-22. No new provider, no user-facing configuration, no credential storage, no new AWS resource.

## 2. What the current design already gives, and what is missing

The current design (ADR-009, ai-service-design §6.4) already has the most important property: workflow nodes call `LlmGateway.generate_structured(task, prompt, inputs, schema, ctx)` and never name a model. Routing by task lives in configuration. That is a provider-independent interface **at the node boundary**. The gaps are inside the gateway and around it:

| # | Finding | Why it matters | Proposal |
|---|---|---|---|
| F-1 | The gateway is designed as one Bedrock implementation. ADR-009 says "moving to another provider means a new gateway implementation". | Budget checks, retries, repair, accounting and structured-output validation would be duplicated per provider, or drift. | One provider-neutral gateway core; providers plug in as small **adapters** (§4). |
| F-2 | Routing is a single static `task → model` map. | Cannot express user, project or agent choices, fallbacks, or credentials. | A routing hierarchy with a policy layer, resolved once per execution (§5). |
| F-3 | The structured-output fallback is "one forced tool with strict input validation". | Anthropic documents that forced `tool_choice` (`any` or a named tool) returns a 400 on its newest models (Claude Opus 5.5, Sonnet 5.5, Fable 5.1 and 5.2). Behavior through Bedrock Converse must be checked, but the fallback can't be assumed. | Choose the structured-output strategy from the model's declared capabilities, with a fixed preference order (§7.1). This matters in Phase 3 even without BYOK. |
| F-4 | Model parameters are implicit. | Parameters are not portable even within one vendor: for example, some current Claude models reject `temperature` or a disabled-thinking setting with a 400. | Agents state intent (output size, reasoning depth); the adapter maps it to each model's parameters from its profile (§4.3). |
| F-5 | Credentials are implicit: the worker's IAM role calls Bedrock. | BYOK needs a per-call credential chosen by the execution's owner. | A `CredentialResolver` between the gateway core and adapters; in the MVP it always returns the platform's own role (§4.1). |
| F-6 | Accounting assumes the platform pays. | BYOK cost is paid by the user; platform quotas must not count it, and the user still needs an estimate. | `billing_owner` and `credential_id` on every provider call (§8), added when BYOK arrives. |
| F-7 | Embeddings are one column `chunk.embedding vector(1024)`. | A model change means an in-place rewrite of every vector; two models can't coexist during migration. | An embedding-space identity and a separate embedding table, decided with D-10 in Phase 4 (§9). |
| F-8 | SEC-18 forbids any STS action for task roles; SEC-28 alarms on `sts:*`. | Bedrock BYOK through the user's own account needs `sts:AssumeRole`. | A narrow, separately approved exception at the BYOK track (§6.9). |
| F-9 | ADR-009's decision text still says "global profiles by default, a geographic profile if you need data residency", although the region decision (2026-12-18) chose EU geographic profiles. It also names the failure `INVALID_OUTPUT`, while the approved code is `INVALID_MODEL_OUTPUT`. | Inconsistency in a proposed ADR. | Corrected in the ADR-009 revision (§12). |

## 3. Terms

| Term | Meaning in Sunny Art |
|---|---|
| **Role** and **agent** | A **role** is a kind of agent in the research workflow that makes LLM calls: `planner`, `researcher`, `claim_extractor`, `evidence_analyst`, `conflict_checker`, `gap_analyst`, `report_writer`. An **agent** is one instance of a role in one execution; several agents may share a role. *(revised 2026-12-19 by the [agent-teams proposal](agent-teams.md) §17)* |
| **Task** | One kind of LLM call within an agent, with its own prompt and output schema: for example `report_writer.generate` and `report_writer.repair`. `provider_call.task` already records it. |
| **Provider** | Who serves the model: `BEDROCK` in the MVP; later, for example, `ANTHROPIC_API` or other vendors. |
| **Model profile** | A versioned description of one model on one provider endpoint: identifiers, capabilities, limits, parameter rules, prices (§4.3). |
| **Model selection** | A model profile plus a credential reference (platform or a user credential). |
| **Credential** | What authorizes a call: the platform's own IAM role, a user's API key, or a role in the user's AWS account. |
| **Billing owner** | Who pays the provider for a call: `PLATFORM` or `USER`. |
| **Embedding space** | The identity of the vectors an embedding model produces: provider, model, version, dimensions, normalization. Vectors from different spaces cannot be compared. |

## 4. Provider-independent LLM layer

### 4.1 Layers

```mermaid
flowchart TB
    subgraph Workflow["Workflow nodes (agents)"]
        N["plan · extract_claims · generate_report …<br/>call by task only"]
    end
    subgraph Core["LLM gateway core (provider-neutral)"]
        R["ModelRouter<br/>resolved selection for the task"]
        G["Budget guard · capability check"]
        S["Structured-output strategy<br/>+ Pydantic validation + one repair"]
        F["Retries · fallback policy"]
        A["Accounting → research.provider_call"]
    end
    C["CredentialResolver<br/>MVP: platform role only"]
    subgraph Adapters["Provider adapters"]
        B["BedrockConverseAdapter (MVP)"]
        K["FakeAdapter (tests, local)"]
        X["Later: other providers"]
    end
    N --> R --> G --> S --> F --> A
    F --> C --> Adapters
```

- **Workflow nodes** know only the task, the prompt reference, the inputs and the Pydantic output schema. They never import a provider SDK.
- **The gateway core** does everything that must behave the same for every provider: resolve the model, check budget and capabilities, choose the structured-output strategy, validate and repair, retry and fall back, record usage and cost.
- **The credential resolver** turns a selection's credential reference into a short-lived session for one call. In the MVP it always returns the worker's own IAM role.
- **Adapters** translate one neutral request into one provider call and the response back into neutral types. An adapter holds no business rules: no budgets, no retry policy beyond the HTTP client's transport retries, no validation.

### 4.2 Interfaces (design sketch, not code)

The node-facing interface stays as in ai-service-design §6.4. Below it, two internal interfaces are added:

```python
class ProviderAdapter(Protocol):
    provider: ProviderId
    async def complete(self, request: LlmRequest, session: ProviderSession) -> LlmResponse: ...
    async def count_tokens(self, request: LlmRequest, session: ProviderSession) -> int | None: ...

class CredentialResolver(Protocol):
    async def session_for(self, selection: ModelSelection, ctx: CallContext) -> ProviderSession: ...
```

`LlmRequest` and `LlmResponse` are the gateway's own types: system text, messages, optional JSON schema or tool definitions, an output-size limit, a reasoning-depth intent, and in the response the text or parsed structure, the stop reason (including refusals), usage as reported by the provider, and provider request ids. They mirror no provider's wire format.

### 4.3 Model profiles and the capability registry

A versioned catalogue file (in the repository, reviewed like code) describes each model profile:

| Field | Examples |
|---|---|
| Identity | `profile_id`, provider, endpoint or API (Bedrock `bedrock-runtime` Converse, Bedrock Mantle, …), provider model id or inference profile id, allowed regions or geographies |
| Limits | Context window, maximum output tokens, maximum request size |
| Capabilities | Native schema-constrained output (and its JSON Schema subset), tool calling, strict tool input, forced tool choice allowed, reasoning-depth control, token-counting endpoint, refusal stop reason, prompt caching |
| Parameter rules | How the reasoning-depth intent maps to provider parameters; parameters the model rejects |
| Prices | Input, output and cache prices per million tokens, currency, geography premium, `price_catalog_version` (existing) |
| Qualification | Which tasks the model has passed the evaluation benchmark for (§7.6) |

Every task declares its **requirements**: for example `claim_extractor.extract` needs structured output and at least N tokens of context; `report_writer.generate` needs structured output and a large output limit. The router rejects any selection whose profile doesn't meet the task's requirements, both when a rule is saved and when an execution starts.

Where a provider offers capability discovery (the Anthropic Models API reports context window, output cap and capabilities), a test compares the catalogue with it. The catalogue stays the source of truth, because Bedrock adds its own constraints such as the supported JSON Schema subset.

### 4.4 Keeping agents independent

- An import-linter rule (from Phase 3) forbids `workflows/` and `domain/` from importing `boto3`, `botocore`, provider SDKs or `llm/adapters/`.
- Prompts are per task, with optional variants per model family when evaluation shows a family needs one. The prompt registry selects the variant; the node doesn't know.
- Graph tests run every agent against the fake adapter with profiles that have different capabilities, so a node that silently depends on one provider's behavior fails a test.

## 5. Model routing configuration

### 5.1 Layers and resolution

Routing has two parts:

1. **Policy (not overridable by users).** The catalogue of allowed model profiles, each task's requirements, per-model enablement per environment, and limits such as a maximum price per million tokens for platform-paid calls. Policy lives in versioned configuration.
2. **Preferences (rules).** Each rule has a **scope** and a **target**:

| Scope (narrowest last) | Stored in | Who sets it | Available |
|---|---|---|---|
| `SYSTEM` | Configuration (repository) | Operators | MVP (Phase 3) |
| `USER` | `app.model_routing_rule` | The user | Post-MVP (track M1) |
| `PROJECT` | `app.model_routing_rule` | The project owner | Post-MVP (track M1) |
| `EXECUTION` | Start-research request (`limits`-style override) | The user, for one run | Post-MVP (track M1) |

| Target (most specific last) | Example |
|---|---|
| `DEFAULT` | "Use model X for everything" |
| `ROLE` | "Every report writer uses model Y" *(revised 2026-12-19 by the [agent-teams proposal](agent-teams.md) §17)* |
| `TASK` | "Report repair uses model Z" |

**Resolution rule (recommended): target first, then scope.** For a task, use the most specific target that any layer sets (`TASK`, then `ROLE`, then `DEFAULT`); when several layers set that same target, the narrowest scope wins (`EXECUTION`, then `PROJECT`, then `USER`, then `SYSTEM`). The result then has to pass policy; if it fails, the next candidate in the same order is tried and the substitution is shown to the user.

Example: the user's settings say "report writer: model A"; the project's settings say "default: model B". The report writer uses A (an explicit agent choice is never overridden by a broader default set elsewhere); every other agent in that project uses B.

**Team specifications come first** *(revised 2026-12-19 by the [agent-teams proposal](agent-teams.md) §17)*: an explicit model on a team slot or instance (optionally per task) overrides these preferences; the preferences fill in everything the team specification leaves open.

The alternative, scope first, would let a project default override the user's per-agent choices. It is simpler to state but surprises users who set an agent explicitly. This is decision D-21.

### 5.2 Snapshot per execution

The resolved routing is computed once when an execution is created and stored in its configuration snapshot, so a run is reproducible and a settings change never alters a running execution:

```json
"modelRouting": {
  "routingVersion": 1,
  "catalogVersion": "2027-03-01",
  "tasks": {
    "report_writer.generate": {
      "primary":   { "profileId": "bedrock-eu-claude-sonnet-x", "credentialId": null, "billingOwner": "PLATFORM", "source": "SYSTEM:ROLE" },
      "fallbacks": [ { "profileId": "bedrock-eu-claude-haiku-x", "credentialId": null, "billingOwner": "PLATFORM" } ]
    }
  }
}
```

- It carries a **credential id, never a secret**.
- It is an **additive optional field** of `ExecutionConfig` v1 (allowed by the contract rules) and is introduced with track M1. Until then the AI service resolves the `SYSTEM` layer itself and records the model actually used in `provider_call`, as planned today.
- From M1 the **backend** resolves and snapshots routing, because ADR-001 makes the backend the owner of configuration and limits. Both services read the same catalogue file, published under `contracts/` with its own schema.

### 5.3 Validation

When a rule is saved and again at snapshot time: the profile exists and is enabled; the task's requirements are met; the credential belongs to the same user, is active, and is for the profile's provider; the profile is allowed in the user's chosen data region (§6.8); and the selection fits the execution's limits (for example the model's minimum cost per call against the budget).

## 6. Credentials: storage, isolation, rotation, revocation

### 6.1 Kinds of credential

| Kind | Used for | What is stored |
|---|---|---|
| `PLATFORM` | Every MVP call | Nothing per user: the AI worker's IAM role |
| `AWS_ROLE` | BYOK on Bedrock: calls run in the **user's** AWS account and are billed there | The role ARN and an **external ID that Sunny Art generates** per credential. Neither is a secret. The user's trust policy allows only Sunny Art's account and requires that external ID, which is AWS's documented protection against the confused-deputy problem. |
| `API_KEY` | BYOK on providers that authenticate with a key | The key, encrypted (§6.2) |

Bedrock also offers API keys. AWS describes long-term Bedrock API keys as suitable for exploration and recommends short-term keys, which are derived from an IAM principal and expire within hours. Neither fits a stored-credential model as well as the role, so Bedrock BYOK accepts only `AWS_ROLE`.

### 6.2 Storage options

| Option | Pros | Cons |
|---|---|---|
| A. **Envelope encryption in PostgreSQL with one KMS key** (recommended) | One customer-managed KMS key for all users; cost does not grow per secret; ciphertext lives next to its metadata and is covered by the existing ownership, backup and deletion rules; KMS encryption context binds each ciphertext to its owner and credential | We implement the envelope pattern carefully (small, well-known) |
| B. One AWS Secrets Manager secret per credential | Managed rotation hooks, per-secret IAM | A monthly fee per secret that grows with users; per-user secret ARNs make least-privilege IAM for the worker hard; a second store to keep consistent with the database |
| C. A dedicated vault product | Rich features | A new technology and service to run; not justified at this scale |

**Envelope encryption, step by step:** for each credential version the backend asks KMS for a fresh data key (`GenerateDataKey`) with an encryption context `{app: sunny-art, owner_id, credential_id, version}`, encrypts the key with AES-256-GCM locally, stores the ciphertext and the KMS-wrapped data key, and discards the plaintext data key. Decrypting requires KMS `Decrypt` with exactly the same encryption context, so a ciphertext copied into another user's row cannot be decrypted. Every KMS call is recorded in CloudTrail with that context.

Locally, a development key-wrapping implementation is used (a key from `.env`), and startup fails if it is combined with the `aws` profile, mirroring the dev-login rule in ADR-007.

### 6.3 Who can do what

| Step | Service | Permission |
|---|---|---|
| User enters a key (BFF, CSRF-protected form; never logged) | Backend | — |
| Verify the key with one cheap provider call while the plaintext is still in the request, then encrypt | Backend | `kms:GenerateDataKey` on the credentials key only |
| Store ciphertext, wrapped data key, a fingerprint (last four characters plus a hash prefix) | Backend → `app` schema | Normal backend role |
| Read ciphertext for a running execution's own credentials | AI worker → view `app.worker_credential_v` | Read-only view (ADR-004) |
| Decrypt just before calls, keep in memory for a short time | AI worker | `kms:Decrypt` on the credentials key, with a condition on the encryption context's `app` value |

The backend never decrypts: the API is write-only and only ever returns the label, provider, status, fingerprint and dates. The AI worker never encrypts or stores keys.

Verification at save time in the backend is the one place Java talks to a third-party AI provider. It is a single authenticated "list models" style request per provider, not AI orchestration, so it doesn't conflict with ADR-001. The alternative, verifying asynchronously in the worker, needs a new message and a result channel for little gain.

### 6.4 Tenant isolation

- `provider_credential.owner_id` is required. Every backend query is owner-scoped (as for all resources, ADR-007), and a credential that doesn't belong to the caller returns 404.
- The worker view exposes a credential only if a **non-terminal execution of the same owner references it in its snapshot**. A worker therefore can't read credentials it has no current work for.
- The KMS encryption context includes `owner_id` and `credential_id`; a mismatched row fails to decrypt.
- In the worker, sessions are created per call from the execution's own selection. Adapters never keep a long-lived client holding user credentials, and the short-lived cache is keyed by `(owner_id, credential_id, version)`. A test runs two users' executions concurrently on one worker with the fake adapter and asserts that every call used its own owner's credential.
- Untrusted-content parsing runs in the child process without secrets (SEC-25); decrypted keys exist only in the parent's memory.

### 6.5 Rotation and revocation

- **User rotation:** a new key creates a new credential version, verified before it becomes active. Executions reference the credential, not the version, so the next call after activation uses the new key. Old versions are destroyed (their wrapped data key is deleted, which makes the ciphertext unrecoverable) after a short overlap, so in-flight calls finish.
- **Revocation by the user:** status `REVOKED`, all versions destroyed immediately. The worker re-reads credential status before each call (a cheap indexed read; the snapshot alone isn't enough), so a running execution stops at its next call with `CREDENTIAL_INVALID`. It never falls back to a platform-paid model (§7.5).
- **Revocation by the provider** (key deleted or expired, role trust removed): the provider returns an authentication error; the worker reports it; the backend marks the credential `INVALID` from the failure event and notifies the user.
- **Key-encryption key rotation:** automatic annual rotation of the KMS key. Existing wrapped data keys keep working; no bulk re-encryption is needed.
- **Account deletion:** credentials are deleted with the user; deleting the wrapped data keys makes any copy in old backups unreadable (crypto-shredding), as long as the KMS key itself remains protected.

### 6.6 Keeping secrets out of everything else

Keys never appear in: logs (a structured-logging filter plus tests that grep emitted logs for planted canary keys), traces and Langfuse, LangGraph checkpoints (state holds ids only), processing events, error messages, provider-call rows, model prompts, or exports. Errors from providers are reduced to a code and a safe message before they leave the adapter.

### 6.7 Network and SSRF

Adapters call fixed, allowlisted provider hostnames over TLS. **User-supplied base URLs are not supported.** A future "OpenAI-compatible endpoint" feature would let a user point the worker at any address, which is a server-side request forgery vector; if it is ever wanted, those calls must go through the same SSRF guard as the fetcher (SEC-09) and be a separate decision.

### 6.8 Data residency and consent

The platform keeps prompts and documents in EU regions (D-09). With BYOK on a non-AWS provider, prompts, including retrieved web content and parts of uploaded documents, go to that provider under the user's own contract and wherever that provider processes them. The user must explicitly accept this per provider when connecting a credential, and the UI shows where each agent's model processes data. Bedrock BYOK keeps the EU geographic profiles unless the user selects otherwise in their own account.

### 6.9 IAM and infrastructure changes (BYOK track only)

- One customer-managed KMS key for credentials (a paid resource; needs your approval when the track starts).
- Backend role: `kms:GenerateDataKey` on that key. AI worker role: `kms:Decrypt` on that key with an encryption-context condition.
- For Bedrock BYOK: `sts:AssumeRole` for the AI worker on `arn:aws:iam::*:role/SunnyArtBedrockAccess-*` only (a role-name convention the user follows), always with the credential's external ID and a short session duration. This is a **deliberate exception to SEC-18** and changes the SEC-28 alarm from "any `sts:*`" to "any `sts:*` other than this pattern". It needs your explicit approval (D-23).
- Egress to non-AWS providers goes through the NAT gateway (already present) to allowlisted hostnames.

## 7. Provider capability differences

### 7.1 Structured outputs

The gateway core chooses a strategy from the profile, in this order:

1. **Native schema-constrained output** (Bedrock Converse `outputConfig.textFormat`; the Anthropic Messages API `output_config.format`), with the schema checked against that provider's supported subset by a unit test.
2. **A strict tool definition** with automatic tool choice and an instruction naming the tool, for models without native structured output. Forced tool choice is used only where the profile allows it (F-3).
3. **JSON in plain text** with validation, only for models that have passed evaluation for that task with this strategy.

Whatever the strategy, the output is validated with Pydantic, truncated output counts as invalid, and there is one repair attempt, then `INVALID_MODEL_OUTPUT` (unchanged from D-11 and ADR-009).

### 7.2 Tool calling

The research workflow does not let models call tools: search, fetching and retrieval are deterministic nodes (§6.6). Tool calling is therefore needed only as a structured-output strategy. A future agent that lets the model choose tools would declare `tool_calling` as a task requirement and would need its own security review, because model-chosen actions widen the prompt-injection surface.

### 7.3 Context limits and token counting

- Agents get their context budget from the selected profile, never from constants. Context packing (how many chunks or evidence items go into a prompt) is a function of the profile's context window and the task's reserved output size.
- Pre-flight estimates use the provider's token-counting endpoint when the profile has one (Bedrock offers a CountTokens API for Claude models; Anthropic offers `count_tokens`), otherwise the conservative character-based estimate already planned. Tokenizers differ between model families, so token counts are never compared across models without recounting.

### 7.4 Rate limits and concurrency

- A limiter per `(provider, credential, model)` with a token bucket for requests and tokens, adjusted by `Retry-After` and throttling responses.
- Platform calls share the platform's Bedrock quotas; BYOK calls use the user's own limits and never consume the platform's budget of requests.
- A user's credential also gets a concurrency cap, so one user's slow provider can't occupy all worker slots.

### 7.5 Fallback

- **When:** only for availability failures after the adapter's retries: throttling that persists, provider 5xx, timeouts, model not available in the region. **Not** for invalid output (that gets the repair attempt) and not for refusals by default.
- **To what:** only selections listed in the snapshot's fallbacks for that task, which must meet the same task requirements.
- **Billing boundary:** never from a user's credential to a platform-paid model, or from platform to a user's key, unless the user has explicitly opted in to exactly that. A revoked or invalid user key ends the run (`CREDENTIAL_INVALID`) rather than silently switching payer.
- **Recorded:** each fallback is a `provider_call` row pointing to the call it replaced, and the report's methodology section lists models actually used.
- **Refusals:** a refusal stop reason is a distinct result (not a parse error). Whether a refusal may trigger a fallback model is a per-task policy, off by default.

### 7.6 Model qualification

A model profile is enabled for a task only after it passes that task's evaluation benchmark (Phase 7 builds the benchmark): claim-extraction precision, quote-verification pass rate, citation validity, schema-validity rate, cost per completed task. This is what keeps per-agent model choice from quietly degrading research quality.

## 8. Billing, usage, quotas and cost attribution

| Topic | Platform-paid (MVP) | BYOK |
|---|---|---|
| Who pays the LLM provider | Sunny Art | The user, directly |
| Cost estimate per call | Yes, from the price catalogue | Yes, at the provider's list price, labeled "estimate; your provider bills you directly". Negotiated prices are out of scope |
| Execution limits (`maxEstimatedCostUsd`, duration, iterations) | Apply, hard cap USD 10 | Still apply: they keep runs bounded and protect the user's own spend. The BYOK hard cap is configured separately (value to decide at that track) |
| Platform quotas (daily cost cap per user, Phase 6) | Count this cost | Do not count LLM cost on the user's key |
| Costs the platform still pays | Everything | Search API calls, embeddings, compute, storage, tracing. **BYOK lowers platform cost but does not remove it**, so BYOK users still need limits on executions, search calls and storage |
| Usage views | Platform spend | Split by billing owner: "estimated spend on your key" separate from platform usage |

**Attribution data:** `provider_call` gains `billing_owner` and `credential_id` (track M2). Execution totals are split into platform and user-key estimates. Aggregations for quotas and usage read only `provider_call`, which stays the single source for usage and cost (spec §9.4, §19.1).

**Failure codes:** BYOK adds two technical failures a user can act on: `CREDENTIAL_INVALID` (the key was revoked, expired or lacks permission) and `PROVIDER_QUOTA_EXCEEDED` (the user's provider account is out of quota or credit). Both are non-retryable until the user fixes their account. Adding values to the closed `FailureCode` enumeration is a breaking change under the contract rules, so it ships as `execution-failed` payload v2, with consumers accepting v1 and v2 (ADR-008).

## 9. Embeddings: separate from generative routing

Embedding models are not chosen per agent and are not part of generative routing:

- **Vectors are comparable only within one embedding space.** A query vector must come from the same model, version and dimension as the stored chunk vectors. Letting each agent, user or credential pick an embedding model would split a project's corpus into incompatible parts.
- **Changing the model means re-embedding** every affected chunk. That is a migration, not a per-call choice.

**Proposal (D-22):**

1. An `embedding_space` record (provider, model id, version, dimensions, distance metric, normalization). Every stored vector names its space.
2. Store vectors in `research.chunk_embedding(chunk_id, space_id, project_id, embedding vector)` instead of a column on `chunk`. The column has no fixed dimension; each space gets its own partial HNSW index on a cast expression, which pgvector supports (for example `((embedding::vector(1024)) vector_cosine_ops) WHERE space_id = …`). HNSW supports up to 2,000 dimensions for `vector` (4,000 for `halfvec`).
3. One active space per environment in the MVP (Titan Text Embeddings V2, 1024 dimensions, platform-paid, in-region, as in ADR-003).
4. **Re-indexing procedure:** create the new space; a bounded background job re-embeds chunks project by project (cost estimated and capped first); retrieval keeps using the old space until a project is fully re-embedded, then switches that project; the old space's rows and index are dropped after a grace period. Retrieval always filters by the space id, so mixed spaces can never be compared by accident.
5. **BYOK embeddings** (track M4, optional): a project could choose an embedding space served through the user's credential. Consequences to accept first: the whole project corpus is re-embedded on the user's key; if the key is revoked, semantic retrieval for that project stops (lexical search remains as a degraded mode); switching back means re-embedding again. Recommended: keep embeddings platform-paid even for BYOK users unless there is clear demand.

Timing: the table design belongs to Phase 4, where embeddings are introduced and D-10 is decided. Doing it then costs about the same as the single column; changing later means a data migration.

## 10. Data model changes (proposed, with timing)

| Change | Schema / owner | When |
|---|---|---|
| `embedding_space`; `chunk_embedding` replaces `chunk.embedding` and `chunk.embedding_model` | `research` / AI service | Phase 4, if D-22 and D-10 are approved |
| `model_routing_rule` (`id`, `owner_id`, `scope_type` USER/PROJECT, `scope_id`, `target_type` DEFAULT/ROLE/TASK, `target_key`, `profile_id`, `credential_id` nullable, `fallbacks` jsonb, `params` jsonb, timestamps; unique `(scope_type, scope_id, target_type, target_key)`) | `app` / backend | Track M1 |
| `ExecutionConfig.modelRouting` (additive optional field, §5.2) | Contract | Track M1 |
| `provider_credential` (`id`, `owner_id`, `provider`, `kind` AWS_ROLE/API_KEY, `label`, `status` ACTIVE/INVALID/REVOKED, `active_version`, `data_region_consent`, timestamps) | `app` / backend | Track M2 |
| `provider_credential_version` (`credential_id`, `version`, `ciphertext`, `wrapped_data_key`, `kms_key_arn`, `algorithm`, `fingerprint`, `role_arn`, `external_id`, `created_at`, `destroyed_at`; unique `(credential_id, version)`) | `app` / backend | Track M2 |
| View `worker_credential_v` (only credentials referenced by a non-terminal execution of the same owner) | `app` view, read by AI service | Track M2 |
| `provider_call`: `billing_owner`, `credential_id`, `profile_id`, `catalog_version`, `fallback_of_call_id` | `research` / AI service | Profile and catalogue columns in Phase 3 only if they fit the existing `model_or_endpoint` and `price_catalog_version` columns (no scope change); the rest in M2 |
| `research_execution` totals split: platform and user-key estimated cost | `app` / backend | Track M2 |
| `FailureCode` + `CREDENTIAL_INVALID`, `PROVIDER_QUOTA_EXCEEDED`; `execution-failed` payload v2 | Contract | Track M2 |
| Model catalogue schema and data file under `contracts/` | Contract | Track M1 (Phase 3 keeps the catalogue inside the AI service) |

## 11. Contract changes

- `ExecutionConfig` v1: optional `modelRouting` (track M1). Additive, so v1 stays.
- `execution-failed` payload v2 with the two new failure codes (track M2).
- `contracts/catalog/model-catalog.v1.schema.json` and the catalogue data (track M1), read by both services.
- The public API gains credential endpoints (write-only secrets) and routing-rule endpoints, described in the generated OpenAPI file (tracks M1 and M2).

## 12. ADR changes

| ADR | Change | Status after approval |
|---|---|---|
| ADR-009 | Revise the gateway design: provider-neutral core plus adapters, model profiles, capability-driven structured-output strategy (F-3), parameter mapping (F-4), credential resolver returning the platform role; correct F-9. Region decision unchanged. Bedrock remains the only MVP provider. | Proposed, then Accepted with D-09 |
| **ADR-013 (new)** | Provider-independent LLM layer and model routing: layers, catalogue, routing hierarchy and resolution rule, snapshot, fallback policy, qualification. | Proposed |
| **ADR-014 (new)** | User-supplied provider credentials: kinds, envelope encryption with KMS, isolation, rotation and revocation, billing boundary, consent, the SEC-18 exception. | Proposed (implementation post-MVP) |
| ADR-003 | Embedding spaces and the `chunk_embedding` table; re-indexing procedure; embeddings outside generative routing. | Decided with D-10 |
| ADR-004 | Credential tables in `app`, written by the backend; worker reads through a view only. | Amendment at M2 |
| ADR-005 | Two new failure codes. | Amendment at M2 |
| ADR-008 | Model catalogue as a shared contract; `execution-failed` v2. | Amendment at M1/M2 |
| ADR-012 | Credentials KMS key; `sts:AssumeRole` exception; egress allowlist for non-AWS providers. | Amendment at M2 |
| security.md | New requirements, for example SEC-30 write-only credential API; SEC-31 encryption context and decrypt permissions; SEC-32 secret-free logs, traces, checkpoints and events (canary tests); SEC-33 no user-supplied endpoints; SEC-34 per-provider data consent. | Added at M2 |

## 13. Phased plan

The current roadmap is unchanged. Items marked "within scope" refine work already planned; everything else is post-MVP.

| When | Work | Scope impact |
|---|---|---|
| **Phase 3** (within scope) | Build the planned gateway as core plus `BedrockConverseAdapter` and `FakeAdapter`; model profiles and task requirements in an AI-service catalogue; capability-driven structured-output strategy; parameter mapping; a `CredentialResolver` that returns the platform role; the import-linter rule; graph tests with fake profiles of different capabilities. | None: same deliverables, different internal structure. Approve with D-09 / D-20 before Phase 3. |
| **Phase 4** (within scope, if D-22) | `embedding_space` and `chunk_embedding` instead of a column on `chunk`. | None: replaces planned schema. |
| **Phase 7** (within scope) | The benchmark already planned also records per-model results, so it can serve as the qualification gate later. | None. |
| **Track M1** (post-MVP): per-agent model selection, platform-paid | Catalogue as a shared contract; routing rules at user and project scope (and per execution); backend resolution and snapshot; UI showing resolved models, cost implications and data location; only Bedrock profiles that passed qualification. | New feature. No secrets involved. |
| **Track M2** (post-MVP): credential vault and Bedrock BYOK | KMS key (approval needed); credential tables, write-only API, verification; `AWS_ROLE` credentials with external ID; `sts:AssumeRole` exception; billing owner, split totals, usage views; failure codes v2; revocation and rotation; security review and penetration test of the credential path. | New feature; paid resource; security-sensitive. |
| **Track M3** (post-MVP): a second provider | One new adapter (for example the Anthropic API) and its profiles; `API_KEY` credentials; data-residency consent; egress allowlist; qualification runs. No agent code changes; this track is the proof that the seam works. | New provider. |
| **Track M4** (optional): BYOK embeddings | Project-level embedding space on a user credential; re-embedding jobs; degraded lexical mode. | Only on clear demand. |

Where the tracks go relative to spec Phase 10 (specialized research domains) is your call (D-26). M1 before M2 is recommended: per-agent choice is useful on its own and carries no secret-handling risk.

**Acceptance criteria worth fixing now:**

- Phase 3: adding a new adapter in a test (a fake "second provider" with different capabilities) needs no change in `workflows/` or `domain/`; the import-linter rule passes; every task's schema passes each enabled profile's schema-subset check.
- M2: two users' concurrent executions on one worker never use each other's credentials (test); no planted canary key appears in logs, traces, events or checkpoints (test); revocation stops a running execution at its next call (test); KMS decrypt with a wrong encryption context fails (test).

## 14. Risks

| Risk | Mitigation |
|---|---|
| Quality drops when users pick weaker models | Qualification per task (§7.6); the report's methodology lists models used; warnings in the UI |
| Credential leakage | Envelope encryption, write-only API, decrypt only in the worker, canary tests, short in-memory lifetime, CloudTrail on KMS |
| Cross-tenant credential use in a shared worker | Per-call sessions, view restricted to running executions, encryption context, concurrency test |
| Silent change of payer through fallback | Billing-boundary rule (§7.5), recorded in `provider_call` |
| Capability drift (providers change behavior or limits) | Catalogue tests against discovery APIs where available; adapters' contract tests with recorded responses; qualification reruns |
| Data residency surprises with non-AWS providers | Per-provider consent, region shown per agent, EU-only default for platform calls |
| Over-engineering before the MVP | Only the internal seam is built in Phase 3; every user-facing piece is post-MVP |
| BYOK seen as "free" for the platform | Platform still pays search, embeddings, compute and storage; separate limits for BYOK users |

## 15. Decisions for your approval

| ID | Decision | Recommendation | Needed before |
|---|---|---|---|
| D-20 ✔ approved 2026-12-19 | Provider-independent LLM layer | Gateway core plus provider adapters, model profiles, task requirements, credential resolver; Bedrock Converse is the only MVP adapter (folds into D-09; fixes F-1, F-3, F-4, F-5, F-9) | Phase 3 |
| D-21 | Routing hierarchy and resolution rule | Policy layer plus rules at system, user, project and execution scope, targets default, agent and task; **target first, then scope**; resolved once per execution and snapshotted; MVP implements only the system layer | Phase 3 (system layer); M1 (the rest) |
| D-22 | Embeddings | Platform-managed, outside generative routing; `embedding_space` and `chunk_embedding` with partial indexes; re-indexing procedure; BYOK embeddings deferred to optional M4 | Phase 4 (with D-10) |
| D-23 | Credential storage and access | KMS envelope encryption in PostgreSQL; backend encrypts only, worker decrypts only; Bedrock BYOK through a role with an external ID (no stored AWS secrets, no Bedrock API keys); narrow `sts:AssumeRole` exception to SEC-18 | M2 |
| D-24 | Fallback and billing boundary | Fallback only on availability failures, only to listed selections meeting the task's requirements, never across payers without explicit opt-in | Phase 3 (platform-only rules); M2 |
| D-25 | Billing and quotas | `billing_owner` on every call; platform quotas count platform cost only; execution limits still apply to BYOK with a separate hard cap; new failure codes in `execution-failed` v2 | M2 |
| D-26 | Sequencing | *Superseded by the combined plan in agent-teams.md §19 (M1 = T2, M2 = T4, M3 = T5).* Originally: tracks M1 → M2 → M3 after the MVP, M4 optional | After Phase 9 |
| D-27 | Third-party providers and data residency | Allowed only with per-provider consent from the user and the processing location shown; platform-paid calls stay in EU regions; no user-supplied endpoints | M3 |

**Not decided here, needed later:** which second provider (M3); the BYOK hard cost cap; whether refusals may trigger a fallback for any task; the price of BYOK plans relative to the platform's remaining costs.
