"""What every node does before it works (ai-service-design §6.6): lease, cancellation,
shutdown and deadline. Also the only way a node writes events or ends a run."""

import asyncio
from collections.abc import Awaitable, Callable
from typing import Any
from uuid import NAMESPACE_URL, UUID, uuid5

from psycopg import AsyncConnection

from app.db.repositories.jobs import TERMINAL, JobRuns, Lease, LeaseLost, read_execution
from app.events.writer import terminal_key, write_event

ZERO_TOTALS = {
    "inputTokens": 0,
    "outputTokens": 0,
    "estimatedCostUsd": 0,
    "searchCalls": 0,
    "sourcesCollected": 0,
}


class RunEnded(Exception):
    """The run is over and closed: nothing more to do."""


class ShuttingDown(Exception):
    """The worker is stopping; the run is to be released for another worker."""


async def _no_hook(point: str) -> None:
    return None


class RunContext:
    def __init__(
        self,
        jobs: JobRuns,
        lease: Lease,
        stop: asyncio.Event,
        step_seconds: float,
        hook: Callable[[str], Awaitable[None]] = _no_hook,
    ) -> None:
        self.jobs = jobs
        self.lease = lease
        self.stop = stop
        self.step_seconds = step_seconds
        self.hook = hook  # fault injection in tests only

    async def check(self) -> None:
        """Raises if the node must not start."""
        cancelled = expired = abandoned = False
        async with self.jobs.fenced(self.lease) as conn:
            execution = await read_execution(conn, self.lease.execution_id)
            if execution is None or execution.status in TERMINAL:
                await self.jobs.finish_in(conn, self.lease)
                abandoned = True
            elif execution.cancel_requested_at is not None:
                await self._event(conn, "EXECUTION_CANCELLED", {"reportId": None}, "terminal")
                await self.jobs.finish_in(conn, self.lease)
                cancelled = True
            else:
                cursor = await conn.execute("SELECT now() >= %s", (self.lease.deadline_at,))
                row = await cursor.fetchone()
                if row and row[0]:
                    await self._complete(conn, "TIME_LIMIT")
                    expired = True
        if cancelled or expired or abandoned:
            raise RunEnded
        if self.stop.is_set():
            raise ShuttingDown

    async def work(self) -> None:
        """Stands in for real work; ends early when the worker is stopping."""
        try:
            await asyncio.wait_for(self.stop.wait(), self.step_seconds)
        except TimeoutError:
            return
        raise ShuttingDown

    async def confirm(self) -> None:
        """Call before a node returns: its checkpoint is saved outside the fenced
        transactions, so a worker that lost its lease during the node must not reach it
        (R-07). A lease lost between this check and the save is the remaining window."""
        async with self.jobs.fenced(self.lease):
            pass

    async def stage(self, stage: str) -> None:
        async with self.jobs.fenced(self.lease) as conn:
            await self._event(conn, "STAGE_CHANGED", {"stage": stage, "iterationNo": 1}, f"stage:1:{stage}")

    async def complete(self, reason: str) -> None:
        async with self.jobs.fenced(self.lease) as conn:
            await self._complete(conn, reason)

    async def _complete(self, conn: AsyncConnection, reason: str) -> None:
        # The stub collects nothing, so it never claims COMPLETE. The contract requires a
        # report id; no report is stored until Phase 3, so this one is a placeholder.
        report_id: UUID = uuid5(NAMESPACE_URL, f"stub-report:{self.lease.execution_id}")
        await self._event(
            conn,
            "EXECUTION_COMPLETED",
            {
                "outcome": "INCOMPLETE",
                "completionReason": reason,
                "reportId": str(report_id),
                "reportKind": "NARRATIVE",
                "totals": ZERO_TOTALS,
            },
            "terminal",
        )
        await self.jobs.finish_in(conn, self.lease)

    async def _event(self, conn: AsyncConnection, event_type: str, payload: dict[str, Any], key: str) -> None:
        execution_id = self.lease.execution_id
        await write_event(
            conn,
            execution_id=execution_id,
            project_id=self.lease.project_id,
            correlation_id=self.lease.correlation_id,
            event_type=event_type,
            payload=payload,
            dedupe_key=terminal_key(execution_id) if key == "terminal" else f"{execution_id}:{key}",
        )


__all__ = ["LeaseLost", "RunContext", "RunEnded", "ShuttingDown"]
