import pytest

from app.db.schema import SchemaStatus, format_version, parse_version


@pytest.mark.parametrize(
    ("text", "expected"),
    [("1", (1,)), ("12", (12,)), ("2.1", (2, 1)), ("2_1", (2, 1))],
)
def test_parse_version(text: str, expected: tuple[int, ...]) -> None:
    assert parse_version(text) == expected


def test_versions_compare_numerically_not_as_text() -> None:
    assert parse_version("10") > parse_version("9")
    assert parse_version("2.10") > parse_version("2.9")


def test_format_version() -> None:
    assert format_version((2, 1)) == "2.1"


@pytest.mark.parametrize(
    ("current", "required", "ok"),
    [((1,), (1,), True), ((2,), (1,), True), ((1,), (2,), False), (None, (1,), False)],
)
def test_schema_status(current: tuple[int, ...] | None, required: tuple[int, ...], ok: bool) -> None:
    assert SchemaStatus(current=current, required=required).ok is ok
