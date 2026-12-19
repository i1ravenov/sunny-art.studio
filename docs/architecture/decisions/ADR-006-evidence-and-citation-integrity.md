# ADR-006: Evidence, verification and citation integrity

- **Status:** **Accepted** (2026-12-18), approved as D-11 with the clarifications in decisions 7 and 8
- **Date:** 2026-12-18
- **Decision IDs:** D-11
- **Related:** ADR-004, ADR-009; plan §4.3, §6.7

## Context

The core promise of Sunny Art is traceable, evidence-backed research (spec §7; CLAUDE.md §3, §11). Every citation must refer to an actually collected source. Titles, URLs, authors, dates, quotes and page numbers must never be fabricated (§7.5). LLM confidence must not be presented as a calibrated probability (§7.6). Repeated copies of one article must not count as independent confirmation (§7.4).

## Problem

1. The specification defines a claim as "extracted from a source" and evidence as "supports a claim, with provenance". This is circular: is the passage a claim came from also its evidence?
2. Who assigns verification statuses, the LLM or code?
3. How can we *guarantee*, rather than hope, that citations and quotes are real?
4. How is a report still produced when the budget is exhausted?

## Considered alternatives

| Topic | Options |
|---|---|
| Status assignment | **Deterministic rules over LLM-labeled evidence** · the LLM assigns the status directly · a numeric LLM confidence score |
| Citation format from the model | **Internal evidence IDs only; references rendered from the database** · the model writes URLs or titles, matched afterwards |
| Quote checking | **Exact substring match after normalization** · fuzzy matching with a threshold · no check |
| Corroboration counting | **Independent origin groups** · distinct URLs · distinct domains |

## Decision

1. **Evidence model.** `evidence` = (claim, snapshot, character range, exact `quote`, `stance` ∈ {SUPPORTS, CONTRADICTS, QUALIFIES}, `directness`, `relevance`, `is_origin`, rationale). The passage a claim was extracted from is stored as origin evidence. Additional evidence comes from other passages (plan Phase 4).
2. **Independence.** Each snapshot gets an `origin_group_id` from deterministic heuristics: identical content hash, near-duplicate SimHash, canonical or syndication links, and the same site. Corroboration is counted per origin group, not per URL.
3. **Verification rules** (versioned as `rule_version`, evaluated in order, initial proposal to be tuned with the benchmark):

   | Rule | Status |
   |---|---|
   | Evidence assessment didn't run (budget, time or error) | `UNVERIFIED` |
   | DIRECT, HIGH-relevance CONTRADICTS evidence from an origin group independent of the supporting groups | `CONTRADICTED` (the report shows both sides) |
   | ≥ 2 independent origin groups with DIRECT SUPPORTS, **or** ≥ 1 DIRECT SUPPORTS from a primary or authoritative source (for example official documentation, a standard, or the original paper) | `SUPPORTED` |
   | Support that is only INDIRECT, or covers part of the claim, or QUALIFIES evidence present | `PARTIALLY_SUPPORTED` |
   | Otherwise (for example a single non-authoritative source) | `INSUFFICIENT_EVIDENCE` |

   The LLM classifies stance, directness and relevance per piece of evidence. **Code computes the status.** Each assessment stores the counts that drove it and a deterministic explanation. No numeric confidence is shown.
