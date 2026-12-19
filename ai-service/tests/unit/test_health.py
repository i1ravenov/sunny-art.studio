"""Health endpoints without a database: liveness works, readiness reports 503."""

from fastapi.testclient import TestClient
from pydantic import SecretStr

from app.config import Settings
from app.main import create_app


def unreachable_db_settings() -> Settings:
    # Port 1 on localhost refuses connections immediately.
    return Settings(
        SUNNY_DB_HOST="127.0.0.1",
        SUNNY_DB_PORT=1,
        SUNNY_DB_AI_PASSWORD=SecretStr("unused"),
        SUNNY_DB_CONNECT_TIMEOUT_S=1.0,
        SUNNY_DB_POOL_MIN_SIZE=0,
    )


def test_live_does_not_need_the_database() -> None:
    with TestClient(create_app(unreachable_db_settings())) as client:
        response = client.get("/health/live")
    assert response.status_code == 200
    assert response.json() == {"status": "alive"}


def test_ready_is_503_when_the_database_is_unreachable() -> None:
    with TestClient(create_app(unreachable_db_settings())) as client:
        response = client.get("/health/ready")
    assert response.status_code == 503
    assert response.json() == {"status": "not_ready", "reason": "database_unavailable"}


def test_no_api_docs_are_exposed() -> None:
    with TestClient(create_app(unreachable_db_settings())) as client:
        assert client.get("/docs").status_code == 404
        assert client.get("/openapi.json").status_code == 404


def test_password_is_not_in_the_connection_string() -> None:
    settings = unreachable_db_settings()
    assert "unused" not in settings.db_conninfo
    assert "unused" not in repr(settings)
