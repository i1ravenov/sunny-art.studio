# Sunny Art — Validation Milestone V1: Open Problem Discovery

**Status:** **Approved in principle with conditions** (2026-12-19). Nothing is implemented and no experiment has been run.
**Decisions:** D-40 to D-46 (§3). **ADR:** [ADR-016](decisions/ADR-016-open-problem-discovery.md).
**Scope:** Open Problem Discovery only. It is not the Mathematical Research Platform. The MVP stays general-purpose.

---

## 1. What V1 does

A user uploads one English, text-based mathematical PDF. The system lists the open problems, conjectures and open questions the author mentions, each tied to an exact passage and page. A person reviews the list and exports it as JSON or Markdown.

A model only **proposes** candidates and interpretations. It is never an authority on whether a problem is unsolved.

**Excluded:** Lean; automatic proving; checking a problem's current status; OCR; image-based formula recognition; a mathematical knowledge graph; cross-document deduplication; configurable agent teams or user-selectable roles; cloud LLM evaluation (unless separately approved).

## 2. What exists today

Only Phase 1 is built (users, projects, owner isolation, dev login, database roles, CI workflow, frontend shell; not yet committed). The queue and job machinery (Phase 2), LLM gateway (Phase 3), document pipeline (Phase 5) and quote checking (Phase 3) are **designs**. V1 builds the parts it needs once, as production components.

## 3. Decisions

| ID | Revised decision | State |
|---|---|---|
| D-40 | Milestone V1 sits between Phase 2 and Phase 3. Phase numbers do not change | **Approved.** *Conditional:* the work moved from Phases 3 and 5 (§5) takes effect when you approve V1 implementation |
| D-41 | A local open-weight model is the primary model for V1 experiments, behind a replaceable adapter. No Bedrock and no AWS cost. This is a validation choice, not the production provider | **Approved.** Cloud comparison **deferred**: needs evidence and a separate approval. No Bedrock budget is approved, including USD 30 |
| D-42 | Separate `OpenProblem`, `ProblemMention` and mention-evidence concepts, not `Claim`; three independent status dimensions; code validates quotes and provenance | **Approved** |
| D-43 | Analysis is a third job subject, `ANALYSIS` (§8) | **Proposed.** You asked for the explanation before ADR-002 changes |
| D-44 | No configurable agent teams or user-selectable roles in V1 | **Approved** |
| D-45 | Eight-document dataset, about 60–80 items, with the required categories; acceptance thresholds in §12 | Dataset **approved with conditions**. Thresholds **proposed** |
| D-46 | Extraction feasibility experiment on 3–5 documents before any pipeline work (§10) | **Approved as a precondition.** Running it still needs your documents and permission to install packages |

## 4. Order of work and gates

```text
Phase 2 ─► E0 extraction feasibility ─► dataset annotated and frozen ─► E1 local model vs baseline
        ─► your go/no-go ─► V1a document to text ─► V1b extraction ─► V1c review and validation ─► Phase 3
```

E0 and E1 are disposable experiments. They depend on no production code, so they can run before Phase 2 finishes.

## 5. Implementation steps (only after the go decision)

| Step | Delivers | Model |
|---|---|---|
| V1a | Upload, storage, sandboxed extraction, pages, sections, bibliography, cue-phrase candidates, raw export | None |
| V1b | Gateway core, fake and local adapters, budget guard, `provider_call`, extraction, quote validation, classification, deduplication | Local |
| V1c | Review UI, JSON and Markdown export, evaluation run and report | Local |

| Moves earlier | From | Stays where it was |
|---|---|---|
| Gateway core, `FakeAdapter`, model profiles, budget guard, `provider_call`, `ObjectStorage` with moto, `QuoteVerifier` | Phase 3 | `BedrockConverseAdapter`, search, fetching, claims, rules, reports, agents |
| PDF and text upload, ingestion sandbox, page-aware chunking, `source` and snapshot, ingestion events | Phase 5 | Embeddings, project RAG, document deletion |

Deleting a project must already remove its files in V1.

