# Sunny Art — Product Specification

**Product:** Sunny Art
**Website:** https://sunny-art.studio
**Document:** Product Specification
**Version:** 1.1
**Status:** Initial product specification, amended after the architecture review
**Last Updated:** 2026-12-18

**Changes in 1.1** (approved as D-16 on 2026-12-18; see `docs/architecture/decisions-for-approval.md`): §6.3 default execution limits (D-18), §12 JUnit 6 and authentication (D-07), §14.1 authentication (D-07), §15.1 outcome, completion reason and failure handling (D-05), §20.1 `contracts/` folder (D-12), §21 roadmap reordered to deliver an end-to-end slice first.

---

# 1. Product Overview

## 1.1. Product Vision

Sunny Art is an AI-powered research platform designed to help users investigate complex questions, analyze information, evaluate evidence, and produce structured, verifiable research reports.

The platform transforms a research question into a systematic investigation process:

1. Understand the research question.
2. Develop a research plan.
3. Decompose the question into smaller tasks.
4. Search for relevant information.
5. Collect and process external sources and documents.
6. Extract claims and supporting evidence.
7. Analyze contradictions and source reliability.
8. Identify knowledge gaps.
9. Perform additional research iterations when necessary.
10. Generate a structured report with citations and limitations.
11. Preserve the research project and its history for future work.

The long-term vision is to create an extensible AI research environment supporting multiple research domains, including general research, mathematics, and science.

## 1.2. Core Value Proposition

Sunny Art aims to make complex research more systematic, transparent, reproducible, and accessible.

Its key differentiators are:

- **Verifiable Research:** Research conclusions are connected to identifiable sources and evidence.
- **Autonomous Investigation:** The system can identify knowledge gaps and initiate additional research iterations.
- **Evidence-Based Analysis:** Claims are evaluated against collected evidence rather than accepted solely because an LLM generated them.
- **Persistent Research Workspace:** Projects, sources, findings, hypotheses, and reports remain available between sessions.
- **Reproducible Experiments:** Computational experiments can preserve their inputs, parameters, outputs, and execution context.
- **Extensible Research Domains:** The platform can support specialized research engines without redesigning its core architecture.

## 1.3. Product Positioning

Sunny Art is not simply an AI chatbot or a document summarization tool.

It is a research workspace that coordinates AI-powered investigation, external information retrieval, evidence analysis, and structured knowledge generation.

The platform should prioritize the traceability and quality of research results over the appearance of autonomous intelligence.

---

# 2. Product Goals and Non-Goals

## 2.1. Primary Goals

The initial product must:

1. Allow users to create research projects.
2. Accept complex research questions in natural language.
3. Generate structured research plans.
4. Execute bounded, multi-step research workflows.
5. Search external information sources.
6. Process uploaded documents.
7. Extract claims and evidence.
8. Evaluate claims against available evidence.
9. Identify contradictions and missing information.
10. Generate reports with source citations.
11. Preserve research history and artifacts.
12. Provide execution progress and status information.
13. Track resource consumption and research execution costs.
14. Support evaluation of research quality.

## 2.2. Non-Goals for MVP

The initial release will not attempt to:

- Build a fully autonomous general-purpose scientist.
- Guarantee the correctness of every generated conclusion.
- Guarantee the discovery of new scientific or mathematical results.
- Replace professional scientific peer review.
- Provide universal formal verification of arbitrary reasoning.
- Execute arbitrary user-provided code without restrictions.
- Implement a large ecosystem of independent autonomous agents.
- Support every research domain from the beginning.
- Introduce complex enterprise multi-tenancy and billing before product validation.

## 2.3. MVP Success Criteria

The MVP should demonstrate that Sunny Art can:

- Complete an end-to-end research task.
- Produce a research plan before investigation.
- Collect and preserve source references.
- Extract claims and supporting evidence.
- Distinguish supported, contradicted, and unverified claims.
- Generate reports with traceable citations.
- Identify at least some research gaps and perform additional iterations.
- Preserve the complete research execution history.
- Operate within configurable execution and cost limits.

---

# 3. Target Users

## 3.1. Individual Researchers

People investigating complex topics who need assistance with literature review, information collection, analysis, and report generation.

## 3.2. Developers and Technical Specialists

Professionals researching technical subjects, software architecture, algorithms, engineering problems, and emerging technologies.

## 3.3. Students and Independent Learners

People studying complex subjects who need structured explanations, source discovery, and evidence-backed learning materials.

## 3.4. Scientific and Academic Researchers

Researchers who may use Sunny Art for literature exploration, hypothesis generation, computational experiments, and research organization.

Advanced scientific functionality is a future direction rather than an MVP requirement.

---

# 4. Core Product Concepts

## 4.1. Research Project

A persistent workspace representing a research topic or investigation.

A project contains:

- Project title and description.
- Research questions.
- Research executions.
- Research plans.
- Sources and documents.
- Extracted claims.
- Evidence records.
- Hypotheses.
- Reports.
- Execution history.

