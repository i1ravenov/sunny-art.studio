# CLAUDE.md — Sunny Art

## 1. Project Identity

**Project Name:** Sunny Art
**Domain:** https://sunny-art.studio
**Product:** AI Research Platform
**Repository:** sunny-art

Sunny Art is an extensible AI-powered research platform designed for autonomous, evidence-based research, hypothesis investigation, computational experiments, and future mathematical and scientific research.

The platform aims to help users move from complex questions to structured, evidence-supported knowledge.

The complete product and technical specification is maintained in:

`docs/PRODUCT_SPEC.md`

Always read and follow this specification before making architectural or implementation decisions.

## 2. Product Vision

Sunny Art is not a conventional AI chatbot.

It is an intelligent research workspace capable of:

- Understanding complex research questions.
- Creating structured research plans.
- Conducting autonomous multi-step investigations.
- Searching and analyzing external sources.
- Extracting claims and supporting evidence.
- Identifying contradictions and information gaps.
- Generating and evaluating hypotheses.
- Running computational experiments.
- Producing structured research reports.
- Preserving research history and knowledge.

The long-term vision includes specialized research domains:

- General Research
- Software and Technology Research
- Mathematical Research
- Scientific Research

## 3. Core Product Principles

1. Evidence over unsupported conclusions.
2. Traceable citations for important factual claims.
3. Reproducible computational experiments.
4. Explicit distinction between facts, hypotheses, and interpretations.
5. Bounded and observable autonomous workflows.
6. Persistent research projects and knowledge.
7. Extensible architecture for specialized research domains.
8. Responsible and transparent use of AI.

## 4. Technology Stack

Follow the technology stack defined in `docs/PRODUCT_SPEC.md`.

Primary technologies:

- Java 25 + Spring Boot — backend.
- Python 3.12+ + FastAPI — AI service.
- LangGraph — AI workflow orchestration.
- React + TypeScript — frontend.
- PostgreSQL + pgvector — persistence and vector retrieval.
- Amazon Bedrock — LLM inference.
- AWS CDK — infrastructure as code.
- Docker Compose — local development.

Do not introduce alternative technologies without documenting the reasoning and obtaining approval.

Verify compatibility between framework versions before adding dependencies.

## 5. Architecture Principles

- Keep Java business logic separate from Python AI orchestration.
- Use explicit, versioned service contracts.
- Prefer asynchronous processing for long-running research tasks.
- Keep the initial deployment simple.
- Avoid premature microservice decomposition.
- Use PostgreSQL as the primary source of truth.
- Treat external content and LLM outputs as untrusted.
- Preserve evidence provenance and research history.
- Make workflow execution bounded, observable, and reproducible.
- Keep infrastructure independent from application business logic.

## 6. Repository Structure

The repository consists of:

- `backend/` — Java Spring Boot application.
- `ai-service/` — Python AI orchestration and research workflows.
- `frontend/` — React application.
- `infrastructure/` — AWS CDK infrastructure.
- `docs/` — product, architecture, and development documentation.

Keep service responsibilities clearly separated.

## 7. Development Workflow

Before implementing any feature:

1. Read the relevant specification and architecture documents.
2. Inspect the existing code and conventions.
3. Identify affected components.
4. Propose an implementation plan.
5. Identify risks and dependencies.

For each implementation task:

1. Explain the objective.
2. Identify files to create or modify.
3. Implement only the agreed scope.
4. Write or update tests.
5. Execute relevant tests.
6. Review the implementation.
7. Update documentation.

Do not implement multiple unrelated features in one task.

Do not silently change architectural decisions.

## 8. Architecture Decision Records

Document significant architectural decisions in:

`docs/architecture/decisions/`

Each ADR should include:

- Context
- Problem
- Considered alternatives
- Decision
- Consequences and trade-offs

When an existing decision becomes invalid, propose a new ADR rather than silently replacing it.

## 9. Code Quality

### Java

- Follow established Java conventions.
- Use constructor injection.
- Prefer immutable objects where appropriate.
- Keep controllers thin.
- Separate application, domain, and infrastructure concerns where justified.
- Use meaningful domain types.
- Avoid unnecessary abstractions.

### Python

- Use type hints.
- Validate external data with Pydantic.
- Keep workflow nodes focused.
- Separate LLM calls from deterministic business logic.
- Use structured outputs.
- Handle timeouts, retries, and provider failures explicitly.

### TypeScript

- Use strict TypeScript settings.
- Keep components focused.
- Separate API communication from UI components.
- Handle loading, error, and empty states.
- Avoid unnecessary frontend abstractions.

## 10. Testing Requirements

- Every meaningful feature must have tests.
- Never silently ignore failing tests.
- Use mocks for external APIs in deterministic automated tests.
- Use integration tests for service boundaries.
- Test authorization and data isolation.
- Maintain separate AI evaluation tests for non-deterministic LLM behavior.

Do not claim a feature is complete without reporting the tests executed.

## 11. AI Engineering Rules

- Never fabricate sources or citations.
- Never treat an LLM response as verified evidence without validation.
- Distinguish facts, hypotheses, interpretations, and conclusions.
- Validate structured model outputs.
- Track token consumption and estimated costs.
- Limit autonomous iterations and tool execution.
- Treat retrieved documents as untrusted input.
- Never execute arbitrary shell commands from agent-generated content.
- Formal mathematical verification must use the Lean kernel.

## 12. Security

- Never commit credentials, API keys, or secrets.
- Use environment variables for local configuration.
- Use AWS Secrets Manager for deployed secrets.
- Validate and authorize all API requests.
- Enforce user-level data isolation.
- Protect document ingestion against SSRF and malicious content.
- Never trust frontend authorization alone.

## 13. Infrastructure Rules

- Use Docker Compose for local development.
- Use AWS CDK for cloud infrastructure.
- Do not create paid AWS resources without explicit approval.
- Do not deploy or destroy cloud infrastructure without explicit approval.
- Track infrastructure cost implications before proposing new AWS services.

## 14. Documentation

Keep the following documentation synchronized with the implementation:

- `docs/PRODUCT_SPEC.md`
- `docs/architecture/`
- `docs/architecture/decisions/`
- `README.md`
- API specifications

Do not document planned features as implemented features.

## 15. Learning-Oriented Development

This project is also intended to serve as a practical engineering and AI learning environment.

For significant technical decisions, explain:

- Why the solution is needed.
- How it works.
- What alternatives exist.
- What trade-offs are involved.
- How it fits into Sunny Art's architecture.

Prefer practical engineering explanations over generic textbook material.

## 16. Initial Instruction

Before writing application code:

1. Read the complete product specification.
2. Inspect the existing repository.
3. Identify ambiguities and architectural risks.
4. Prepare the architecture documents.
5. Create initial ADRs.
6. Present the proposed architecture and implementation roadmap.
7. Wait for explicit approval before implementation.

The first task is architecture design, not code generation.
