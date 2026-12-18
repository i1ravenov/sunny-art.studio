# Architecture Decision Records

Every ADR records context, problem, considered alternatives, decision, and consequences (CLAUDE.md §8). An accepted ADR is never edited silently. When a decision changes, write a new ADR that supersedes it.

**Status values:** `Proposed` → `Accepted` | `Rejected`; later `Superseded by ADR-NNN`. *Accepted, conditional* means accepted subject to a verification step named in the ADR; the outcome of that step is recorded in the ADR. An ADR that covers several decisions can be accepted in part; its status line says which part.

| ADR | Title | Status | Decision ID |
|---|---|---|---|
| [ADR-001](ADR-001-polyglot-architecture.md) | Polyglot architecture and service boundaries | Accepted | D-03 |
| [ADR-002](ADR-002-async-processing.md) | Asynchronous processing: SQS, outbox, event table, leases, checkpoints | Accepted (D-02, D-03); D-04 part Proposed | D-02, D-03, D-04 |
| [ADR-003](ADR-003-vector-storage.md) | Vector storage and embeddings | Proposed | D-10 |
| [ADR-004](ADR-004-data-ownership-and-migrations.md) | Data ownership, schemas and migrations | Accepted | D-01 |
| [ADR-005](ADR-005-execution-lifecycle.md) | Execution lifecycle and status model | Accepted (D-05); D-06 part Proposed | D-05, D-06 |
| [ADR-006](ADR-006-evidence-and-citation-integrity.md) | Evidence, verification and citation integrity | Accepted | D-11 |
| [ADR-007](ADR-007-authentication.md) | Authentication and session model | Accepted | D-07 |
| [ADR-008](ADR-008-service-contracts.md) | Service contracts | Accepted | D-12 |
| [ADR-009](ADR-009-llm-gateway-and-models.md) | LLM gateway and model selection | Proposed (region input decided) | D-09 |
| [ADR-010](ADR-010-search-provider.md) | External search provider | Accepted, conditional (Tavily, pending verification) | D-08 |
| [ADR-011](ADR-011-local-development-environment.md) | Local development environment | Proposed | D-13 |
| [ADR-012](ADR-012-aws-deployment-topology.md) | AWS deployment topology and cost posture | Proposed (security requirements strengthened) | D-14 |

## Template

```markdown
# ADR-NNN: Title

- **Status:** Proposed
- **Date:** YYYY-MM-DD
- **Decision IDs:** D-xx
- **Related:** ADR-…

## Context
## Problem
## Considered alternatives
## Decision
## How it works
## Consequences and trade-offs
## Revisit when
```
