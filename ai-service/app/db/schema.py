"""Schema-version check: the backend owns the migrations (ADR-004 rule 2).

The AI service starts working only after Flyway has applied at least the migration this
code needs. Raise MIN_SCHEMA_VERSION whenever the service starts using a newer migration.
"""

from dataclasses import dataclass

from psycopg import AsyncConnection

MIN_SCHEMA_VERSION: tuple[int, ...] = (2,)

_APPLIED_VERSIONS_SQL = """
    SELECT version FROM app.flyway_schema_history
    WHERE success AND version IS NOT NULL
"""


def parse_version(text: str) -> tuple[int, ...]:
    """Parses a Flyway version such as "3" or "2.1" (separators "." or "_")."""
    return tuple(int(part) for part in text.replace("_", ".").split("."))


def format_version(version: tuple[int, ...]) -> str:
    return ".".join(str(part) for part in version)


@dataclass(frozen=True)
class SchemaStatus:
    current: tuple[int, ...] | None
    required: tuple[int, ...]

    @property
    def ok(self) -> bool:
        return self.current is not None and self.current >= self.required


async def schema_status(
    conn: AsyncConnection, required: tuple[int, ...] = MIN_SCHEMA_VERSION
) -> SchemaStatus:
    cursor = await conn.execute(_APPLIED_VERSIONS_SQL)
    rows = await cursor.fetchall()
    versions = [parse_version(str(row[0])) for row in rows]
    return SchemaStatus(current=max(versions) if versions else None, required=required)
