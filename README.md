# Sunny Art

**From Questions to Evidence-Based Knowledge.**

Sunny Art is an AI-powered research platform designed to help individuals investigate complex questions, discover relevant information, analyze evidence, and produce structured research reports.

Website: https://sunny-art.studio

**Project Status:** MVP implementation, Phase 2 (asynchronous research lifecycle) implemented and awaiting review. Research runs use a placeholder workflow: nothing is searched or analyzed yet.

---

## 1. Product Vision

The vision of Sunny Art is to build an extensible AI research environment that transforms complex questions into structured, evidence-based knowledge.

Instead of simply generating answers, Sunny Art coordinates a research process:

1. Understand a research question.
2. Develop a research plan.
3. Decompose the problem into smaller tasks.
4. Search external information sources.
5. Process documents and scientific publications.
6. Extract claims and supporting evidence.
7. Analyze contradictions and information gaps.
8. Perform additional research iterations when necessary.
9. Generate structured reports with traceable citations.
10. Preserve research projects and findings for future investigation.

The platform prioritizes transparency, evidence provenance, and research quality.

## 2. Core Capabilities

The initial platform is designed around the following capabilities:

- **Research Planning:** Transform complex questions into structured investigation plans.
- **Autonomous Research:** Execute bounded, multi-step research workflows.
- **Information Retrieval:** Discover and collect relevant external sources.
- **Document Processing:** Upload, extract, index, and search research documents.
- **RAG:** Retrieve relevant information from collected sources and documents.
- **Evidence Analysis:** Extract claims and associate them with supporting or contradicting evidence.
- **Claim Verification:** Evaluate claims against available evidence.
- **Research Reports:** Generate structured reports with citations and limitations.
- **Persistent Workspace:** Preserve projects, executions, sources, and research history.
- **Iterative Investigation:** Identify unresolved questions and perform additional research.

## 3. Target Users

Initial target users:

- Individual researchers.
- Developers and technical specialists.
- Students and independent learners.
- Scientific and academic researchers.

The initial product focuses on individual research workflows.

Enterprise collaboration, advanced billing, and organization management are potential future capabilities.

## 4. Key Differentiators

### Verifiable Research

Research conclusions should be traceable to identifiable sources and evidence.

### Autonomous Investigation

The platform should identify research gaps and initiate additional investigation within configurable limits.

### Evidence-Based Analysis

The system distinguishes supported claims, contradictions, hypotheses, and unresolved questions.

### Reproducible Experiments

Computational experiments should preserve inputs, parameters, outputs, and execution context.

### Persistent Research Workspace

Research projects and their results remain available across sessions.

### Extensible Research Domains

The platform is designed to support specialized research domains without replacing its core infrastructure.

## 5. Research Domains

Sunny Art focuses on mathematics first. It is built on a reusable General Research Engine, so that other domains can follow.

### Mathematical Research — MVP

The initial domain focuses on:

- Document-based mathematical research.
- Mathematical literature exploration.
- Analysis of papers and other mathematical documents.
- Evidence-backed knowledge discovery and reporting.

Areas of interest include:

- Number theory.
- Algebra.
- Mathematical analysis.
- Probability and statistics.
- Combinatorics and graph theory.
- Optimization.

Symbolic and numerical experiments, automated reasoning, and formal proof verification using Lean 4 and Mathlib are future capabilities, to be introduced incrementally based on validated product needs.

### Scientific Research — Future

Potential capabilities:

- Scientific literature analysis.
- Hypothesis generation.
- Experimental data analysis.
- Computational experiments.
- Evidence synthesis.

### Software and Technology Research — Future

Potential capabilities:

- Technical research.
- Information analysis.

Only Mathematical Research is included in the initial MVP scope.

## 6. Technology Stack

| Component | Technology |
|---|---|
| Backend | Java 25 |
| Backend Framework | Spring Boot |
| AI Service | Python 3.12+ |
| AI API | FastAPI |
| AI Orchestration | LangGraph |
| Frontend | React + TypeScript |
| Database | PostgreSQL |
| Vector Search | pgvector |
| Object Storage | Amazon S3 |
| Message Queue | Amazon SQS |
| LLM Inference | Amazon Bedrock |
| Infrastructure as Code | AWS CDK |
| Containers | Docker |
| Local Development | Docker Compose |
| Observability | CloudWatch + Langfuse |

Technology choices may be refined during architecture planning, but changes must be documented and justified.

## 7. High-Level Architecture

Sunny Art follows a polyglot monorepo architecture.

### Java Backend

Responsible for:

- REST API.
- Users and projects.
- Research lifecycle management.
- Persistence.
- Authorization.
- Asynchronous job submission.
- Usage tracking.
- Frontend integration.

### Python AI Service

Responsible for:

- Research workflow orchestration.
- LangGraph execution.
- LLM integration.
- Search orchestration.
- RAG.
- Document analysis.
- Claim extraction.
- Evidence verification.
- Report generation.

### React Frontend

Responsible for:

- Research workspace.
- Project management.
- Research execution monitoring.
- Source and evidence exploration.
- Report presentation.