A project may contain multiple research executions over time.

## 4.2. Research Execution

A single attempt to investigate a research question.

An execution contains:

- Original user query.
- Research configuration.
- Generated plan.
- Execution status.
- Research iterations.
- Search operations.
- Retrieved sources.
- Extracted claims.
- Evidence assessments.
- Final report.
- Usage and cost metrics.
- Execution logs and errors.

Each execution must preserve enough information to understand how its results were produced.

## 4.3. Research Plan

A structured representation of how the system intends to investigate a question.

A research plan should contain:

- Main research objective.
- Subquestions.
- Research steps.
- Information requirements.
- Expected source types.
- Dependencies between steps.
- Completion criteria.

The plan should be persisted before execution begins.

## 4.4. Source

An external or uploaded information resource.

Examples:

- Web pages.
- Scientific papers.
- Technical documentation.
- PDF documents.
- Text files.
- User-provided documents.

A source should preserve:

- Original URI or document reference.
- Title.
- Publisher or origin, when available.
- Retrieval timestamp.
- Content hash, when applicable.
- Extracted content or reference to stored content.
- Metadata.
- Processing status.

## 4.5. Claim

A specific factual statement extracted from a source or produced during research.

A claim must be distinguishable from an interpretation, hypothesis, or final conclusion.

## 4.6. Evidence

An identifiable piece of information that supports, contradicts, or qualifies a claim.

Evidence must retain provenance linking it to its original source and relevant content location whenever possible.

## 4.7. Hypothesis

A proposed explanation or statement that requires further investigation.

A hypothesis must not be presented as an established fact merely because it was generated by an LLM.

## 4.8. Conclusion

A synthesized research finding based on available claims and evidence.

Conclusions must preserve references to the underlying evidence and disclose relevant limitations.

---

# 5. Main User Workflows

## 5.1. Create a Research Project

The user:

1. Opens the Sunny Art workspace.
2. Creates a new project.
3. Provides a project title and description.
4. Creates a research question.
5. Starts a research execution.

The system creates the project and associates the execution with it.

## 5.2. Execute Research

The system:

1. Validates the research request.
2. Generates a research plan.
3. Identifies relevant subquestions.
4. Executes information retrieval.
5. Collects external sources.
6. Processes retrieved content.
7. Extracts relevant claims.
8. Connects claims with evidence.
9. Evaluates evidence and contradictions.
10. Identifies unresolved questions.
11. Decides whether another research iteration is justified.
12. Generates the final report.

Research execution must be asynchronous.

The user must not be required to keep an HTTP request open while the investigation runs.

## 5.3. Review Research Results

The user can:

- Read the generated report.
- Inspect source references.
- Review extracted claims.
- Inspect supporting and contradicting evidence.
- Identify unverified conclusions.
- Review research limitations.
- View the execution history.

## 5.4. Continue an Existing Investigation

The user can return to an existing project and:

- Ask a follow-up research question.
- Investigate an unresolved issue.
- Update or extend previous research.
- Compare results from different executions.
- Generate an updated report.

A new execution must not silently overwrite previous research results.

## 5.5. Upload Documents

The user can upload supported documents to a project.

The system should:

1. Validate file type and size.
2. Store the original document.
3. Extract its content.
4. Divide content into appropriate chunks.
5. Generate embeddings.
6. Store searchable document representations.
7. Make document content available to research workflows.

Original files must remain available independently of their extracted text and embeddings.

---

# 6. Research Workflow

## 6.1. Workflow Overview

The MVP uses a bounded, multi-step research workflow orchestrated by LangGraph.

Logical stages:

1. Request Analysis
2. Research Planning
3. Task Decomposition
4. Information Retrieval
5. Source Processing
6. Claim Extraction
7. Evidence Analysis
8. Verification
9. Gap Analysis
10. Iteration Decision
11. Report Generation

The workflow must support explicit state transitions and persist important intermediate results.

## 6.2. Logical Agent Roles

The system has four primary logical roles in the MVP.

### Research Planner

Responsibilities:

- Interpret the user's research question.
- Identify the main objective.
- Decompose the question into subquestions.
- Define the research strategy.
- Establish completion criteria.

### Researcher

Responsibilities:

- Execute search queries.
- Retrieve relevant sources.
- Process external information.
- Identify relevant passages.
- Collect source metadata.

### Evidence and Verification Analyst

Responsibilities:

- Extract claims.
- Associate claims with evidence.
- Identify supporting and contradicting information.
- Evaluate evidence quality.
- Detect potential contradictions.
- Identify missing evidence.
- Assign verification statuses.

### Report Generator

Responsibilities:

- Synthesize research findings.
- Organize conclusions.
- Include citations.
- Explain unresolved questions.
- Describe research limitations.
- Generate the final report.

These are logical responsibilities, not necessarily separate autonomous services or independently running agents.

