"""Runs one execution under its lease (ai-service-design §6.3)."""

import asyncio
import contextlib
from collections.abc import Awaitable, Callable

import psycopg
import structlog
from langchain_core.runnables import RunnableConfig
from langgraph.checkpoint.base import BaseCheckpointSaver

from app.contracts.messages import ResearchExecutionRequested
from app.db.repositories.jobs import JobRuns, Lease, LeaseLost, Refused
from app.events.writer import terminal_key, write_event
from app.workflows.guard import RunContext, RunEnded, ShuttingDown
from app.workflows.registry import WORKFLOWS

log = structlog.get_logger(__name__)


class Runtime:
    def __init__(
        self,
        jobs: JobRuns,
        checkpointer: BaseCheckpointSaver[str],
        stop: asyncio.Event,
        *,
        step_seconds: float,
        heartbeat_seconds: float,
        hook: Callable[[str], Awaitable[None]] | None = None,
    ) -> None:
        self._jobs = jobs
        self._checkpointer = checkpointer
        self._stop = stop
        self._step_seconds = step_seconds
        self._heartbeat_seconds = heartbeat_seconds
        self._hook = hook

    async def claim(self, message: ResearchExecutionRequested) -> Lease | Refused:
        resumed = await self._checkpointer.aget_tuple(_thread(message.executionId)) is not None
        return await self._jobs.acquire(
            message, workflow_version=WORKFLOWS["GENERAL_RESEARCH"].VERSION, resumed=resumed
        )

    async def run(self, lease: Lease) -> None:
        structlog.contextvars.bind_contextvars(
            execution_id=str(lease.execution_id),
            correlation_id=str(lease.correlation_id),
            job_run_id=str(lease.run_id),
        )
        context = RunContext(self._jobs, lease, self._stop, self._step_seconds)
        if self._hook:
            context.hook = self._hook
        heartbeat = asyncio.create_task(self._heartbeat(lease))
        log.info("run_started", attempt=lease.attempt)
        try:
            workflow = WORKFLOWS[lease.config.domain]
            graph = workflow.build(context, self._checkpointer)
            config = _thread(lease.execution_id)
            resume = await self._checkpointer.aget_tuple(config) is not None
            await graph.ainvoke(None if resume else {"steps": []}, config, durability="sync")
            log.info("run_finished")
        except RunEnded:
            log.info("run_ended_early")
        except ShuttingDown:
            with contextlib.suppress(LeaseLost):
                await self._jobs.close(lease, "RELEASED")
            log.info("run_released")
        except LeaseLost:
            log.warning("run_lease_lost")
        except psycopg.OperationalError as exc:
            # The database is unreachable: let the lease expire and the watchdog recover.
            log.warning("run_database_error", error_type=type(exc).__name__)
        except Exception as exc:
            log.error("run_failed", error_type=type(exc).__name__, exc_info=True)
            await self._fail(lease)
        finally:
            heartbeat.cancel()
            structlog.contextvars.unbind_contextvars("execution_id", "correlation_id", "job_run_id")

    async def _heartbeat(self, lease: Lease) -> None:
        while True:
            await asyncio.sleep(self._heartbeat_seconds)
            try:
                if not await self._jobs.renew(lease):
                    log.warning("lease_not_renewed")  # the next fenced write stops the run
                    return
            except psycopg.Error as exc:
                log.warning("lease_renewal_failed", error_type=type(exc).__name__)

    async def _fail(self, lease: Lease) -> None:
        try:
            async with self._jobs.fenced(lease) as conn:
                await write_event(
                    conn,
                    execution_id=lease.execution_id,
                    project_id=lease.project_id,
                    correlation_id=lease.correlation_id,
                    event_type="EXECUTION_FAILED",
                    payload={
                        "failureCode": "INTERNAL_ERROR",
                        "message": "The research stopped because of an internal error.",
                        "retryable": True,
                        "reportId": None,
                    },
                    dedupe_key=terminal_key(lease.execution_id),
                )
                await self._jobs.finish_in(conn, lease)
        except (LeaseLost, psycopg.Error) as exc:
            log.warning("run_failure_not_recorded", error_type=type(exc).__name__)


def _thread(execution_id: object) -> RunnableConfig:
    return {"configurable": {"thread_id": str(execution_id)}}
