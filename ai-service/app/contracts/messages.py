"""Pydantic mirrors of contracts/*.schema.json for what this service consumes."""

from datetime import datetime
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field


class _Contract(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True)


class ResearchExecutionRequested(_Contract):
    """messages/research-execution-requested.v1: identifiers only."""

    messageId: UUID
    messageType: Literal["research.execution.requested"]
    messageVersion: Literal[1]
    correlationId: UUID
    occurredAt: datetime
    projectId: UUID
    ownerId: UUID
    executionId: UUID
    dispatchNo: int = Field(ge=1)


class Limits(_Contract):
    maxIterations: int = Field(ge=1)
    maxQueriesPerIteration: int = Field(ge=1)
    maxSourcesPerExecution: int = Field(ge=1)
    maxSourcesPerIteration: int = Field(ge=1)
    maxDurationSeconds: int = Field(ge=60)
    maxEstimatedCostUsd: float = Field(ge=0.01)
    maxTotalTokens: int | None = Field(ge=1)


class ReportReserve(_Contract):
    budgetFraction: float = Field(ge=0, le=0.5)
    seconds: int = Field(ge=0)


class ExecutionConfig(_Contract):
    """config/execution-config.v1: the snapshot stored with an execution."""

    configSchemaVersion: Literal[1]
    domain: Literal["GENERAL_RESEARCH"]
    limits: Limits
    reportReserve: ReportReserve