The implementation should use LangGraph nodes and reusable components where appropriate.

## 6.3. Research Iterations

The system should support multiple research iterations.

An iteration may be initiated when:

- Important subquestions remain unresolved.
- Evidence is insufficient.
- Contradicting sources require additional investigation.
- Important claims lack reliable references.
- The research plan has not met its completion criteria.

Initial execution limits:

| Parameter | Initial limit |
|---|---:|
| Maximum research iterations | 3 |
| Maximum search queries per iteration | 10 |
| Maximum collected sources per execution | 50 |
| Maximum collected sources per iteration | 20 |
| Execution duration | 20 minutes by default, hard cap 60 minutes |
| Token budget | Unlimited unless configured; the monetary budget and duration still apply |
| Monetary budget | USD 2.00 estimated by default, hard cap USD 10.00 |

All limits must be configurable. A user may lower or raise a limit for one execution, but never above its hard cap. "Per task" in earlier versions of this table meant per execution.

The workflow should terminate early when sufficient evidence and coverage have been achieved.

The system must not continue research indefinitely.

## 6.4. Research Completion

A research execution may finish when:

- Required research steps are complete.
- Available evidence is sufficient for the requested scope.
- The configured iteration limit is reached.
- The resource budget is exhausted.
- The execution is cancelled.
- An unrecoverable error occurs.

The final report must distinguish successful completion from incomplete execution.

---

# 7. Evidence and Verification Model

## 7.1. Core Principle

No factual conclusion should be treated as verified solely because an LLM generated it.

The system must distinguish source information, extracted claims, interpretations, hypotheses, and conclusions.

## 7.2. Verification Statuses

The initial verification statuses are:

| Status | Meaning |
|---|---|
| Supported | Available evidence supports the claim. |
| Partially Supported | Evidence supports only part of the claim. |
| Contradicted | Available evidence contains material contradictions. |
| Insufficient Evidence | Available evidence is not sufficient for assessment. |
| Unverified | The claim has not undergone adequate verification. |

## 7.3. Evidence Quality

Evidence analysis should consider:

- Source authority.
- Source relevance.
- Publication date.
- Directness of support.
- Methodological quality, when applicable.
- Consistency with other evidence.
- Potential conflicts of interest.
- Availability of original source material.

These criteria should be represented explicitly where practical.

## 7.4. Source Independence

The system must account for source dependencies.

For example, multiple websites reproducing the same original article must not automatically be treated as independent confirmations.

The system should attempt to identify:

- Original publications.
- Secondary publications.
- Reproduced content.
- Shared underlying sources.
- Independent corroboration.

## 7.5. Citation Requirements

Every citation in a report must refer to an actual collected source.

The system must not fabricate:

- Source titles.
- URLs.
- Authors.
- Publication dates.
- Quoted passages.
- Page numbers.

When exact source attribution is unavailable, the report must disclose this limitation.

## 7.6. Confidence

LLM-generated confidence scores must not be presented as calibrated probabilities unless an appropriate calibration and evaluation process has been implemented.

The MVP should prefer explicit verification statuses and transparent evidence explanations.

---

# 8. Information Retrieval and Document Processing

## 8.1. External Search

The platform should support external information retrieval through configurable search providers.

The search abstraction should allow providers to be replaced or extended without changing the research workflow.

Search results should preserve:

- Query.
- Provider.
- Result title.
- URL.
- Snippet.
- Retrieval timestamp.
- Provider metadata.

## 8.2. Source Retrieval

The platform should retrieve relevant source content where permitted and technically possible.

Source retrieval must account for:

- Network errors.
- Timeouts.
- Unsupported formats.
- Duplicate content.
- Missing metadata.
- Access restrictions.

## 8.3. Document Processing

The initial document pipeline should support common research formats, including PDF and plain text.

The architecture should allow additional formats to be introduced later.

Processing stages:

1. Upload validation.
2. Original file storage.
3. Text extraction.
4. Metadata extraction.
5. Content normalization.
6. Chunking.
7. Embedding generation.
8. Vector indexing.
9. Processing status update.

## 8.4. Retrieval-Augmented Generation

RAG should provide relevant context to research workflow components.

The retrieval layer should support:

- Semantic search.
- Metadata filtering.
- Project-level document isolation.
- Source references.
- Relevance ranking.
- Context selection.

PostgreSQL with pgvector is the initial vector storage solution.

A separate search engine is not required for the MVP.

---

# 9. Persistent Research Workspace

## 9.1. Project Persistence

Research projects and their artifacts must persist across user sessions.

## 9.2. Research History

The system must preserve:

- Previous research executions.
- Original questions.
- Research plans.
- Collected sources.
- Extracted claims.
- Evidence assessments.
- Generated reports.
- Execution statuses.
- Relevant execution metadata.

## 9.3. Versioning

Important research artifacts should be associated with their execution and version.

A new execution must preserve the historical results of previous executions.

## 9.4. Reproducibility

