"""The job_run lease: ownership, fencing and attempts (ADR-002, messaging.md §8.5 rule 3).

All lease times use the database clock, so clock skew between workers cannot create two
live leases.
"""

from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from dataclasses import dataclass
from datetime import datetime, timedelta
from uuid import UUID, uuid4

from psycopg import AsyncConnection, errors
from psycopg.rows import dict_row
from psycopg_pool import AsyncConnectionPool
from pydantic import ValidationError

from app.contracts.messages import ExecutionConfig, ResearchExecutionRequested
from app.events.writer import terminal_key, timestamp, write_event

TERMINAL = frozenset({"COMPLETED", "FAILED", "CANCELLED"})


class LeaseLost(Exception):
    """This worker no longer owns the run; it must not write anything more."""


@dataclass(frozen=True)
class Execution:
    id: UUID
    project_id: UUID
    status: str
    cancel_requested_at: datetime | None


@dataclass(frozen=True)
class Lease:
    run_id: UUID
    execution_id: UUID
    project_id: UUID
    correlation_id: UUID
    worker_id: str
    attempt: int
    config: ExecutionConfig
    deadline_at: datetime


@dataclass(frozen=True)
class Refused:
    """Nothing to do for this message; it can be deleted."""

    reason: str


async def read_execution(conn: AsyncConnection, execution_id: UUID) -> Execution | None:
    cursor = await conn.cursor(row_factory=dict_row).execute(
        "SELECT id, project_id, status, cancel_requested_at FROM app.worker_execution_v WHERE id = %s",
        (execution_id,),
    )
    row = await cursor.fetchone()
    return Execution(**row) if row else None


class JobRuns:
    def __init__(self, pool: AsyncConnectionPool, worker_id: str, lease_seconds: float, max_attempts: int):
        self._pool = pool
        self._worker_id = worker_id
        self._lease = timedelta(seconds=lease_seconds)
        self._max_attempts = max_attempts

    async def acquire(
        self, message: ResearchExecutionRequested, *, workflow_version: str, resumed: bool
    ) -> Lease | Refused:
        """Opens the next attempt and writes EXECUTION_STARTED in one transaction."""
        try:
            async with self._pool.connection() as conn, conn.transaction():
                return await self._acquire(conn, message, workflow_version, resumed)
        except errors.UniqueViolation:
            return Refused("another worker took the lease")

    async def _acquire(
        self,
        conn: AsyncConnection,
        message: ResearchExecutionRequested,
        workflow_version: str,
        resumed: bool,
    ) -> Lease | Refused:
        cursor = conn.cursor(row_factory=dict_row)
        await cursor.execute(
            """SELECT project_id, status, config FROM app.worker_execution_v WHERE id = %s""",
            (message.executionId,),
        )
        execution = await cursor.fetchone()
        if execution is None:
            return Refused("unknown execution")
        if execution["status"] in TERMINAL:
            return Refused("execution already ended")

        await cursor.execute(
            """SELECT id, attempt, ended_at, end_state, lease_expires_at > now() AS live
               FROM research.job_run WHERE subject_id = %s AND job_type = 'EXECUTION'
               ORDER BY attempt FOR UPDATE""",
            (message.executionId,),
        )
        runs = await cursor.fetchall()
        await cursor.execute(
            "SELECT 1 FROM research.processing_event WHERE dedupe_key = %s",
            (terminal_key(message.executionId),),
        )
        if await cursor.fetchone() or (runs and runs[-1]["end_state"] == "FINISHED"):
            return Refused("run already finished")
        if runs and runs[-1]["ended_at"] is None:
            if runs[-1]["live"]:
                return Refused("another worker holds the lease")
            await conn.execute(
                "UPDATE research.job_run SET ended_at = now(), end_state = 'LOST' WHERE id = %s",
                (runs[-1]["id"],),
            )
        attempt = runs[-1]["attempt"] + 1 if runs else 1
        if attempt > self._max_attempts:
            return Refused("attempt limit reached")

        run_id = uuid4()
        project_id = execution["project_id"]
        await conn.execute(
            """INSERT INTO research.job_run (id, project_id, subject_type, subject_id, job_type,
                   attempt, worker_id, lease_expires_at)
               VALUES (%s, %s, 'EXECUTION', %s, 'EXECUTION', %s, %s, now() + %s)""",
            (run_id, project_id, message.executionId, attempt, self._worker_id, self._lease),
        )
        try:
            config = ExecutionConfig.model_validate(execution["config"])
        except ValidationError:
            await write_event(
                conn,
                execution_id=message.executionId,
                project_id=project_id,
                correlation_id=message.correlationId,
                event_type="EXECUTION_FAILED",
                payload={
                    "failureCode": "INVALID_MESSAGE",
                    "message": "The research settings are invalid.",
                    "retryable": False,
                    "reportId": None,
                },
                dedupe_key=terminal_key(message.executionId),
            )
            await self._close(conn, run_id, "FINISHED")
            return Refused("invalid configuration")

        # The deadline counts from the first start, so a new attempt does not extend it.
        await cursor.execute(
            "SELECT min(started_at) AS first FROM research.job_run WHERE subject_id = %s",
            (message.executionId,),
        )
        row = await cursor.fetchone()
        assert row is not None
        deadline = row["first"] + timedelta(seconds=config.limits.maxDurationSeconds)
        await write_event(
            conn,
            execution_id=message.executionId,
            project_id=project_id,
            correlation_id=message.correlationId,
            event_type="EXECUTION_STARTED",
            payload={
                "startedAt": timestamp(row["first"]),
                "deadlineAt": timestamp(deadline),
                "workflowVersion": workflow_version,
                "resumedFromCheckpoint": resumed,
            },
            dedupe_key=f"{message.executionId}:started:{attempt}",
        )
        return Lease(
            run_id=run_id,
            execution_id=message.executionId,
            project_id=project_id,
            correlation_id=message.correlationId,
            worker_id=self._worker_id,
            attempt=attempt,
            config=config,
            deadline_at=deadline,
        )

    @asynccontextmanager
    async def fenced(self, lease: Lease) -> AsyncIterator[AsyncConnection]:
        """A transaction that can write only while this worker still holds the lease."""
        async with self._pool.connection() as conn, conn.transaction():
            cursor = await conn.execute(
                """SELECT 1 FROM research.job_run
                   WHERE id = %s AND worker_id = %s AND ended_at IS NULL AND lease_expires_at > now()
                   FOR UPDATE""",
                (lease.run_id, lease.worker_id),
            )
            if await cursor.fetchone() is None:
                raise LeaseLost
            yield conn

    async def renew(self, lease: Lease) -> bool:
        async with self._pool.connection() as conn:
            cursor = await conn.execute(
                """UPDATE research.job_run SET lease_expires_at = now() + %s
                   WHERE id = %s AND worker_id = %s AND ended_at IS NULL AND lease_expires_at > now()""",
                (self._lease, lease.run_id, lease.worker_id),
            )
            return cursor.rowcount == 1

    async def close(self, lease: Lease, end_state: str) -> None:
        async with self.fenced(lease) as conn:
            await self._close(conn, lease.run_id, end_state)

    async def finish_in(self, conn: AsyncConnection, lease: Lease) -> None:
        """Closes the run in the same transaction as its final event."""
        await self._close(conn, lease.run_id, "FINISHED")

    @staticmethod
    async def _close(conn: AsyncConnection, run_id: UUID, end_state: str) -> None:
        await conn.execute(
            "UPDATE research.job_run SET ended_at = now(), end_state = %s WHERE id = %s", (end_state, run_id)
        )
