"""Starts the worker once the schema is ready, and stops it gracefully."""

import asyncio
import contextlib
import os
import socket
from uuid import uuid4

import structlog
from langgraph.checkpoint.postgres.aio import AsyncPostgresSaver
from psycopg import AsyncConnection
from psycopg.rows import DictRow
from psycopg_pool import AsyncConnectionPool

from app.config import Settings
from app.db.repositories.jobs import JobRuns
from app.db.schema import schema_status
from app.worker.checkpoints import create_checkpoint_pool, purge_checkpoints, setup_checkpoints
from app.worker.consumer import Consumer, create_sqs_client
from app.worker.runtime import Runtime

log = structlog.get_logger(__name__)


async def run_worker(settings: Settings, pool: AsyncConnectionPool, stop: asyncio.Event) -> None:
    """Keeps trying: the database or queue may come up after this service."""
    while not stop.is_set():
        try:
            await _serve(settings, pool, stop)
        except Exception as exc:
            log.warning("worker_not_ready", error_type=type(exc).__name__)
            with contextlib.suppress(TimeoutError):
                await asyncio.wait_for(stop.wait(), 3)


async def _serve(settings: Settings, pool: AsyncConnectionPool, stop: asyncio.Event) -> None:
    async with pool.connection() as conn:
        if not (await schema_status(conn)).ok:
            raise RuntimeError("schema too old")
    checkpoint_pool = create_checkpoint_pool(settings)
    await checkpoint_pool.open()
    try:
        await setup_checkpoints(checkpoint_pool)
        worker_id = f"{socket.gethostname()}-{os.getpid()}-{uuid4().hex[:8]}"
        jobs = JobRuns(pool, worker_id, settings.lease_seconds, settings.max_attempts)
        runtime = Runtime(
            jobs,
            AsyncPostgresSaver(checkpoint_pool),
            stop,
            step_seconds=settings.stub_step_seconds,
            heartbeat_seconds=settings.heartbeat_seconds,
        )
        consumer = Consumer(create_sqs_client(settings), runtime, settings, stop)
        maintenance = asyncio.create_task(_maintain(settings, checkpoint_pool, stop))
        log.info("worker_started", worker_id=worker_id)
        try:
            await consumer.serve()
        finally:
            maintenance.cancel()
    finally:
        await checkpoint_pool.close()


async def _maintain(
    settings: Settings, pool: AsyncConnectionPool[AsyncConnection[DictRow]], stop: asyncio.Event
) -> None:
    while not stop.is_set():
        try:
            removed = await purge_checkpoints(pool, settings.checkpoint_retention_days)
            if removed:
                log.info("checkpoints_purged", runs=removed)
        except Exception as exc:
            log.warning("maintenance_failed", error_type=type(exc).__name__)
        with contextlib.suppress(TimeoutError):
            await asyncio.wait_for(stop.wait(), settings.maintenance_interval_s)
