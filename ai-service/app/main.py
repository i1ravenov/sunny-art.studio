"""FastAPI application (health and readiness) with the processing worker beside it.

The AI service never serves browser traffic (service-boundaries §3.2 rule 4); these
endpoints are for the container orchestrator and local checks.
"""

import asyncio
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

import structlog
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from psycopg_pool import AsyncConnectionPool

from app.config import Settings
from app.db.pool import create_pool
from app.db.schema import format_version, schema_status
from app.observability.logging import configure_logging
from app.worker.supervisor import run_worker

log = structlog.get_logger(__name__)


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or Settings()  # type: ignore[call-arg]  # values come from the environment
    configure_logging(settings)

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        pool = create_pool(settings)
        await pool.open(wait=False)
        app.state.pool = pool
        log.info("service_started", ai_mode=settings.ai_mode.value)
        stop = asyncio.Event()
        worker = asyncio.create_task(run_worker(settings, pool, stop)) if settings.worker_enabled else None
        try:
            yield
        finally:
            stop.set()  # running work stops at its next step and releases its lease
            if worker:
                await worker
            await pool.close()
            log.info("service_stopped")

    app = FastAPI(
        title="Sunny Art AI service",
        version="0.1.0",
        lifespan=lifespan,
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
    )

    @app.get("/health/live")
    async def live() -> dict[str, str]:
        """The process is running. Never touches the database."""
        return {"status": "alive"}

    @app.get("/health/ready")
    async def ready(request: Request) -> JSONResponse:
        """Ready when the database answers and the schema has at least the required version."""
        pool: AsyncConnectionPool = request.app.state.pool
        try:
            async with pool.connection(timeout=settings.db_connect_timeout_s) as conn:
                status = await schema_status(conn)
        except Exception as exc:  # any failure means "not ready"; details stay in the log
            log.warning("readiness_database_unavailable", error_type=type(exc).__name__)
            return JSONResponse(
                status_code=503, content={"status": "not_ready", "reason": "database_unavailable"}
            )
        if not status.ok:
            return JSONResponse(
                status_code=503,
                content={
                    "status": "not_ready",
                    "reason": "schema_too_old",
                    "schemaVersion": format_version(status.current) if status.current else None,
                    "requiredSchemaVersion": format_version(status.required),
                },
            )
        assert status.current is not None
        return JSONResponse(
            status_code=200,
            content={
                "status": "ready",
                "schemaVersion": format_version(status.current),
                "requiredSchemaVersion": format_version(status.required),
            },
        )

    return app
