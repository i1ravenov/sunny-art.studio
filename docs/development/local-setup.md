# Local Development Setup

**Status:** Phase 2. The stack runs locally with Docker Compose; sections for later phases are marked as such.

The design behind the local environment is in [ADR-011](../architecture/decisions/ADR-011-local-development-environment.md) (*Accepted*, decision D-13; the SQS emulator is ElasticMQ; the S3 emulator arrives with Phase 3).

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
| ElasticMQ (SQS emulator) | localhost:9324 | Queues from `scripts/local/elasticmq.conf`; emptied on restart |
| PostgreSQL | localhost:5432 | Database `sunny_art`; roles `sunny_migrator`, `sunny_backend`, `sunny_ai` (ADR-004) |

Open http://localhost:3000 and log in as **`alice`** or **`bob`** with the `DEV_USER_PASSWORD` from your `.env`. Each user sees only their own projects.

Dev login exists only in the backend's `local` profile, and the backend refuses to start if it is combined with the `aws` profile (SEC-03). Sessions are kept in memory locally, so restarting the backend logs you out.

Research runs use a **placeholder workflow** in Phase 2: timed steps, no model, no search, no report.

Host ports can be moved (`FRONTEND_PORT`, `BACKEND_PORT`, `AI_SERVICE_PORT`, `POSTGRES_PORT`, `ELASTICMQ_PORT`), so a second stack can run next to the first with `docker compose -p <name> up`. To watch recovery quickly, shorten the timings: `LEASE_SECONDS`, `HEARTBEAT_SECONDS`, `SUNNY_WATCHDOG_INTERVAL` (for example `3s`) and `STUB_STEP_SECONDS`.

## Browser tests

With the stack running:

```bash
cd frontend && npx playwright install chromium
```

```bash
cd frontend && set -a && . ../.env && set +a && npm run e2e
```

`E2E_BASE_URL` points the tests at another port.

## Testcontainers with Colima

With Colima, Testcontainers needs the socket path inside the VM, or its cleanup container fails to start:

```bash
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
```

## Running a service outside Docker

Start the database and the queue with `docker compose up postgres elasticmq`, then export the variables the service needs (from your `.env`):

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