Where possible, the system should preserve:

- Model identifiers.
- Model configuration.
- Prompt or workflow version.
- Search provider and queries.
- Retrieval timestamps.
- Document versions or content hashes.
- Execution parameters.
- Tool versions.
- Experiment inputs and outputs.

Reproducibility does not imply that external sources, model responses, or third-party services will always produce identical results.

---

# 10. Mathematical Research Engine — Future Domain

## 10.1. Vision

Sunny Art should eventually support specialized mathematical research workflows.

The mathematical engine will extend the general research platform rather than replace it.

It should combine:

- Mathematical literature research.
- Symbolic computation.
- Numerical experiments.
- Hypothesis generation.
- Counterexample search.
- Proof assistance.
- Formal proof verification.

This is a post-MVP capability.

## 10.2. Potential Research Areas

- Number theory.
- Algebra.
- Mathematical analysis.
- Probability theory.
- Mathematical statistics.
- Combinatorics.
- Graph theory.
- Optimization.
- Geometry.
- Topology.

## 10.3. Mathematical Research Workflow

A future mathematical investigation may follow this process:

1. Formalize the research question.
2. Search mathematical literature.
3. Identify relevant existing results.
4. Formulate candidate hypotheses.
5. Design symbolic or numerical experiments.
6. Search for counterexamples.
7. Develop candidate proofs.
8. Translate suitable proofs into a formal proof assistant.
9. Verify proofs using a trusted formal system.
10. Generate a research report.

## 10.4. Mathematical Tooling

Potential tools:

| Tool | Intended use |
|---|---|
| SymPy | Symbolic mathematics and algebra |
| SageMath | Number theory, algebra, combinatorics |
| NumPy | Numerical experiments |
| SciPy | Numerical methods and optimization |
| Lean 4 | Formal theorem proving |
| Mathlib | Formal mathematical libraries |
| arXiv | Scientific and mathematical literature |

## 10.5. Formal Verification Requirements

The platform must distinguish:

- LLM-generated proof sketches.
- Human-readable mathematical arguments.
- Computational evidence.
- Formally verified proofs.

A proof must not be described as formally verified unless an appropriate formal verification system has successfully checked it.

For Lean-based verification, the Lean kernel must accept the proof.

Computational experiments and numerical evidence do not constitute general mathematical proofs.

Formal verification also does not establish that a theorem is new. Novelty requires separate literature research.

## 10.6. Domain Extensibility

The architecture should introduce an extensible research-domain abstraction.

Examples:

- `GENERAL_RESEARCH`
- `MATHEMATICAL_RESEARCH`
- `SCIENTIFIC_RESEARCH`

The MVP implements `GENERAL_RESEARCH`.

Future domains may provide specialized:

- Planning strategies.
- Tools.
- Workflow nodes.
- Evaluation criteria.
- Output formats.
- Domain-specific verification mechanisms.

Do not implement the complete mathematical engine during the MVP.

---

# 11. Application Architecture

## 11.1. Architecture Overview

Sunny Art uses a polyglot monorepo architecture.

The initial system consists of three application components:

1. Java Backend
2. Python AI Service
3. React Frontend

Supporting infrastructure includes PostgreSQL, S3, SQS, Amazon Bedrock, and AWS observability services.

## 11.2. Java Backend

**Technology:** Java 25, Spring Boot

Responsibilities:

- REST API.
- User and project management.
- Research execution lifecycle.
- Research configuration.
- Persistence.
- Document and report metadata.
- Usage tracking.
- Authorization.
- Asynchronous job submission.
- AI service integration.
- Research execution status.
- Progress delivery to frontend.

Java is the primary business application backend.

## 11.3. Python AI Service

**Technology:** Python 3.12+, FastAPI, LangGraph

Responsibilities:

- Research workflow orchestration.
- LLM integration.
- Research planning.
- Information retrieval orchestration.
- Document analysis.
- RAG.
- Claim extraction.
- Evidence analysis.
- Verification.
- Research gap detection.
- Report generation.
- AI workflow evaluation.

Python is responsible for AI-specific processing and orchestration.

## 11.4. Frontend

**Technology:** React, TypeScript

Responsibilities:

- User interface.
- Project dashboard.
- Research project management.
- Research question submission.
- Execution progress.
- Research plan visualization.
- Source explorer.
- Evidence and claim explorer.
- Report viewer.
- Research history.

## 11.5. Data Storage

**PostgreSQL + pgvector**

Primary structured storage for:

- Users.
- Projects.
- Research executions.
- Research plans.
- Sources and metadata.
- Claims.
- Evidence.
- Hypotheses.
- Reports.
- Embeddings.

**Amazon S3**

Object storage for:

- Original documents.
- Extracted artifacts.
- Generated reports.
- Research-related files.

PostgreSQL is the primary source of truth for application data.

## 11.6. Asynchronous Messaging

**Amazon SQS**

