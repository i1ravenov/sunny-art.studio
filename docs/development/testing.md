# Testing

**Status:** Skeleton from Phase 0. The test strategy is defined in [implementation-plan.md §10](../architecture/implementation-plan.md#10-testing-and-evaluation-strategy); this guide will hold the commands once each test suite exists.

## What exists today

- Contract validation: `uv run --no-project --isolated --python 3.12 --with "jsonschema>=4.18" python contracts/validate.py` checks every schema against the 2020-12 meta-schema and every example in `contracts/` (see [contracts/README.md](../../contracts/README.md)).

## To be written

| Suite | Phase |
|---|---|
| Backend unit, slice and Testcontainers integration tests | 1 |
| AI service unit and integration tests | 1 |
| Frontend component tests | 1 |
| Contract tests on both sides of each message | 2 |
| Resilience tests (crash injection, duplicate delivery, lease loss) | 2 |
| End-to-end tests in fake mode | 2 |
| SSRF, upload and prompt-injection suites | 3, 5 |
| AI evaluation benchmark (manual or nightly, real providers) | 3, 7 |

Every task reports the test commands it ran and their results (CLAUDE.md §10).
