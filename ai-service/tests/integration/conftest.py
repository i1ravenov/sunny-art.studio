"""A real PostgreSQL with the same roles and grants as local development.

The roles come from scripts/local/db-init.sh. Flyway is a Java tool, so this fixture
reproduces what it does before V1: it creates the schemas and the history table as
sunny_migrator, then applies the real V1 migration file and records it as applied.
"""

from collections.abc import Iterator
from dataclasses import dataclass
from pathlib import Path

import psycopg
import pytest
from testcontainers.community.postgres import PostgresContainer

REPO = Path(__file__).resolve().parents[3]
DB_INIT = REPO / "scripts" / "local" / "db-init.sh"
MIGRATIONS = REPO / "backend" / "src" / "main" / "resources" / "db" / "migration"

MIGRATOR_PASSWORD = "migrator-test"
BACKEND_PASSWORD = "backend-test"
AI_PASSWORD = "ai-test"

FLYWAY_HISTORY_DDL = """
CREATE TABLE app.flyway_schema_history (
    installed_rank integer PRIMARY KEY,
    version        varchar(50),
    description    varchar(200) NOT NULL,
    type           varchar(20)  NOT NULL,
    script         varchar(1000) NOT NULL,
    checksum       integer,
    installed_by   varchar(100) NOT NULL,
    installed_on   timestamp    NOT NULL DEFAULT now(),
    execution_time integer      NOT NULL,
    success        boolean      NOT NULL
)
"""


@dataclass(frozen=True)
class Database:
    host: str
    port: int
    name: str

    def connect(self, user: str, password: str) -> psycopg.Connection[tuple[object, ...]]:
        return psycopg.connect(
            host=self.host, port=self.port, dbname=self.name, user=user, password=password, autocommit=True
        )


@pytest.fixture(scope="session")
def database() -> Iterator[Database]:
    container = (
        PostgresContainer(
            "pgvector/pgvector:pg17",
            username="sunny_admin",
            password="admin-test",
            dbname="sunny_art",
            driver=None,
        )
        .with_env("SUNNY_DB_MIGRATOR_PASSWORD", MIGRATOR_PASSWORD)
        .with_env("SUNNY_DB_BACKEND_PASSWORD", BACKEND_PASSWORD)
        .with_env("SUNNY_DB_AI_PASSWORD", AI_PASSWORD)
        .with_copy_into_container(DB_INIT.read_bytes(), "/docker-entrypoint-initdb.d/10-db-init.sh", 0o755)
    )
    with container:
        db = Database(container.get_container_host_ip(), int(container.get_exposed_port(5432)), "sunny_art")
        with db.connect("sunny_migrator", MIGRATOR_PASSWORD) as conn:
            conn.execute("CREATE SCHEMA app")
            conn.execute("CREATE SCHEMA research")
            conn.execute(FLYWAY_HISTORY_DDL)
        yield db


def apply_migration(db: Database, version: str) -> None:
    """Applies one migration file as Flyway would; does nothing if it is already applied."""
    script = next(MIGRATIONS.glob(f"V{version}__*.sql"))
    with db.connect("sunny_migrator", MIGRATOR_PASSWORD) as conn:
        applied = conn.execute("SELECT 1 FROM app.flyway_schema_history WHERE version = %s", (version,))
        if applied.fetchone():
            return
        conn.execute(script.read_text())  # trusted migration file from this repository
        conn.execute(
            """INSERT INTO app.flyway_schema_history
               (installed_rank, version, description, type, script, installed_by, execution_time, success)
               VALUES ((SELECT coalesce(max(installed_rank), 0) + 1 FROM app.flyway_schema_history),
                       %s, %s, 'SQL', %s, 'sunny_migrator', 0, true)""",
            (version, script.stem.split("__", 1)[1], script.name),
        )