4. **Quotes.** A quote is accepted only if it is an exact substring of the stored snapshot text at the stated range, after Unicode NFKC and whitespace normalization. Otherwise the evidence is not stored, only counted in metrics, so every stored evidence row is verified by construction. A claim whose *origin* quote fails is dropped as well: we can't show where it came from.
5. **Citations.** The report generator outputs a `ReportDocument` whose blocks cite **evidence IDs**. `report_citation.evidence_id` is a foreign key. The validator checks that each citation belongs to the same execution. It strips URLs from model text and requires FINDING and CONCLUSION blocks to cite `SUPPORTED` or `PARTIALLY_SUPPORTED` claims; otherwise the block is downgraded to INTERPRETATION and flagged. The references list is rendered from database metadata. One LLM repair attempt is allowed before deterministic downgrading.
6. **Report reserve.** A configurable share of the cost and token budget, plus time (default 15% and 3 minutes), can be spent only by report generation, so a run that reaches a research limit can still pay for its narrative report. The token share applies only when a token limit is configured; by default tokens are unlimited. **The reserve is best effort, not a guarantee** (approved as initial configurable defaults on 2026-12-18): pre-flight estimates can be wrong, and infrastructure or provider failures can prevent the report however much reserve is left. Those cases end as decision 8 describes.
7. **What a status means** (clarification at approval). The rules evaluate whether the *collected* evidence is **sufficient and consistent** for a claim. They do **not** establish objective truth. `SUPPORTED` means "the collected sources meet the support rule", not "true": sources can be wrong or outdated, and several sources can repeat one error that the independence heuristics miss. The UI labels statuses as judgments about the evidence (for example "Supported by collected evidence"), every report's methodology section states this, and product text never says "verified fact" or "proven".
8. **How the final report is produced** (clarification at approval). There are two kinds of report, both `ReportDocument` v1 with a `kind` field:
   - `NARRATIVE`: written by the LLM from the evidence and validated as in decision 5.
   - `EVIDENCE_SUMMARY`: rendered by deterministic code from the database, with no LLM call and no cost. It lists the question, the plan, the sources, every claim with its status and verified quotes, the unresolved questions, the limitations (including why there is no narrative) and the references. It has no executive summary and no conclusions.

   | Situation | Report | Status |
   |---|---|---|
   | Normal end or a research limit, with enough reserve | Narrative | `COMPLETED` (`COMPLETE` or `INCOMPLETE`) |
   | The reserve is smaller than the report call's pre-flight estimate, or the deadline passes during report generation | Evidence summary | `COMPLETED` + `INCOMPLETE` (`BUDGET_EXHAUSTED` or `TIME_LIMIT`) |
   | LLM provider unavailable after retries (any stage) | Evidence summary of what was collected | `FAILED` (`PROVIDER_UNAVAILABLE`) |
   | Narrative still schema-invalid after one repair attempt | Evidence summary | `FAILED` (`INVALID_MODEL_OUTPUT`) |
   | All searches failed technically | Evidence summary | `FAILED` (`SEARCH_UNAVAILABLE`) |
   | Cancelled, and the worker acknowledges | Evidence summary | `CANCELLED` |
   | Worker gone (crash after the last attempt, database unreachable, force-cancel, watchdog timeout) | None; collected plan, sources and claims stay viewable | `FAILED` or `CANCELLED` |

   Citation problems inside a schema-valid narrative never fail the run; they are handled by downgrading blocks (decision 5).
9. **The same checks for every agent** (clarification, D-31 and D-32, approved 2026-12-19). Every agent's output passes the same quote verification, verification rules and citation validation, whatever agent, role or team produced it ([ADR-015](ADR-015-configurable-agent-teams.md)). Roles and teams cannot change output schemas or verification rules. Agents communicate only through validated research artifacts; there is no free-form agent-to-agent chat, and content from another agent is treated as untrusted data.

## How it works

The model is good at reading ("does this passage support this statement?") and bad at self-assessment. Splitting the work lets each part do what it can be trusted with. Database constraints and exact-match checks make the most damaging failure, a fabricated citation, *structurally impossible* rather than merely unlikely.

## Consequences and trade-offs

- Reports may contain fewer strong statements than an unconstrained LLM would write. This is intended (spec §25).
- A status is only as good as the sources found. The system can say "the collected evidence supports this"; it cannot say "this is true".
- Exact quote matching rejects some genuine paraphrases. We prefer false negatives to fabricated quotes.
- Authority tiers and independence heuristics are approximations. They are disclosed in the report's limitations and refined with evaluation data.
- Rule changes are versioned, and old assessments keep their `rule_version`.

## Revisit when

Benchmark results show systematic misclassification, or domain-specific verification is introduced (for example Lean-kernel checking for mathematical proofs, which gets its own ADR).