## 6. Domain model

### 6.1 Problem versus mention

A **mention** is one place in one document where an author talks about a problem. A **problem** is the mathematical question itself. Several mentions can point to one problem.

| Table | Writer | Content |
|---|---|---|
| `app.open_problem` | Backend | Own identity, project-scoped in V1. Title and reviewed statement, `literature_status`, review state |
| `research.problem_mention` | AI service | Insert-only. Analysis and snapshot, kind, author status, classification, confidence with reasons, context type, original text, normalized text, model-written statement (labeled as interpretation), duplicate key |
| `research.mention_evidence` | AI service | Role (`STATEMENT`, `OPENNESS`, `PROGRESS`), exact quote, character range, physical page, printed page label, section, coordinates (nullable) |
| `app.problem_mention_link` | Backend | Mention to problem. Created when an analysis completes; changed by merge and split |
| `app.problem_review` | Backend | Append-only human decisions and corrections |

`ProblemMention` and its evidence are written only by the AI service; human edits are only in `app` (ADR-004). A problem identity does not depend on any one document, so later cross-document deduplication can link mentions from several books to one problem, or group problems across projects, without rewriting mentions. V1 does neither.

This is not `Claim`: a claim is a factual statement judged for support. A mention records what an author says is unresolved.

### 6.2 Independent dimensions

| Dimension | Where | Values |
|---|---|---|
| Author-asserted status | Mention | `STATED_OPEN`, `CONJECTURED`, `PARTIALLY_SOLVED`, `SOLVED_IN_DOCUMENT`, `NOT_STATED` |
| Current literature status | Problem | **`NOT_CHECKED` only** in V1, enforced by a database constraint and present in every export |
| Extraction judgment | Mention | `EXPLICIT`, `POSSIBLE`, `AMBIGUOUS`; confidence `HIGH`, `MEDIUM`, `LOW` |
| Human review | Problem and mention | `UNREVIEWED`, `CONFIRMED`, `REJECTED` |

Also `kind`: `CONJECTURE`, `OPEN_PROBLEM`, `OPEN_QUESTION`, `RESEARCH_CHALLENGE`.

Confidence is derived by code from recorded signals (verified openness quote, cue phrase, agreement of labels). No model score is stored or shown, and no confidence value is evidence that a problem is open.

## 7. Evidence integrity

| Preserved | How |
|---|---|
| Original extracted text | The parser's text per page, unchanged and immutable |
| Normalized text | Derived by documented steps (line-end hyphens, whitespace), with an offset map back to the original |
| Physical PDF page | Computed by code from offsets |
| Printed page number | The PDF page label or detected folio, when available |
| Section | Heading path, plus how it was detected (outline or heuristic) |
| Coordinates | Stored when the chosen parser provides them |
| Versions | Parser name and version, extraction version, on every page and analysis |

Rules applied by code:

1. A mention whose statement quote is not an exact match in the stored text is dropped and counted.
2. `EXPLICIT` requires a verified openness quote: the passage where the author says it is unresolved.
3. An exercise is a candidate only with a verified openness quote.
4. Pages and sections never come from the model.
5. ADR-006's comparison rule (NFKC and whitespace) is kept for **matching**. Stored and displayed text is never NFKC-normalized, because that turns `x²` into `x2` and `ℕ` into `N`.

**Limit:** code proves the words are on that page. Whether they assert openness is a judgment, measured in evaluation and confirmed by the reviewer.

## 8. Job model: why ADR-002 needs an extension

ADR-002 covers two job subjects: executions and documents. A document analysis fits neither.

| Option | Problem |
|---|---|
| Job type on the `DOCUMENT` subject | Attempts are counted per subject and job type with a maximum of 4, so a second or third analysis of one document would inherit earlier attempts and soon be refused. There is nowhere to keep per-run status, budget, cancel request or event sequence |
| A `research_execution` with a new workflow | Requires a research question; its stages, `ExecutionConfig` limits, completion criteria and report all describe research. Every one would need an exception |
| **A new `ANALYSIS` subject** (recommended) | Each run is its own subject with its own attempts, lease, events and status |

