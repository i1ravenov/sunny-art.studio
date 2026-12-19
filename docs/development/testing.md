# Testing

**Status:** Phase 1. The test strategy is defined in [implementation-plan.md §10](../architecture/implementation-plan.md#10-testing-and-evaluation-strategy); this guide holds the commands. CI runs all of them on every pull request (`.github/workflows/ci.yml`).

## Backend

```bash
cd backend && mvn test     # unit and web slice tests (*Test), no Docker
```

```bash
cd backend && mvn verify   # plus Testcontainers integration tests (*IT), needs Docker
```

| Suite | What it covers |
|---|---|
| `IdsTest`, `DevAuthGuardTest`, `ProjectControllerWebTest` | UUIDv7 ids; dev login only when enabled and never with `aws` (SEC-03); validation and Problem Details; 401 and 403 from the filter chain |
| `ProjectApiIT` | Project CRUD, ordering, pagination, partial updates |
| `AuthFlowIT`, `BrowserSessionIT` | Form login, provisioning, logout; over real HTTP: CSRF cookie, `X-XSRF-TOKEN` header, `HttpOnly` and `SameSite=Lax` session cookie (SEC-01) |
| `AuthorizationMatrixIT` | Every endpoint: 401 unauthenticated, 404 for another user's project, 403 without CSRF token; fails if an endpoint is added without a row (SEC-02) |
| `DatabaseRolesIT` | Grants per role, and project deletion cascading into `research` without a backend `DELETE` grant (SEC-05, ADR-004 rule 6) |
| `HealthIT`, `OpenApiContractIT` | Public readiness; OpenAPI drift check against `contracts/openapi/backend-api.json` |

## AI service

```bash
cd ai-service && uv run pytest                     # unit and Testcontainers tests
```

```bash
cd ai-service && uv run ruff check . && uv run ruff format --check . && uv run mypy
```

The integration tests start PostgreSQL with the real role script and apply the real Flyway `V1` file, then check readiness and grants as `sunny_ai`.

## Frontend

```bash
cd frontend && npm test && npm run lint && npm run typecheck && npm run build
```

Component tests render the whole app with an in-memory fake backend (MSW) and cover the loading, error and empty states, login and logout, project create, edit and delete, server-side validation errors, and session expiry.

## Testcontainers with Colima

Testcontainers starts a helper container (Ryuk) that needs the Docker socket path *inside* the VM. With Colima, set it for the test run (Docker Desktop and CI need nothing):

```bash
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
```

## Contracts

```bash
uv run --no-project --isolated --python 3.12 --with "jsonschema>=4.18" python contracts/validate.py
```

## To be written

| Suite | Phase |
|---|---|
| Contract tests on both sides of each message | 2 |
| Resilience tests (crash injection, duplicate delivery, lease loss) | 2 |
| End-to-end tests in fake mode (Playwright) | 2 |
| SSRF, upload and prompt-injection suites | 3, 5 |
| AI evaluation benchmark (manual or nightly, real providers) | 3, 7 |

Every task reports the test commands it ran and their results (CLAUDE.md §10).
