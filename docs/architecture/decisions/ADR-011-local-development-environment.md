# ADR-011: Local development environment

- **Status:** **Accepted** (2026-12-19, with the "Checks at approval").
- **Date:** 2026-12-18 (revised in the self-review the same day: LocalStack ruled out)
- **Decision IDs:** D-13
- **Related:** ADR-002, ADR-009, ADR-010

## Context

Local development must work through Docker Compose and must not need a deployed AWS environment (spec §20.2). It should include all three services, PostgreSQL with pgvector, local object storage or an adapter, and local messaging or LocalStack "where practical".

Checked on 2026-12-18: since March 2026 the LocalStack image requires an account and an auth token to start, the free Community edition repository is archived, and its free plan does not include CI usage. That makes it impractical for an account-free, reproducible setup that also runs in CI.

## Problem

1. LLM, embedding and search calls cost money and need credentials. Day-to-day development and CI should need neither.
2. SQS and S3 need local equivalents that are free, need no account, and run the same code paths as production.

## Considered alternatives

| Area | Options |
|---|---|
| AI providers | **Fake mode by default (deterministic fakes plus a fixture site), live mode opt-in** · always live (cost, flakiness) |
| SQS | **ElasticMQ (an SQS-compatible server, open source)** · moto server (also covers SQS, but built mainly for tests) · LocalStack (needs an account and token since March 2026) · a database-backed adapter (diverges from production semantics) |
| S3 | **moto server (S3 API, MIT licence), so the production S3 code runs locally** · a filesystem adapter behind `ObjectStorage` (no container, but a second code path in each service) · LocalStack (as above) · other self-hosted S3-compatible servers (check licensing and image distribution; MinIO changed both in 2025) |

## Decision

- `docker-compose.yml` services: `postgres` (`pgvector/pgvector:pg17` image), `backend`, `ai-service`, `frontend` (nginx serving the React build) from Phase 1; `elasticmq` (SQS) from Phase 2; `moto` (S3) and `fixture-site` (static fixture pages for fake-mode retrieval) from Phase 3.
- **`AI_MODE=fake` by default.** `AI_MODE=live` uses Bedrock through the developer's AWS profile and the real search API key from `.env`.
- **Emulation:** ElasticMQ for SQS, with queues and DLQs declared in its configuration file. moto server for S3, with buckets created at startup. Both services use the real AWS SDK clients with an endpoint override, so no storage or queue adapter has to be written for local use. If moto's S3 fidelity turns out to be a problem, the fallback is a filesystem `ObjectStorage` adapter.
- Database roles are created by `scripts/local/db-init.sh`.
- `.env.example` documents every variable. The real `.env` is git-ignored.
- Every command for building, testing and running is documented in `docs/development/local-setup.md`.

## Checks at approval (2026-12-19)

From primary sources; nothing was run.

- **Image.** `softwaremill/elasticmq-native:1.7.1`, the latest stable release (2.0.0 is a release candidate). Apache-2.0, with `linux/arm64` and `linux/amd64` images. The 1.x configuration keys are camelCase (`defaultVisibilityTimeout`, `deadLettersQueue`, `maxReceiveCount`).
- **Credentials.** The AWS SDKs need credentials even with an endpoint override: Compose sets dummy values for `backend` and `ai-service`, never a real profile. The endpoint override must be impossible to use in the `aws` profile.
- **Persistence.** Off by default, so queued messages are lost when the container restarts. Accepted locally: an affected execution fails on the queue timeout.
- **Not confirmed.** The documentation does not state support for AWS SDK for Java v2 or the SQS JSON protocol. Phase 2 tests this first.

## How it works

With fakes behind the same interfaces as the real providers (`LlmGateway`, `EmbeddingGateway`, `SearchProvider`), the complete workflow, including fetching through the real SSRF-guarded fetcher against a local fixture site, runs offline, deterministically and for free. CI's end-to-end test runs in exactly this mode.

## Consequences and trade-offs

- Fakes can hide integration problems with real providers. Mitigation: gateway tests with recorded responses (Stubber) and the manual and nightly benchmark in live mode.
- Emulators are not AWS. Behavior that matters (long polling, DLQ redrive, S3 errors) is covered by integration tests against the emulators, and verified once on AWS in Phase 8.
- The SSRF guard has to allow the fixture host in test configuration only. Mitigation: an explicit allowlist setting that is impossible to enable in the `aws` profile.

## Revisit when

An emulator's licensing or distribution changes, or the team grows and needs shared development environments.