**Exact change, applied in the V1 migration, not in Phase 2:**

- `research.job_run.subject_type` and `job_type` gain `ANALYSIS`; `research.processing_event.subject_type` gains `ANALYSIS`.
- New `app.document_analysis`: status, stage, outcome, completion reason, failure code, config snapshot, `cancel_requested_at`, `last_event_seq`, deadline, totals.
- The outbox gets `document.analysis.requested`; the watchdog and projector also cover analyses.

Unchanged: thin messages, delete-after-lease, fencing, 4 attempts, single recovery path, checkpoints.

## 9. Outcomes: ADR-005 needs no new value

| V1 situation | Status | Outcome / reason or failure code |
|---|---|---|
| Every window analyzed, any number of findings, including zero | `COMPLETED` | `COMPLETE` / `CRITERIA_MET` |
| Token budget spent | `COMPLETED` | `INCOMPLETE` / `BUDGET_EXHAUSTED` |
| Time limit reached | `COMPLETED` | `INCOMPLETE` / `TIME_LIMIT` |
| A window still has invalid output after repair and retry | `FAILED` | `INVALID_MODEL_OUTPUT` |
| Model runtime unavailable | `FAILED` | `PROVIDER_UNAVAILABLE` |
| Lost worker, deadline, queue timeout | `FAILED` | Existing codes |
| User cancels | `CANCELLED` | — |
| PDF has no text, is encrypted or malformed | No analysis | The document fails with its `DocumentFailureCode` |

`PARTIAL_COVERAGE`, proposed earlier, is **withdrawn**. It would have put a technical error under `COMPLETED` + `INCOMPLETE`, which your D-05 clarification forbids. Mentions already stored stay viewable after `FAILED`, with the list of pages not analyzed.

This reads a window as a **required** step, not a skippable "single item", because a list with silent gaps is misleading. If E1 shows frequent window failures, the question comes back with data.

### 9.1 Run time and the analysis time limit (proposed)

An analysis has its **own time limit**, separate from the research execution limits of D-18 (i) (20 min, hard cap 60 min), which stay unchanged.

| Setting in `analysis-config.v1` | Proposed starting value |
|---|---|
| Time limit | 8 hours, enough for an overnight run |
| Hard cap | 12 hours |

These are placeholders, not estimates: model speed has not been measured. Set the final values from E1. The token budget must be large enough that it does not stop a run first.

Run time is roughly number of windows × seconds per window. For V1:

- Results are saved after each window. A run that loses its worker resumes from the last checkpoint.
- Progress shows windows done and, after the first few, an estimated finish time.
- Keep output short (quotes and labels, no explanations), keep the model loaded, and put the fixed instructions first in the prompt.
- Skip pages that are clearly not content (contents, index, bibliography) by deterministic rules, and list the skipped pages in the coverage report.
- A local run needs the laptop to stay awake.

**Not in V1:** sending only cue-phrase windows to the model, or screening with the smaller model first. Both save time but can silently lose problems. Reconsider only if E1 shows run time is unacceptable and measures what would be lost.

## 10. E0: extraction feasibility experiment

**Question:** can a permissively licensed parser give text good enough for verified quotes and useful mathematics?

**Inputs:** 3–5 documents you choose, ideally: a LaTeX paper, a two-column paper, a textbook chapter with exercises, a paper with many footnotes, an older typeset scan-free PDF.

**Candidates** (installed only in a throwaway environment, from PyPI):

| Parser | Version | License | Download |
|---|---|---|---|
| pypdf (approved in D-19) | 7.4.2 | BSD-3-Clause | 0.4 MB |
| pdfplumber, with pdfminer.six | 0.11.11 / 20260107 | MIT | 0.1 MB + 6.6 MB |
| pypdfium2 | 5.15.2 | BSD-3-Clause and Apache-2.0, plus dependency licenses to review | 3.7 MB |

