"""Writes research.processing_event rows (contracts/events/processing-event.v1).

Call only inside a lease-fenced transaction: the lock on the job_run row serializes a
subject's writers, which keeps ``seq`` gap-free and commit-ordered (messaging.md §8.5).
"""

from datetime import UTC, datetime
from typing import Any
from uuid import UUID

from psycopg import AsyncConnection
from psycopg.types.json import Jsonb

_INSERT = """
    INSERT INTO research.processing_event (subject_type, subject_id, project_id, seq, event_type,
        schema_version, payload, audience, dedupe_key, correlation_id)
    SELECT 'EXECUTION', %(subject)s, %(project)s, coalesce(max(seq), 0) + 1, %(type)s,
        1, %(payload)s, %(audience)s, %(dedupe)s, %(correlation)s
    FROM research.processing_event WHERE subject_id = %(subject)s
    ON CONFLICT (dedupe_key) DO NOTHING
"""


def timestamp(value: datetime) -> str:
    """RFC 3339 in UTC ending in Z, as the contracts require."""
    return value.astimezone(UTC).strftime("%Y-%m-%dT%H:%M:%S.%fZ")


def terminal_key(execution_id: UUID) -> str:
    return f"{execution_id}:terminal"


async def write_event(
    conn: AsyncConnection,
    *,
    execution_id: UUID,
    project_id: UUID,
    correlation_id: UUID,
    event_type: str,
    payload: dict[str, Any],
    dedupe_key: str,
    audience: str = "USER",
) -> None:
    """``dedupe_key`` makes re-running a node after a crash a no-op."""
    await conn.execute(
        _INSERT,
        {
            "subject": execution_id,
            "project": project_id,
            "type": event_type,
            "payload": Jsonb(payload),
            "audience": audience,
            "dedupe": dedupe_key,
            "correlation": correlation_id,
        },
    )
