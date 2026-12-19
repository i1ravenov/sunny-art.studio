"""Readiness against a real database, connecting as sunny_ai with its real grants (ADR-004)."""

import psycopg
import pytest
from fastapi.testclient import TestClient
from pydantic import SecretStr

from app.config import LogFormat, Settings
from app.db import schema
from app.main import create_app
from tests.integration.conftest import AI_PASSWORD, Database, apply_migration

pytestmark = pytest.mark.integration


def settings_for(db: Database) -> Settings:
    return Settings(
        SUNNY_DB_HOST=db.host,
        SUNNY_DB_PORT=db.port,
        SUNNY_DB_NAME=db.name,
        SUNNY_DB_AI_PASSWORD=SecretStr(AI_PASSWORD),
        log_format=LogFormat.CONSOLE,
        worker_enabled=False,
    )


def test_not_ready_before_migrations_then_ready_after_them(database: Database) -> None:
    app = create_app(settings_for(database))
    with TestClient(app) as client:
        before = client.get("/health/ready")
        assert before.status_code == 503
        assert before.json()["reason"] in {"schema_too_old", "database_unavailable"}

        apply_migration(database, "1")
        apply_migration(database, "2")

        after = client.get("/health/ready")
        assert after.status_code == 200
        assert after.json() == {"status": "ready", "schemaVersion": "2", "requiredSchemaVersion": "2"}


def test_not_ready_when_the_code_needs_a_newer_schema(
    database: Database, monkeypatch: pytest.MonkeyPatch
) -> None:
    apply_migration(database, "1")
    monkeypatch.setattr(schema, "MIN_SCHEMA_VERSION", (99,))
    monkeypatch.setattr(schema.schema_status, "__defaults__", ((99,),))
    with TestClient(create_app(settings_for(database))) as client:
        response = client.get("/health/ready")
    assert response.status_code == 503
    assert response.json()["reason"] == "schema_too_old"
    assert response.json()["requiredSchemaVersion"] == "99"


def test_ai_role_cannot_read_app_tables(database: Database) -> None:
    apply_migration(database, "1")
    with (
        database.connect("sunny_ai", AI_PASSWORD) as conn,
        pytest.raises(psycopg.errors.InsufficientPrivilege),
    ):
        conn.execute("SELECT 1 FROM app.project")
