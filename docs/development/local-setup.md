# Local Development Setup

**Status:** Phase 1. The stack runs locally with Docker Compose; sections for later phases are marked as such.

The design behind the local environment is in [ADR-011](../architecture/decisions/ADR-011-local-development-environment.md) (*Accepted*, decision D-13; the SQS emulator arrives with Phase 2, the S3 emulator with Phase 3).

## Prerequisites

| Tool | Version used in Phase 1 | Needed for |
|---|---|---|
| Docker with Compose | Docker 29, Compose 5 (Colima or Docker Desktop) | The local stack, and Testcontainers in tests |
| Java (JDK) | 25 (Temurin) | Backend outside Docker |
| Maven | 3.9 | Backend outside Docker |
| Python | 3.12 (installed by `uv` if missing) | AI service outside Docker |
| uv | 0.12 | AI service and contract checks |
| Node.js | 22 | Frontend outside Docker |

Only Docker is needed to run the stack; the others are for developing and testing a service directly.

## Configuration

Copy `.env.example` to `.env` and replace every `change-me-local-only` value. `.env` is git-ignored and must never be committed. Fake AI mode (`AI_MODE=fake`) needs no AWS account and no API keys.

The database role passwords are applied when the PostgreSQL volume is first created (by `scripts/local/db-init.sh`). To change them later, recreate the volume, which deletes the local data: `docker compose down --volumes`.

## Starting the stack

```bash
docker compose up --build
```

| Service | URL (localhost only) | Notes |
|---|---|---|
| Frontend | http://localhost:3000 | nginx serving the React build; proxies `/api` to the backend |
| Backend | http://localhost:8080 | `/actuator/health/readiness`; OpenAPI at `/v3/api-docs` (local profile only) |
| AI service | http://localhost:8000 | `/health/live`, `/health/ready` (ready once Flyway has applied the schema the service needs) |
| PostgreSQL | localhost:5432 | Database `sunny_art`; roles `sunny_migrator`, `sunny_backend`, `sunny_ai` (ADR-004) |

Open http://localhost:3000 and log in as **`alice`** or **`bob`** with the `DEV_USER_PASSWORD` from your `.env`. Each user sees only their own projects.

Dev login exists only in the backend's `local` profile, and the backend refuses to start if it is combined with the `aws` profile (SEC-03). Sessions are kept in memory locally, so restarting the backend logs you out.

## Running a service outside Docker

Start only the database with `docker compose up postgres`, then export the variables the service needs (from your `.env`):

```bash
cd backend && SPRING_PROFILES_ACTIVE=local SUNNY_DB_MIGRATOR_PASSWORD=… SUNNY_DB_BACKEND_PASSWORD=… DEV_USER_PASSWORD=… mvn spring-boot:run
```

```bash
cd ai-service && SUNNY_DB_AI_PASSWORD=… LOG_FORMAT=console uv run uvicorn app.main:create_app --factory --port 8000
```

```bash
cd frontend && npm install && npm run dev
```

The Vite dev server (http://localhost:5173) proxies `/api` to the backend on port 8080.

## Changing the API

The backend's OpenAPI description is committed as `contracts/openapi/backend-api.json`, and the frontend's types are generated from it. After an intended API change:

```bash
cd backend && mvn verify -Dit.test=OpenApiContractIT -Dopenapi.update=true
```

```bash
cd frontend && npm run generate:api
```

CI fails if either file is out of date.

## Validating the contracts

Structural checks only (standard library):

```bash
python3 contracts/validate.py
```

Full validation, in a temporary isolated environment:

```bash
uv run --no-project --isolated --python 3.12 --with "jsonschema>=4.18" python contracts/validate.py
```

See [contracts/README.md](../../contracts/README.md) for what the script checks.

## Live mode (Phase 3)

To be written: how to use Bedrock (`eu-central-1`, EU inference profiles) and the search provider with your own credentials.