pdfplumber also pulls in Pillow (4.9 MB) and smaller dependencies. PyMuPDF is excluded (AGPL). Image-based formula recognition tools are out of scope.

**Method:** choose about 10 pages per document **before** seeing any output (formula-heavy, footnotes, two columns, headings, exercises). For each parser record:

| Measure | How |
|---|---|
| Mathematical notation | Sampled formulas rated intact, degraded but readable, or wrong |
| Formula corruption | Lost super/subscripts, symbols replaced or dropped, broken reading order |
| Page attribution | Physical index and printed label against the PDF viewer |
| Sections and footnotes | Headings found; footnotes separated from body text |
| Text quality | Ligatures, hyphenation, column order, running headers |
| Quote round-trip | Share of sentences copied by hand from the viewer that are found in the extracted text |
| Coordinates, runtime | Availability; seconds per 100 pages |

**Output:** `open-problem-discovery-feasibility.md`: results, a recommended parser and normalization, and a go, change-scope or stop recommendation. **Suggested gate:** page attribution 100% on sampled pages; at least 95% of sampled prose sentences found; formula results reported, with any document where statements are unreadable named.

**Disposable:** scripts live in an uncommitted `experiments/` folder and are deleted afterwards. No service, table, contract or pipeline is created. Documents are not committed.

## 11. E1: local model evaluation

### 11.1 Hardware (read from this machine)

MacBook Pro, Apple M3 Max (14 CPU cores, 30 GPU cores), 36 GB unified memory, macOS 26.3.1, **30 GB free disk**. Ollama 0.33.2 is installed.

Models of about 16–19 GB fit, one loaded at a time. Models of 35 GB and more do not. Speed on this machine has not been measured.

### 11.2 Candidates

| Role | Model | License (as published) | Quantization, size | Installed |
|---|---|---|---|---|
| Larger | `gemma4:26b` (25.2B parameters, 3.8B active), local id `08ae7ec1744b` | Apache-2.0 | Q4_K_M, 18 GB | **Yes** |
| Smaller | `gemma4:e4b` (8B with embeddings), local id `c6eb396dbd59` | Apache-2.0 | Q4_K_M, 9.6 GB | **Yes** |
| Optional third | `qwen3.8:27b` (dense) | Apache-2.0 | Q4_K_M, about 18 GB | No; a download needing your approval |

Start with the two installed models: two sizes, no download. Add the third only if neither meets the targets. The larger one is not assumed to be better.

Not chosen: Qwen4-35B-A3B (about 37 GB, does not fit); Muse Glimmer 1.5 (released December 2026, its usage policy not yet read); gpt-oss-20b (Apache-2.0, 14 GB, kept as a reserve).

**License caution:** Apache-2.0 is taken from the model cards and the license text shipped with the installed models. "Open weights" does not mean the training data or code is open. The Gemma license web page redirects elsewhere and its target was not read; confirm it before any commercial use.

### 11.3 Runtime

| Option | License | Note |
|---|---|---|
| **Ollama** (recommended) | MIT | Installed; JSON-schema output, seed, token counts and timings in its API |
| MLX-LM | MIT | Native to Apple silicon; possibly faster; a second runtime to set up |
| llama.cpp | MIT | Most control; more manual work |