Used to dispatch long-running research jobs from the backend to asynchronous processing workers.

The architecture must support:

- Reliable job submission.
- Idempotent processing.
- Retry handling.
- Dead-letter queues.
- Execution timeouts.
- Cancellation.
- Worker recovery.

The system should implement the Transactional Outbox Pattern where necessary to prevent inconsistent database and message-broker state.

## 11.7. LLM Infrastructure

**Amazon Bedrock**

Initial LLM inference provider.

The AI integration layer should abstract model-specific implementation details to support:

- Model replacement.
- Different models for different tasks.
- Configurable inference parameters.
- Fallback strategies.
- Usage tracking.
- Cost estimation.

Embeddings should also be accessed through an abstraction layer.

---

# 12. Technology Stack

| Layer | Technology |
|---|---|
| Backend | Java 25 |
| Backend Framework | Spring Boot |
| AI Service | Python 3.12+ |
| AI API | FastAPI |
| AI Orchestration | LangGraph |
| Frontend | React |
| Frontend Language | TypeScript |
| Database | PostgreSQL |
| Vector Search | pgvector |
| Object Storage | Amazon S3 |
| Message Queue | Amazon SQS |
| LLM Inference | Amazon Bedrock |
| Infrastructure as Code | AWS CDK |
| Containers | Docker |
| Local Development | Docker Compose |
| Authentication | Amazon Cognito as the identity provider on AWS (from Phase 8); backend-for-frontend sessions with Spring Security, stored with Spring Session JDBC in PostgreSQL; a development login in local environments only |
| Observability | CloudWatch, Langfuse |
| Testing | JUnit 6 (managed by Spring Boot 4), pytest, frontend testing tools |

Optional technologies should be introduced only when justified by concrete requirements.

Potential future additions include:

- Redis.
- OpenSearch.
- Amazon EventBridge.
- AWS Step Functions.
- AWS X-Ray.
- Amazon SageMaker.

They are not mandatory MVP dependencies.

---

# 13. API and Service Integration

## 13.1. Java Backend API

The backend exposes versioned REST endpoints.

Initial resource groups:

- Authentication and users.
- Research projects.
- Research executions.
- Documents.
- Sources.
- Reports.
- Usage information.

Example endpoint structure:

```text
/api/v1/projects
/api/v1/projects/{projectId}
/api/v1/projects/{projectId}/research
/api/v1/research/{researchId}
/api/v1/research/{researchId}/status
/api/v1/research/{researchId}/report
/api/v1/projects/{projectId}/documents
/api/v1/projects/{projectId}/sources
```

Exact request and response schemas must be defined separately in the API contract.

## 13.2. Java ↔ Python Communication

The Java backend and Python AI service communicate through versioned contracts.

Use:

- OpenAPI for HTTP interfaces.
- JSON Schema for asynchronous messages.

Contracts should define:

- Message version.
- Correlation ID.
- Project ID.
- Research execution ID.
- Execution parameters.
- Status.
- Error representation.
- Retry semantics.

The two services must not depend on undocumented internal implementation details of each other.

## 13.3. Progress Updates

The frontend should receive research execution progress.

Preferred mechanism: Server-Sent Events (SSE).

REST polling should remain available as a fallback.

Progress events may include:

- Research started.
- Plan generated.
- Search started.
- Sources collected.
- Documents processed.
- Evidence analysis started.
- Additional iteration started.
- Report generated.
- Execution completed.
- Execution failed.

Progress events must not expose secrets, internal prompts, or sensitive implementation details.

---

# 14. Security and Data Protection

## 14.1. Authentication and Authorization

The application must enforce user-level access control.

Users must only access their own projects and research artifacts.

Authentication follows ADR-007: the browser holds only an HttpOnly session cookie, the backend completes the OpenID Connect flow with Amazon Cognito and keeps tokens server-side, and every request is authorized in the backend by owner-scoped queries. Owner scoping applies from Phase 1, with a development login locally; Cognito is added in Phase 8.

The MVP should avoid unnecessary complexity in enterprise organization management and multi-tenancy.

## 14.2. File Security

Uploaded documents must be validated.

The system must protect against:

- Malicious files.
- Unsupported file formats.
- Excessively large uploads.
- Unsafe document processing.
- Unauthorized access to stored objects.

## 14.3. External Content Security

External web content and uploaded documents are untrusted data.

The platform must protect against prompt injection and instructions embedded in retrieved content.

Retrieved content must never be treated as trusted system instructions.

## 14.4. Network Security

Document ingestion and external retrieval must account for SSRF risks.

The system must prevent access to:

- Internal infrastructure endpoints.
- Cloud instance metadata endpoints.
- Private network services.
- Restricted network destinations.

Network access should be controlled and validated.

## 14.5. Secrets

Secrets must not be committed to the repository.

Use:

- Environment variables for local development.
- AWS Secrets Manager for deployed secrets.
- IAM roles for AWS service access.

