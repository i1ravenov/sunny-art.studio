# Sunny Art — Research Workflow

**Status:** Architecture baseline from Phase 0. Nothing described here is implemented yet.
**Depends on decisions:** D-05, D-11 (approved, with clarifications). The absence of a plan-approval gate is D-06 (open). Parts that depend on an open decision may change when it is decided; see [decisions-for-approval.md](decisions-for-approval.md).
**Origin:** moved from [implementation-plan.md](implementation-plan.md) §6.6–6.7 on 2026-12-18. Section numbers are kept, so a reference such as "§8.5" points to the same text wherever it lives; the [document map](overview.md#document-map) lists where each section is.

---

## 6. Python AI service and LangGraph implementation plan

### 6.6 Research graph (`workflows/general`)

**State.** The state holds IDs only and stays small: `execution_id`, `project_id`, `config`, `iteration_no`, `plan_id`, `open_subquestion_ids`, `snapshot_ids_this_iteration`, `claim_ids`, `stop_reason`. Budget is *not* kept in state: the guard reads the sum from `provider_call`, which is the source of truth.

**Agents and dispatch (D-28 to D-33, approved 2026-12-19; [agent-teams.md](agent-teams.md)).** The graph is the `STANDARD_PIPELINE` pattern run by the built-in `standard` team: one agent per predefined role (`planner`, `researcher`, `claim_extractor`, `report_writer` in Phase 3), equivalent to the pipeline below. Stages request a capability; the dispatcher sends work items (for example one per subquestion) to the agents that have it, fanning out with `Send` under our own concurrency limits. Each agent run catches and records its own failure instead of raising, so sibling results are kept. Agents and runs are recorded in `agent_instance` and `agent_run` (data-model §4.3). Deterministic steps are not agents and run the same way for every team.

**Guard wrapper.** Before every node, check the lease, cancellation, the deadline and the budget. Emit `STAGE_CHANGED` when the stage changes, and `USAGE_UPDATED` (cumulative totals) after a node that recorded provider calls. When it finds an acknowledged cancellation, it writes the evidence summary and then `EXECUTION_CANCELLED`. Long nodes (fetching many sources, extracting claims per subquestion) also go through the guard between items, because every provider call does. This bounds how far a single node can overrun the deadline or delay a cancellation.

| # | Node | Kind | Writes | Events | Phase |
|---|---|---|---|---|---|
| 1 | `plan` (request analysis, planning, decomposition in one call) | LLM | `research_plan`, `plan_subquestion` | `PLAN_CREATED` | 3 |
| 2 | `generate_queries` | LLM | — (queries passed on) | — | 3 |
| 3 | `search` | Deterministic tool calls | `search_query`, `search_result`, `provider_call` | `SEARCH_STARTED` | 3 |
| 4 | `select_sources` | Deterministic (dedupe URLs, domain diversity, caps) | `search_result.selected` | `SOURCES_COLLECTED` | 3 |
| 5 | `fetch_and_process` | Deterministic (SSRF guard, robots, extract, normalize, hash, chunk) | `source`, `source_snapshot`, `execution_source`, `chunk` | `SOURCES_PROCESSED` | 3 |
| 6 | `embed_chunks` | Deterministic plus embedding API | `chunk.embedding` | — | 4 |
| 7 | `retrieve_documents` (project RAG) | Deterministic | `execution_source` | — | 5 |
| 8 | `extract_claims` | LLM per subquestion | `claim`, origin `evidence` | `EVIDENCE_ANALYSIS_STARTED` | 3 |
| 9 | `link_evidence` (cross-source stance) | Retrieval plus LLM | `evidence` | — | 4 |
| 10 | `assess_claims` | **Deterministic rules** | `claim_assessment` | — | 3 (v0), 4 (v1) |
| 11 | `detect_conflicts` | Similarity plus LLM, bounded pairs | `claim_conflict` | — | 4 |
| 12 | `analyze_gaps` | LLM plus coverage metrics | `research_iteration.gap_assessment` | — | 6 |
| 13 | `decide_iteration` | **Deterministic policy** | `research_iteration.decision` | `ITERATION_STARTED` (on continue) | 3 (always stop), 6 |
| 14 | `generate_report` | LLM (may spend the reserve) | — | — | 3 |
| 15 | `validate_report` | **Deterministic** (one LLM repair attempt) | `report`, `report_citation` | `REPORT_CREATED` | 3 |
| 16 | `finalize` | Deterministic | totals | `EXECUTION_COMPLETED` | 3 |

The edges run 1→2→3→4→5→(6)→(7)→8→(9)→10→(11)→(12)→13. Node 13 then routes to 2 with gap-focused subquestions or to 14. After that, 14→15→16. When the guard triggers on budget or time, it routes straight to 14 (the reserve pays for it), then 15→16, with outcome `INCOMPLETE`. When the narrative report can't be produced (reserve too small, provider unavailable, invalid output), node 14 is replaced by the deterministic evidence summary (§6.7, "How the final report is produced"). A technical failure ends with the failure handler: it writes the evidence summary (with `REPORT_CREATED`) and then `EXECUTION_FAILED`. Every event's producer, audience and backend effect is listed in [messaging.md §8.8](messaging.md#88-event-catalogue-contracts-v1).

### 6.7 Deterministic policies (unit-testable, versioned)

- **BudgetGuard:** tokens, estimated cost, wall-clock time, number of searches and number of sources, with a report reserve (default 15% of the cost limit, and of the token limit when one is set, plus 3 minutes). There is no token limit unless one is configured. **The reserve is best effort, not a guarantee:** pre-flight estimates can be wrong, and an infrastructure or provider failure can stop the report however much reserve is left. Those cases end as the table below describes (an evidence summary, or no report if the worker itself is gone).
- **IterationPolicy:** stop if any of these holds (the reason recorded is in brackets): the completion criteria are met, meaning each high-priority subquestion has ≥1 claim that is `SUPPORTED` or `PARTIALLY_SUPPORTED` [`CRITERIA_MET`]; the iteration limit is reached [`ITERATION_LIMIT`]; remaining budget is below the estimated cost of one more iteration [`BUDGET_EXHAUSTED`]; or the last iteration added fewer than N new supported claims [`NO_NEW_EVIDENCE`].
- **VerificationRules v1:** see ADR-006. Uses independent origin groups, directness and the source authority tier. `rule_version` is stored with every assessment. **What a status means (D-11, approved with clarification):** the rules judge whether the *collected* evidence is sufficient and consistent for a claim. They do not establish objective truth. `SUPPORTED` means "the collected sources meet the support rule", not "true": sources can be wrong or outdated, and several sources can share one error that the independence heuristics miss. The UI labels statuses accordingly (for example "Supported by collected evidence"), and every report's methodology section says so. Product text never uses words like "verified fact" or "proven".
- **CitationValidator:** every citation resolves to evidence from the same execution (all stored evidence has a verified quote). FINDING and CONCLUSION blocks need ≥1 citation to a `SUPPORTED` or `PARTIALLY_SUPPORTED` claim, otherwise they are downgraded to INTERPRETATION and flagged. URLs in model-written text are stripped. A LIMITATIONS section is mandatory when the outcome is INCOMPLETE.
- **Report sections** follow spec §18. Two are filled deterministically, not by the model: *Unresolved Questions* lists the subquestions without a `SUPPORTED` or `PARTIALLY_SUPPORTED` claim (DoD item 11, from Phase 3), and *References* is rendered from database metadata. *Contradictions* is added in Phase 4.
- **QuoteVerifier:** exact substring match after Unicode NFKC and whitespace normalization. Fuzzy matching is never accepted.
- **SSRF guard:** see §11.

**How the final report is produced (D-11, approved with clarification).** There are two report kinds, both stored as `ReportDocument` v1 with a `kind` field:

- **Narrative** (`NARRATIVE`): written by the LLM from the collected evidence, then validated (citations, statement types, URL stripping).
- **Evidence summary** (`EVIDENCE_SUMMARY`): rendered by deterministic code from the database, with no LLM call and therefore no cost. It contains the research question, the plan, the sources used, each claim with its status and verified quotes, the unresolved questions, the limitations (including why there is no narrative) and the references. It has no executive summary and no conclusions, because those need synthesis. Its citations are valid by construction.

| Situation | Report | Final status |
|---|---|---|
| Normal end, or a research limit reached, with enough reserve left | Narrative, paid from the report reserve | `COMPLETED` (`COMPLETE` or `INCOMPLETE`) |
| The reserve is smaller than the report call's pre-flight estimate, or the deadline passes during report generation | Evidence summary | `COMPLETED` + `INCOMPLETE` (`BUDGET_EXHAUSTED` or `TIME_LIMIT`) |
| The LLM provider is unavailable after retries, at any stage including the report | Evidence summary of what was collected so far | `FAILED` (`PROVIDER_UNAVAILABLE`) |
| The narrative is still schema-invalid after its one repair attempt | Evidence summary | `FAILED` (`INVALID_MODEL_OUTPUT`) |
| All searches failed technically | Evidence summary | `FAILED` (`SEARCH_UNAVAILABLE`) |
| The user cancels and the worker acknowledges | Evidence summary | `CANCELLED` |
| The worker is gone (crash after the last attempt, database unreachable, force-cancel, watchdog timeout) | None. The plan, sources and claims collected so far stay viewable | `FAILED` or `CANCELLED` |

Citation problems inside a valid narrative never fail the run: blocks are downgraded to INTERPRETATION and flagged, as described for the CitationValidator.
