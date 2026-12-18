# ADR-001: Polyglot architecture and service boundaries

- **Status:** **Accepted** (2026-12-18), approved as D-03
- **Date:** 2026-12-18
- **Decision IDs:** D-03 (the "no synchronous Java→Python calls" rule)
- **Related:** ADR-002, ADR-004, ADR-008

## Context

The product specification (§11) already fixes three application components: a Java/Spring Boot backend, a Python/FastAPI/LangGraph AI service and a React/TypeScript frontend. It also keeps the initial deployment simple and avoids premature microservices (CLAUDE.md §5). This ADR records that agreed structure and adds the boundary rules the specification leaves implicit.

## Problem

Three deployables in two backend languages can drift into one of two failure modes:

1. **A distributed monolith**: chatty synchronous calls, shared internals, coordinated deploys.
2. **Duplicated domain logic**: both services model and decide the same things.

We need explicit rules that say who owns what and how the services talk.

## Considered alternatives

| Option | Pros | Cons |
|---|---|---|
| A. Java only (Spring AI or LangChain4j for orchestration) | One language and runtime | Weaker AI ecosystem (LangGraph, evaluation tooling, document processing); contradicts the agreed stack |
| B. Python only (FastAPI for everything) | One language; the AI ecosystem is native | Gives up Spring's strengths for transactional business logic; contradicts the agreed stack |
| C. **Java backend + Python AI service + React SPA, asynchronous integration** | Each language where it is strongest; failures of the AI workload are isolated from the API | Two runtimes, contract discipline required |
| D. C plus further splitting (separate ingestion service, report service, …) | Independent scaling | Premature for an MVP built by one developer |

## Decision

Adopt **C** with these rules:

1. The **backend** owns users, projects, the execution lifecycle (the only authority on status), configuration and limits, uploads, usage aggregation and every browser-facing API.
2. The **AI service** owns workflow orchestration, all LLM, embedding and search calls, retrieval, document analysis and every research artifact.
3. The **frontend** talks only to the backend, on the same origin.
4. **There are no synchronous Java→Python calls on the research path.** Work flows through SQS commands; results and progress come back through PostgreSQL (ADR-002). FastAPI exposes only health, readiness and internal diagnostics. A synchronous API will be added, with an OpenAPI contract, only when a concrete need appears.
5. Each language ships one deployable: one Spring Boot application (a modular monolith organized by feature) and one Python image (worker process plus a small HTTP surface).
6. Research domains plug in through a minimal registry (`ResearchDomain → graph factory`). There is no plugin framework until a second domain exists.

## How it works

A synchronous call couples availability: if Python is slow or down, the API is too. Queue-based commands with database-backed results let the backend accept work and report status while the AI service restarts, scales or redeploys independently. The cost is eventual consistency, which a research job lasting minutes tolerates easily.

## Consequences and trade-offs

- Each runtime gets its own builds, tests, Dockerfiles and CI jobs, at the cost of more tooling.
- Contracts become first-class artifacts (ADR-008).
- Latency between the services is not on the user's critical path: the API returns `202` straight away.
- Synchronous AI features such as "preview a plan in two seconds" are out of scope for now.

## Revisit when

A user-facing feature needs a synchronous AI response, or a component's scaling profile diverges enough to justify separating it.
