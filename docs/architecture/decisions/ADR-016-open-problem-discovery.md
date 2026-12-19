# ADR-016: Open Problem Discovery (validation milestone V1)

- **Status:** **Accepted** for D-40, D-41, D-42, D-44, D-46 and the dataset part of D-45 (2026-12-19, with your conditions). D-43 and the thresholds of D-45 remain **Proposed**. Nothing is implemented.
- **Date:** 2026-12-19
- **Decision IDs:** D-40 to D-46
- **Related:** ADR-002, ADR-005, ADR-006, ADR-009, ADR-013; analysis in [open-problem-discovery.md](../open-problem-discovery.md)

## Context

Before the MVP is complete, one concrete workflow is to be validated: find the open problems and conjectures an author mentions in a mathematical PDF, with exact provenance, for human review. Only Phase 1 is built. You excluded AWS cost from this validation and chose a local open-weight model.

## Problem

How can this be validated without building a second pipeline, without confusing what an author asserts with what is true or with what a model believes, and without turning a temporary model choice into architecture?

## Considered alternatives

| Topic | Options |
|---|---|
| Placement | **Milestone V1 between Phases 2 and 3** · a prototype before Phase 2 · after Phase 5 |
| Domain model | **Problem, mention and mention evidence** · reuse `claim` |
| Model | **Local open-weight model behind an adapter** · Bedrock · a non-AWS hosted API |
| Job model | **`ANALYSIS` subject** (proposed) · job type on the document · a research execution |

## Decision

1. **Milestone (D-40).** V1 sits between Phase 2 and Phase 3. It covers Open Problem Discovery only; the MVP stays general-purpose. Components it needs from Phases 3 and 5 are built to their existing designs; the move takes effect when implementation is approved.
2. **Model, temporary validation choice (D-41).** V1 experiments and V1 itself use a local open-weight model through one adapter behind the D-20 gateway core. No Bedrock and no AWS cost. A cloud comparison needs evidence and a separate explicit approval. **This is not a production decision:** the production provider remains Amazon Bedrock (spec §11.7, D-20). This is a V1-only exception to ADR-013's "Bedrock is the only MVP provider"; ADR-013 itself is unchanged. No routing, fallback or multi-provider features are added for it, and the adapter cannot be enabled in the `aws` profile. At the end of V1 the adapter is kept or removed by a new decision.
3. **Domain (D-42).** A mathematical problem (`app.open_problem`) is distinct from its mentions (`research.problem_mention`) and their evidence. Author-asserted status, literature status, extraction judgment and human review are independent. Literature status is `NOT_CHECKED` throughout V1. Problem identity is not tied to one document, so cross-document deduplication can be added later.
4. **Evidence.** The principles of ADR-006 apply unchanged: the model proposes, code verifies. Explicit openness needs an exact verified passage. Stored text is not NFKC-normalized; NFKC is used only to compare.
5. **Job model (D-43, proposed).** `ANALYSIS` is added to job subject and job types, with `app.document_analysis` holding status, budget and events. A document job cannot do this because attempts are counted per subject and job type, so repeated analyses would exhaust them; a research execution requires a question, research stages and a report. ADR-002 is changed only if this is approved.
6. **Outcomes.** The statuses, outcomes, completion reasons and failure codes of ADR-005 are sufficient; none is added. A window that cannot be analyzed fails the run.
7. **No agent teams (D-44).** Model calls are system calls; no agent records or configurable roles.
8. **Gates (D-45, D-46).** An extraction feasibility experiment and a local-model evaluation against a phrase-matching baseline come before production work. The dataset and procedure are independent of the model, with a held-out test set.

## How it works

Ingestion turns a PDF into immutable page text. The model proposes passages; code keeps only those found exactly in that text and derives page and section itself. Humans confirm, correct and merge. Model output and human edits live in different tables with different writers (ADR-004).

## Consequences and trade-offs

- Some Phase 3 and Phase 5 work is built earlier, so those phases shrink.
- A local model costs no money and keeps documents on the machine, but may be slower and weaker than a hosted one, and its results do not predict Bedrock quality.
- One more adapter exists, at least for the length of V1.
- Mathematics appears before the MVP in a narrow form (spec §10 and §2.2 say post-MVP).

## Revisit when

E0 or E1 fails its gate; local models prove insufficient; V1 ends; or cross-document deduplication is wanted.