### Infrastructure

- PostgreSQL is the primary application data store.
- S3 stores original documents and generated artifacts.
- SQS handles asynchronous research jobs.
- Amazon Bedrock provides LLM inference.
- AWS CDK manages cloud infrastructure.

Java owns the business lifecycle. Python owns AI-specific processing.

Long-running research tasks must execute asynchronously.

## 8. Repository Structure

```text
sunny-art/
├── CLAUDE.md
├── README.md
├── docker-compose.yml
├── .env.example
├── docs/
│   ├── PRODUCT_SPEC.md
│   ├── architecture/
│   └── development/
├── contracts/
├── backend/
├── ai-service/
├── frontend/
└── infrastructure/
```

Detailed architecture and implementation documentation belongs in `docs/`.

## 9. Development Status

Current status:

- [x] Product vision defined.
- [x] Initial product specification prepared.
- [x] Technology stack selected.
- [x] High-level architecture established.
- [x] Detailed architecture design (Phase 0; see `docs/architecture/`).
- [x] Domain model and database design, documented (migrations come with the code).
- [x] Public API contract, v1 for users and projects (`contracts/openapi/backend-api.json`, generated from the backend).
- [x] Messaging, event, configuration and report contracts (`contracts/`, v1).
- [x] LangGraph workflow design.
- [ ] AWS infrastructure design (drafted; decision D-14 still open).
- [ ] MVP implementation. Phase 1: three services, database, dev login, projects with per-user isolation, CI workflow. Phase 2: starting, following and cancelling research runs, queue, worker recovery, with a stub workflow; real research starts in Phase 3.

Approved and open decisions are listed in `docs/architecture/decisions-for-approval.md`.

## Quick start

```bash
cp .env.example .env   # then replace every change-me-local-only value
docker compose up --build
```

Open http://localhost:3000 and log in as `alice` or `bob` with your `DEV_USER_PASSWORD`. Details: `docs/development/local-setup.md`; tests: `docs/development/testing.md`.

## 10. MVP Roadmap

The initial implementation should proceed incrementally:

0. Architecture baseline: decisions, documents, contracts.
1. Application foundation: three services, database, project management with per-user isolation, CI.
2. Asynchronous research lifecycle with a stub workflow.
3. First real research slice: plan, sources, claims, verification statuses, cited report, budgets.
4. Evidence analysis depth: embeddings, cross-source evidence, contradictions, source independence.
5. Document uploads and project-level retrieval.
6. Iterative research and execution control.
7. Evaluation and observability.
8. AWS environment and authentication.
9. MVP release hardening.

Phases 1–3 form the end-to-end vertical slice; later phases deepen each subsystem. Details: `docs/architecture/implementation-plan.md` §12.

## 11. Documentation

The main project documentation:

| Document | Purpose |
|---|---|
| `CLAUDE.md` | AI coding assistant instructions |
| `README.md` | Project overview and onboarding |
| `docs/PRODUCT_SPEC.md` | Product requirements and scope |
| `docs/architecture/overview.md` | System architecture |
| `docs/architecture/service-boundaries.md` | Service responsibilities |
| `docs/architecture/data-model.md` | Domain model and database design |
| `docs/architecture/research-workflow.md` | Research workflow |
| `docs/architecture/ai-service-design.md` | AI service design |
| `docs/architecture/security.md` | Security architecture |
| `docs/architecture/messaging.md` | Asynchronous messaging |
| `docs/architecture/implementation-plan.md` | Architecture review, component plans and phased roadmap |
| `docs/architecture/decisions-for-approval.md` | Decisions, their approval status and open questions |
| `docs/architecture/decisions/` | Architecture Decision Records |
| `contracts/` | Versioned message, event, configuration and report schemas |
| `docs/development/` | Development and deployment guides |

## 12. Development Principles

- Position sunny-art.studio as an AI-powered Mathematical Research Workspace.
- Build a reusable General Research Engine as the foundation, while prioritizing mathematical research use cases.
- Keep the MVP focused on document-based mathematical research and evidence-backed knowledge discovery.
- Avoid premature microservices and unnecessary infrastructure.
- Prefer deterministic code over LLM reasoning when appropriate.
- Treat LLM outputs as candidate interpretations, not mathematical truth or proof.
- Keep AI workflows bounded by time, iteration, and cost limits.
- Preserve evidence provenance, exact source quotations, and citation traceability.
- Treat external documents and retrieved content as untrusted input.
- Use versioned contracts between Java and Python.
- Persist important research execution state.
- Introduce mathematical domain concepts only when justified by concrete product capabilities.
- Keep mathematical problem identity separate from individual source mentions.
- Keep author assertions, current literature status, and system review status independent.
- Do not claim that a mathematical problem is open without sufficient supporting evidence.
- Introduce symbolic computation, automated reasoning, and formal verification incrementally, based on validated product needs.
- Document significant architectural decisions.
- Maintain automated tests and measurable research quality.
- Avoid promising autonomous mathematical discovery or proof generation until experimentally demonstrated.

---

**Sunny Art — From Questions to Evidence-Based Knowledge.**
