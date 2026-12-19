"""The Pydantic mirrors accept the shared examples and reject the invalid ones (ADR-008)."""

import json
from pathlib import Path

import pytest
from pydantic import BaseModel, SecretStr, ValidationError

from app.config import Settings
from app.contracts.messages import ExecutionConfig, ResearchExecutionRequested

EXAMPLES = Path(__file__).resolve().parents[3] / "contracts" / "examples"

MODELS: dict[str, type[BaseModel]] = {
    "research-execution-requested.v1": ResearchExecutionRequested,
    "execution-config.v1": ExecutionConfig,
}


@pytest.mark.parametrize("name", MODELS)
def test_accepts_the_shared_example(name: str) -> None:
    MODELS[name].model_validate_json((EXAMPLES / f"{name}.example.json").read_text())


@pytest.mark.parametrize(
    "path",
    [p for p in (EXAMPLES / "invalid").glob("*.json") if p.name.rsplit(".", 2)[0] in MODELS],
    ids=lambda p: p.name,
)
def test_rejects_the_invalid_examples(path: Path) -> None:
    with pytest.raises(ValidationError):
        MODELS[path.name.rsplit(".", 2)[0]].model_validate(json.loads(path.read_text()))


def test_an_emulator_endpoint_is_refused_in_aws() -> None:
    with pytest.raises(ValidationError, match="must not be set"):
        Settings(SUNNY_DB_AI_PASSWORD=SecretStr("x"), SUNNY_ENVIRONMENT="aws", SUNNY_SQS_ENDPOINT="http://x")