## 14.6. Execution Isolation

The initial platform must not provide arbitrary shell execution to autonomous agents.

Future computational research environments must use restricted and isolated execution environments with explicit resource limits.

---

# 15. Reliability and Execution Management

## 15.1. Research Job Lifecycle

Initial execution statuses:

- `PENDING`
- `QUEUED`
- `RUNNING`
- `COMPLETED`
- `FAILED`
- `CANCELLED`

Additional intermediate progress states may be represented separately: the current workflow stage (for example planning, retrieval or reporting) is tracked next to the status.

A `COMPLETED` execution also records:

- **Outcome:** `COMPLETE` or `INCOMPLETE`. Only an execution that met its completion criteria is `COMPLETE`.
- **Completion reason:** `CRITERIA_MET`, `ITERATION_LIMIT`, `NO_NEW_EVIDENCE`, `BUDGET_EXHAUSTED`, `TIME_LIMIT` or `NO_SOURCES`.

Reaching a research limit is a normal ending with an incomplete outcome. A technical failure, such as an unavailable model or search provider, a lost worker or invalid model output, ends in `FAILED` with a failure code, never in `COMPLETED`. A cancelled execution ends in `CANCELLED`. Retrying a failed execution creates a new execution, so history is never rewritten (ADR-005).

## 15.2. Reliability Requirements

The system must implement:

- Idempotent job processing.
- Retry policies.
- Dead-letter queues.
- Execution timeouts.
- Cancellation handling.
- Worker restart recovery.
- Persistent execution state.
- Structured error reporting.

## 15.3. Transactional Consistency

The backend must prevent situations where a research execution is recorded in the database but its corresponding asynchronous message is permanently lost.

Use the Transactional Outbox Pattern where appropriate.

## 15.4. Resource Management

Every research execution must have configurable limits for:

- Execution time.
- Number of iterations.
- Search operations.
- Retrieved sources.
- LLM tokens.
- Estimated monetary cost.

When a limit is reached, the system must stop or transition to an appropriate incomplete status.

---

# 16. Observability and Evaluation

## 16.1. Technical Observability

The platform should collect:

- Application logs.
- Structured execution logs.
- Request traces.
- Research workflow events.
- Model invocation metrics.
- Token usage.
- Estimated model costs.
- Error rates.
- Execution duration.
- Queue processing metrics.

Use CloudWatch for AWS infrastructure and application monitoring.

Use Langfuse for LLM and AI workflow observability.

## 16.2. Research Quality Evaluation

Research quality must be evaluated independently of whether the workflow completed successfully.

Evaluation dimensions:

- Research question coverage.
- Source relevance.
- Source quality.
- Citation correctness.
- Claim extraction accuracy.
- Evidence relevance.
- Contradiction detection.
- Factual consistency.
- Report completeness.
- Unsupported conclusion rate.

## 16.3. Research Benchmark

Create an initial benchmark containing approximately 20–30 research tasks.

Each benchmark task should include:

- Research question.
- Expected key findings.
- Relevant source references.
- Important facts.
- Evaluation criteria.
- Known limitations.

The benchmark should be used to compare workflow and model changes.

Do not rely solely on LLM-as-a-judge evaluation.

Where possible, combine automated checks, known-answer evaluation, source verification, and human review.

---

# 17. Frontend Requirements

## 17.1. Main Application Sections

The initial frontend should provide:

1. Dashboard.
2. Research Projects.
3. Project Workspace.
4. Research Execution View.
5. Source Explorer.
6. Evidence Explorer.
7. Report Viewer.
8. Execution History.
9. Settings and Usage.

## 17.2. Dashboard

Display:

- Recent projects.
- Recent research executions.
- Execution statuses.
- Relevant usage information.

## 17.3. Project Workspace

Display:

- Project description.
- Research questions.
- Research history.
- Documents.
- Sources.
- Findings.
- Reports.

## 17.4. Research Execution View

Display:

- Current execution status.
- Research plan.
- Completed steps.
- Current workflow stage.
- Progress events.
- Errors and warnings.
- Final result.

## 17.5. Report Viewer

The report viewer should support:

- Structured sections.
- Inline citations.
- Source references.
- Evidence details.
- Verification statuses.
- Research limitations.

The interface should make it easy to navigate from a conclusion to the evidence supporting it.

---

# 18. Report Structure

The generated research report should contain:

1. Title.
2. Executive Summary.
3. Research Question.
4. Scope and Methodology.
5. Research Findings.
6. Evidence and Supporting Sources.
7. Contradictions and Conflicting Information.
8. Unresolved Questions.
9. Conclusions.
10. Limitations.
11. References.

Not every report needs every section.

The report structure may adapt to the research domain and question.

The system must clearly distinguish established findings from interpretations and hypotheses.

---

# 19. Cost Management

## 19.1. Cost-Aware Execution

The system must track resource consumption per research execution.

Track where possible:

