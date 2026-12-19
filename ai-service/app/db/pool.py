"""PostgreSQL connection pool (psycopg 3, async)."""

from psycopg_pool import AsyncConnectionPool

from app.config import Settings


def create_pool(settings: Settings) -> AsyncConnectionPool:
    """Creates a closed pool; open it in the application lifespan.

    The pool is opened without waiting, so the service starts (and reports "not ready")
    while the database is still unavailable.
    """
    return AsyncConnectionPool(
        conninfo=settings.db_conninfo,
        kwargs={
            "password": settings.db_password.get_secret_value(),
            "connect_timeout": max(1, round(settings.db_connect_timeout_s)),
        },
        min_size=settings.db_pool_min_size,
        max_size=settings.db_pool_max_size,
        timeout=settings.db_connect_timeout_s,
        open=False,
        name="sunny-ai",
    )
