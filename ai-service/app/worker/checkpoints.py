"""The LangGraph Postgres checkpointer in the private ``langgraph`` schema (D-04).

Checkpoints exist only to resume a run; they are never the source of truth.
"""

import asyncio
from typing import Any

from langgraph.checkpoint.postgres.aio import AsyncPostgresSaver
from psycopg import AsyncConnection
from psycopg.rows import DictRow, dict_row
from psycopg_pool import AsyncConnectionPool

from app.config import Settings

_SETUP_LOCK = 0x53554E01  # pg advisory lock keys of this service
MAINTENANCE_LOCK = 0x53554E02


def create_checkpoint_pool(settings: Settings) -> AsyncConnectionPool[AsyncConnection[DictRow]]:
    kwargs: dict[str, Any] = {
        "password": settings.db_password.get_secret_value(),
        "autocommit": True,
        "row_factory": dict_row,
        "prepare_threshold": 0,
        "options": "-c search_path=langgraph",
    }
    return AsyncConnectionPool(
        conninfo=settings.db_conninfo,
        kwargs=kwargs,
        min_size=1,
        max_size=settings.worker_concurrency + 2,
        open=False,
        name="sunny-ai-checkpoints",
    )


async def setup_checkpoints(pool: AsyncConnectionPool[AsyncConnection[DictRow]]) -> None:
    """setup() takes no lock of its own. Waiting workers poll rather than block, because
    its CREATE INDEX CONCURRENTLY waits for other statements to finish."""
    async with pool.connection() as conn:
        while True:
            cursor = await conn.execute("SELECT pg_try_advisory_lock(%s) AS locked", (_SETUP_LOCK,))
            row = await cursor.fetchone()
            if row and row["locked"]:
                break
            await asyncio.sleep(0.5)
        try:
            await AsyncPostgresSaver(conn).setup()
        finally:
            await conn.execute("SELECT pg_advisory_unlock(%s)", (_SETUP_LOCK,))


async def purge_checkpoints(pool: AsyncConnectionPool[AsyncConnection[DictRow]], retention_days: int) -> int:
    """Deletes checkpoints of runs that ended long ago or no longer exist. One worker at a time."""
    async with pool.connection() as conn:
        cursor = await conn.execute("SELECT pg_try_advisory_lock(%s) AS locked", (MAINTENANCE_LOCK,))
        row = await cursor.fetchone()
        if not row or not row["locked"]:
            return 0
        try:
            cursor = await conn.execute(
                """SELECT DISTINCT c.thread_id FROM checkpoints c
                   LEFT JOIN app.worker_execution_v e ON e.id::text = c.thread_id
                   WHERE e.id IS NULL OR e.finished_at < now() - make_interval(days => %s)""",
                (retention_days,),
            )
            threads = [r["thread_id"] for r in await cursor.fetchall()]
            saver = AsyncPostgresSaver(conn)
            for thread in threads:
                await saver.adelete_thread(thread)
            return len(threads)
        finally:
            await conn.execute("SELECT pg_advisory_unlock(%s)", (MAINTENANCE_LOCK,))