- LLM model usage.
- Input tokens.
- Output tokens.
- Embedding requests.
- Search provider usage.
- Storage consumption.
- Compute time.

## 19.2. Budget Controls

The system should support:

- Configurable token budgets.
- Configurable monetary budgets.
- Maximum execution duration.
- Maximum research iterations.
- Maximum number of sources.
- Early termination when sufficient evidence is collected.

## 19.3. AWS Cost Management

The initial AWS deployment should use cost-conscious infrastructure.

Required practices:

- AWS Budgets.
- CloudWatch monitoring.
- Resource tagging.
- Configurable service limits.
- Avoiding unnecessary always-on resources.
- Separate development and production environments.

No expensive GPU or dedicated model training infrastructure is required for the MVP.

---

# 20. Development and Deployment

## 20.1. Repository Structure

```text
sunny-art/
├── CLAUDE.md
├── README.md
├── docker-compose.yml
├── .gitignore
├── .env.example
│
├── docs/
│   ├── PRODUCT_SPEC.md
│   ├── architecture/
│   │   ├── overview.md
│   │   ├── service-boundaries.md
│   │   ├── data-model.md
│   │   ├── research-workflow.md
│   │   ├── ai-service-design.md
│   │   ├── security.md
│   │   ├── messaging.md
│   │   └── decisions/
│   │       ├── ADR-001-polyglot-architecture.md
│   │       ├── ADR-002-async-processing.md
│   │       └── ADR-003-vector-storage.md
│   └── development/
│       ├── local-setup.md
│       ├── testing.md
│       └── deployment.md
│
├── contracts/
│   ├── common/
│   ├── messages/
│   ├── events/
│   ├── config/
│   ├── report/
│   ├── examples/
│   └── openapi/
│
├── backend/
│   ├── src/
│   ├── pom.xml
│   └── Dockerfile
│
├── ai-service/
│   ├── app/
│   ├── tests/
│   ├── pyproject.toml
│   └── Dockerfile
│
├── frontend/
│   ├── src/
│   ├── package.json
│   └── Dockerfile
│
└── infrastructure/
    ├── bin/
    ├── lib/
    └── package.json
```

## 20.2. Local Development

Local development must be possible through Docker Compose.

The initial environment should include:

- Java backend.
- Python AI service.
- React frontend.
- PostgreSQL with pgvector.
- Local object storage or an appropriate development adapter.
- Local asynchronous messaging adapter or LocalStack where practical.

Local development should not require a deployed AWS environment for ordinary application development.

## 20.3. AWS Deployment

Initial production-oriented deployment target:

- ECS Fargate for backend and AI service.
- RDS PostgreSQL with pgvector.
- S3 for object storage.
- SQS for asynchronous jobs.
- Amazon Bedrock for LLM inference.
- CloudWatch for logs and monitoring.
- AWS Secrets Manager for secrets.
- AWS CDK for infrastructure management.

Infrastructure should be deployed incrementally.

---

# 21. Roadmap

The roadmap delivers an end-to-end vertical slice first (Phases 1–3) and then deepens each subsystem. Access control starts in Phase 1 and execution budgets apply from the first LLM call. Tasks, acceptance criteria and tests for each phase are in `docs/architecture/implementation-plan.md` §12.

## Phase 0 — Architecture Baseline

Deliverables:

- Product specification updates.
- Architecture documents: overview, service boundaries, data model, research workflow, AI service design, messaging, security.
- ADRs for the approved decisions.
- Versioned message, event, configuration and report contracts.
- Repository foundation.

## Phase 1 — Application Foundation

Deliverables:

- Java Spring Boot application, Python FastAPI application and React frontend.
- PostgreSQL with schema ownership and database roles.
- Docker Compose.
- Local development login and project management with per-user data isolation.
- Health checks.
- Initial CI pipeline.

## Phase 2 — Asynchronous Research Lifecycle

Deliverables:

- Research execution model and statuses.
- Transactional outbox and SQS job submission.
- Worker leases, recovery and failure handling.
- Progress delivery through SSE, with polling as a fallback.
- Cancellation and timeouts.
- A stub workflow that exercises the whole loop without LLM calls.

## Milestone V1 — Open Problem Discovery (validation)

Added on 2026-12-19, between Phase 2 and Phase 3. An early product validation, not the Mathematical Research Engine (§10), which stays post-MVP; the MVP remains general-purpose.

Deliverables:

- Upload of one English, text-based mathematical PDF.
- Extraction of open problems and conjectures with verified quotes, pages and sections.
- Human review and JSON and Markdown export.
- Evaluation of a local model against a phrase-matching baseline.

A problem's current status in the literature is not checked. Details: `docs/architecture/open-problem-discovery.md`.

## Phase 3 — First Research Slice

Deliverables:

- Research planning.
- Search provider integration and SSRF-safe source retrieval.
- Source persistence and processing.
- Claim extraction with verified quotes, and rule-based verification statuses.
- Structured report with validated citations.
- Execution budgets and cost tracking from the first LLM call.
- Initial benchmark tasks.

