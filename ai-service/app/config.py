"""Service settings, read from environment variables (CLAUDE.md §12: no secrets in code)."""

from enum import StrEnum
from functools import cached_property

from pydantic import Field, SecretStr, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class AiMode(StrEnum):
    FAKE = "fake"  # deterministic fakes; no AWS account or keys needed
    LIVE = "live"  # real Bedrock and search provider (from Phase 3)


class LogFormat(StrEnum):
    JSON = "json"
    CONSOLE = "console"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=None, extra="ignore", frozen=True)

    ai_mode: AiMode = AiMode.FAKE

    db_host: str = Field(default="localhost", alias="SUNNY_DB_HOST")
    db_port: int = Field(default=5432, alias="SUNNY_DB_PORT")
    db_name: str = Field(default="sunny_art", alias="SUNNY_DB_NAME")
    db_user: str = Field(default="sunny_ai", alias="SUNNY_DB_AI_USER")
    db_password: SecretStr = Field(alias="SUNNY_DB_AI_PASSWORD")
    db_pool_min_size: int = Field(default=1, ge=0, alias="SUNNY_DB_POOL_MIN_SIZE")
    db_pool_max_size: int = Field(default=5, ge=1, alias="SUNNY_DB_POOL_MAX_SIZE")
    db_connect_timeout_s: float = Field(default=3.0, gt=0, alias="SUNNY_DB_CONNECT_TIMEOUT_S")

    environment: str = Field(default="local", alias="SUNNY_ENVIRONMENT")

    worker_enabled: bool = True
    worker_concurrency: int = Field(default=2, ge=1, le=10)
    sqs_endpoint: str | None = Field(default=None, alias="SUNNY_SQS_ENDPOINT")
    aws_region: str = Field(default="eu-central-1", alias="AWS_REGION")
    research_queue: str = Field(default="research-jobs", alias="SUNNY_RESEARCH_QUEUE")
    sqs_wait_seconds: int = Field(default=10, ge=0, le=20)

    # Lease timings (messaging.md §8.7). Shortened only in tests.
    lease_seconds: float = Field(default=180.0, gt=0)
    heartbeat_seconds: float = Field(default=60.0, gt=0)
    max_attempts: int = Field(default=4, ge=1)
    shutdown_timeout_s: float = Field(default=100.0, gt=0)

    stub_step_seconds: float = Field(default=3.0, ge=0)  # Phase 2 stub workflow only
    checkpoint_retention_days: int = Field(default=7, ge=1)
    maintenance_interval_s: float = Field(default=3600.0, gt=0)

    log_format: LogFormat = LogFormat.JSON
    log_level: str = "INFO"

    @model_validator(mode="after")
    def _no_emulator_in_aws(self) -> "Settings":
        if self.environment == "aws" and self.sqs_endpoint:
            raise ValueError("SUNNY_SQS_ENDPOINT must not be set in the aws environment")
        return self

    @cached_property
    def db_conninfo(self) -> str:
        """libpq connection string; the password is passed separately (see db.pool)."""
        return (
            f"host={self.db_host} port={self.db_port} dbname={self.db_name} "
            f"user={self.db_user} application_name=sunny-ai-service"
        )