Settings to fix and record: set `num_ctx` explicitly (Ollama's default on this memory class is 32k), temperature 0, fixed seed, thinking mode on or off, JSON-schema `format`. **Local only:** set `OLLAMA_NO_CLOUD=1`, use no cloud model, call `127.0.0.1`.

### 11.4 Adapter boundary

- **Experiment:** a disposable script with one small function, `generate(prompt, schema) -> structured result and usage`. Domain rules (quote matching, scoring) do not call Ollama directly.
- **V1 implementation:** one `OllamaAdapter` behind the gateway core of D-20, chosen by configuration and impossible to enable in the `aws` profile. No routing rules, fallback or second provider.

### 11.5 Recorded for every run

Model name and revision (digest), license, quantization, runtime and version, inference settings, prompt version and hash, dataset version and hash, input and output tokens, load and processing time, all metric results, hardware.

### 11.6 Speed measurements in E1

Measured on the development documents, for each candidate model:

| Variable | Values |
|---|---|
| Thinking mode | On, off |
| Window size | Two sizes, chosen from E0 page lengths and fixed before the run |

Record seconds per window (first call with model load reported separately), input and output tokens, peak memory, and the quality metrics of §12.4 for the same setting, so speed is never chosen without its effect on results. Report a projected run time for a 400-page book, labelled as a projection. Settings are chosen on development documents only, then frozen for the test set.

MLX-LM is tried only if the projected time does not fit the hard cap, and needs approval as a second runtime.

## 12. Evaluation methodology and acceptance criteria

### 12.1 Dataset

Eight documents: 3 written by us (committed), 3 open-access papers, 2 open-access textbook or survey chapters. Licenses are checked per document; where redistribution is not allowed, only link, hash and annotations are stored. Documents are not yet selected.

| Category | Minimum items |
|---|---|
| Explicit open problems | 25 |
| Implicit open problems | 10 |
| Ambiguous cases | 8 |
| Ordinary exercises (negative) | 10 |
| Solved problems | 8 |
| Other negatives (rhetorical questions, future-work remarks) | 8 |
| Groups of duplicate mentions | 8 (overlapping the above) |

### 12.2 Independence from the model

- A person who knows the mathematics annotates from the PDF, without seeing model output.
- Split **by document**: 5 development, 3 test. The split is fixed and hashed before any prompt or cue list is written.
- Prompts and the cue list are tuned on development documents only.
- The test set is run once per final configuration. If it is used to change anything, it is reported as no longer held out.
- The same files, annotations and scorer are used for the baseline and every model.

### 12.3 Baseline

Sentence-level phrase matching ("open problem", "open question", "conjecture", "it is unknown", "remains open", and so on). Direct phrases give `EXPLICIT`, hedged ones `POSSIBLE`; duplicates by identical normalized sentence. The list is frozen after development.

### 12.4 Metrics

A prediction matches an annotation when its quote covers at least half of the annotated span and is no more than three times its length. Matching is one to one.

| Measure | Definition |
|---|---|
| Recall | Matched annotations / annotations, separately for explicit, implicit, ambiguous |
| Precision | Matched predictions / predictions, overall and for `EXPLICIT` |
| Evidence accuracy | Correct physical page; correct section; openness quote that does assert openness |
| Classification accuracy | Confusion matrices for classification, kind and author status on matched items |
| Deduplication quality | Precision and recall over pairs of mentions |
| Operations | Rejected-quote rate, invalid-output rate, time and tokens per page |

Each model runs 3 times; report the spread. Always report counts beside ratios.

### 12.5 Acceptance (thresholds proposed)

**E1 go/no-go, test set:**

| Measure | Target |
|---|---|
| Explicit recall | ≥ 0.90 |
| `EXPLICIT` precision | ≥ 0.85 |
| Ordinary exercises marked `EXPLICIT` | 0 |
| Against the baseline | Higher recall on implicit items, without falling below the precision target |
| Implicit recall | Reported; 0.50 hoped for, not a gate |

**V1 quality, additionally:** section accuracy ≥ 0.90 where a usable outline exists; duplicates merged or suggested ≥ 0.90 with no wrong automatic merge; reviewer judges ≥ 0.80 of normalized statements faithful.

**V1 deterministic (CI, fake mode):** every stored mention has a verified quote and every `EXPLICIT` one a verified openness quote; fixture pages match exactly; another user gets 404; scanned, encrypted, malformed and oversized files fail cleanly; a killed worker leads to one completion without duplicates; a forced budget stop reports the unanalyzed pages; exports validate and say `NOT_CHECKED`; injection text changes nothing.

### 12.6 Dataset limitations (to repeat in every report)

Eight documents, about 30 test items: one error moves a ratio by several points. English only, a few subfields, text-based PDFs, few annotators, some documents written by the builders. It shows whether the approach is worth continuing; it says nothing general about mathematical literature.

## 13. Contracts, APIs and UI (designed now, written during V1)

**Contracts:** `document-analysis-requested.v1`, `analysis-config.v1`, `open-problem-export.v1`, events `ANALYSIS_STARTED`, `ANALYSIS_PROGRESS`, `ANALYSIS_COMPLETED`, `ANALYSIS_FAILED`, `ANALYSIS_CANCELLED`; `ANALYSIS` added to shared enumerations before any code consumes v1. The `DOCUMENT_INGESTED` description ("embedded") needs rewording.

**API (`/api/v1`):** upload, list, status and authorized download of documents; start, list, status and cancel of analyses; problem list and detail; reviews (confirm, reject, correct, merge); `export?format=json|markdown`.

**UI:** documents panel; analysis progress and coverage; problem list with filters; detail with quotes, pages, section, "open PDF at this page" and review actions; export. Adding a missed problem by hand is not in V1.

**Workflow:** ingestion stays a plain pipeline. Analysis is a small LangGraph graph: detect per window → validate quotes → classify → deduplicate → persist. Writes are idempotent per window. Model calls are `SYSTEM` calls with task names; no agent records.

**Security arriving with V1:** SEC-06, SEC-07, SEC-13, SEC-14, SEC-16, SEC-25, and escaping of document text in Markdown export.

## 14. Approved, conditional, deferred

| Approved | Conditional | Deferred or excluded |
|---|---|---|
| Milestone V1 between Phases 2 and 3 (D-40) | Moving Phase 3 and 5 work earlier: on implementation approval | Everything in §1 "Excluded" |
| Local-model-first validation, no AWS (D-41) | V1 implementation: on E0, E1 and your go | Cloud model comparison: separate approval |
| Domain concepts and evidence rules (D-42) | `ANALYSIS` subject and ADR-002 extension: proposed (D-43) | Cross-document deduplication |
| No agent teams (D-44) | Acceptance thresholds: proposed (D-45) | Production model choice |
| Dataset with required categories (D-45) | Running E0 and E1: documents and install permission | |
| Feasibility experiment first (D-46); D-16 roadmap update | | |

## 15. Unresolved decisions and conflicts

| # | Item | Why it matters | Proposed |
|---|---|---|---|
| 1 | **D-20 and ADR-013 say Bedrock is the only MVP provider.** V1 uses a local model | Direct conflict with an accepted decision | ADR-016 records a V1-only exception; ADR-013 is not edited |
| 2 | **Spec §10 and §2.2: mathematics is post-MVP** | V1 is a narrow mathematical feature | Roadmap §21 states the exception; amend §10 with one sentence if you agree |
| 3 | D-43 | ADR-002 extension | Approve §8 |
| 4 | Window failure ends the run as `FAILED` (§9) | Interprets D-05's single-item rule | Approve; revisit with E1 data |
| 5 | **Whole textbooks may exceed the 60-minute cap of D-18** on a local model | That cap was approved for research executions, not analyses | A separate analysis limit (§9.1): 8 h default, 12 h cap; confirm after E1 (§11.6) |
| 6 | D-17 (upload path), D-18 e and h (English, no OCR) | Needed for V1a, still open | Approve as recommended |
| 7 | Who annotates, and which documents | Nothing can be measured without them | You supply or choose documents and check annotations |
| 8 | Sending copyrighted books to a model | Local processing avoids a third party; redistribution of fixtures still needs a license | Commit only what the license allows |

D-09 is **not** needed for V1 any more, and D-10 never was.

## 16. Risks

| Risk | Mitigation |
|---|---|
| Extraction corrupts formulas | E0 gate; link to the original page |
| Local model misses implicit problems or returns invalid output | E1 gate; smaller windows; measured before building |
| Results read as "these problems are open" | `NOT_CHECKED` everywhere; author's quote shown first |
| Milestone grows | Exclusions in §1; no search, claims, reports or agents |
| Disposable experiment code becomes the pipeline | Uncommitted folder, deleted after the report |