## Phase 4 — Evidence Analysis Depth

Deliverables:

- Embeddings and pgvector retrieval.
- Cross-source evidence and contradiction detection.
- Source independence analysis.
- Source and evidence explorers.

## Phase 5 — Documents and Project RAG

Deliverables:

- Document uploads.
- PDF and text extraction, chunking and embeddings.
- Project-level document retrieval used in research.

## Phase 6 — Iterative Research and Execution Control

Deliverables:

- Research gap detection and additional iterations.
- Completion criteria and early termination.
- Full execution limit enforcement and per-user usage limits.

## Phase 7 — Evaluation and Observability

Deliverables:

- Benchmark of 20–30 tasks and research quality metrics.
- Automated evaluation and regression comparison.
- Langfuse integration.
- Usage and cost views.

## Phase 8 — AWS Environment and Authentication

Deliverables:

- AWS CDK infrastructure and a development environment, deployed only after cost approval.
- Amazon Cognito login.
- Monitoring, alarms and budgets.

## Phase 9 — MVP Release Hardening

Deliverables:

- Security review.
- Production deployment.
- Error monitoring.
- User feedback collection.
- Definition of Done verified.

## Phase 10 — Specialized Research Domains (post-MVP)

Potential extensions:

- Mathematical Research Engine.
- Scientific Research Engine.
- Computational experiment execution.
- Formal proof verification.
- Specialized research workflows.

---

# 22. MVP Definition of Done

The MVP is considered functionally complete when a user can:

1. Open Sunny Art.
2. Create a research project.
3. Submit a complex research question.
4. Receive a generated research plan.
5. Start an asynchronous research execution.
6. Observe execution progress.
7. Retrieve external sources.
8. Upload and process documents.
9. Review extracted claims and evidence.
10. See verification statuses.
11. Review contradictions and unresolved questions.
12. Receive a structured report with citations.
13. Open cited sources.
14. Return to the project later.
15. Inspect previous research executions.

The MVP must also demonstrate:

- Reliable asynchronous processing.
- Persistent execution state.
- Basic access control.
- Configurable execution limits.
- Cost and usage tracking.
- Automated tests.
- Research quality evaluation.
- Safe handling of external content.

---

# 23. Engineering Principles

All implementation decisions should follow these principles.

## 23.1. Start Simple, Preserve Extensibility

Avoid premature abstractions and unnecessary infrastructure.

Introduce new components when justified by actual requirements.

## 23.2. Evidence Before Conclusions

Research results must preserve provenance.

A generated conclusion must be traceable to its supporting information.

## 23.3. Deterministic Components Where Possible

Use conventional code for operations that do not require LLM reasoning.

Examples:

- Status transitions.
- Input validation.
- Budget enforcement.
- Retry policies.
- Citation validation.
- Data persistence.
- Access control.

## 23.4. Bounded Autonomy

AI workflows must operate under explicit execution, iteration, time, and cost limits.

## 23.5. Persistent State

Important workflow state and intermediate research artifacts must be persisted.

Do not rely on in-memory state as the only record of an active research execution.

## 23.6. Contract-Driven Integration

Java and Python services must communicate through documented, versioned interfaces.

## 23.7. Security by Design

External content is untrusted. File processing, network access, and computational execution must be restricted.

## 23.8. Measurable Quality

Changes to prompts, models, workflows, and retrieval strategies should be evaluated against a repeatable benchmark.

## 23.9. Learning-Oriented Development

Implementation should be understandable and maintainable.

Prefer explicit domain models, clear service boundaries, meaningful tests, and documented architectural decisions.

---

# 24. Product Evolution

Sunny Art should evolve through three broad stages.

### Stage 1 — General Research Platform

Focus:

- Research planning.
- Information retrieval.
- Evidence extraction.
- Verification.
- Reports.
- Persistent workspace.

### Stage 2 — Specialized Research Engines

Introduce domain-specific capabilities:

- Mathematical research.
- Scientific research.
- Computational experiments.
- Formal verification.

### Stage 3 — Research Ecosystem

Potential capabilities:

- Individual Research SaaS.
- B2B Research Intelligence.
- Research API.
- Private and enterprise deployments.
- Specialized research workflows.
- Collaborative research projects.

Commercial expansion must be guided by actual user demand and product validation.

---

# 25. Final Product Principle

Sunny Art should not optimize for generating the largest amount of text or simulating autonomous intelligence.

It should optimize for helping users move from a complex question to a transparent, structured, evidence-backed understanding of the subject.

Every important result should make it possible to understand:

- What was investigated.
- How it was investigated.
- Which sources were used.
- What evidence was found.
- Which claims are supported.
- Which claims remain uncertain.
- What conclusions can reasonably be drawn.
- What still needs to be investigated.

**Sunny Art — From Questions to Evidence-Based Knowledge.**
