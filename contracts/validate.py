#!/usr/bin/env python3
"""Validate the contracts in this folder.

Checks, in order:
1. Every *.schema.json file parses, declares JSON Schema 2020-12, and has an $id that matches its path.
2. Every $ref resolves to an existing schema and JSON pointer.
3. With the `jsonschema` package installed: every schema is valid against the 2020-12 meta-schema,
   every example in examples/ is valid, every file in examples/invalid/ is rejected, and every
   schema (including each event payload) is exercised by at least one valid example.

Step 3 needs `jsonschema` (4.18 or later). Without it, steps 1 and 2 still run and the script exits
with code 2 so the missing step can't be mistaken for success. Run with the library in a temporary,
isolated environment (nothing is installed globally and no project file or lockfile is touched):

    uv run --no-project --isolated --python 3.12 --with "jsonschema>=4.18" python contracts/validate.py

Exit codes: 0 = all checks passed, 1 = a check failed, 2 = full validation skipped.
"""
from __future__ import annotations

import json
import pathlib
import re
import sys
from typing import Any
from urllib.parse import urldefrag, urljoin

ROOT = pathlib.Path(__file__).resolve().parent
BASE_ID = "https://sunny-art.studio/contracts/"
DRAFT = "https://json-schema.org/draft/2020-12/schema"
EXAMPLE_NAME = re.compile(r"^(?P<schema>[a-z0-9-]+\.v[0-9]+)(\.[a-z0-9-]+)?(\.example)?\.json$")


def load(path: pathlib.Path) -> Any:
    with path.open(encoding="utf-8") as handle:
        return json.load(handle)


def iter_refs(node: Any) -> list[str]:
    refs: list[str] = []
    if isinstance(node, dict):
        for key, value in node.items():
            if key == "$ref" and isinstance(value, str):
                refs.append(value)
            else:
                refs.extend(iter_refs(value))
    elif isinstance(node, list):
        for item in node:
            refs.extend(iter_refs(item))
    return refs


def resolve_pointer(document: Any, pointer: str) -> bool:
    if pointer in ("", "/"):
        return True
    current = document
    for raw in pointer.lstrip("/").split("/"):
        part = raw.replace("~1", "/").replace("~0", "~")
        if isinstance(current, dict) and part in current:
            current = current[part]
        elif isinstance(current, list) and part.isdigit() and int(part) < len(current):
            current = current[int(part)]
        else:
            return False
    return True


def kebab(event_type: str) -> str:
    return event_type.lower().replace("_", "-")


def main() -> int:
    errors: list[str] = []
    schemas: dict[str, Any] = {}  # $id -> schema
    by_name: dict[str, str] = {}  # "processing-event.v1" -> $id

    # 1. Schema files
    for path in sorted(ROOT.rglob("*.schema.json")):
        rel = path.relative_to(ROOT).as_posix()
        try:
            schema = load(path)
        except json.JSONDecodeError as exc:
            errors.append(f"{rel}: invalid JSON ({exc})")
            continue
        if schema.get("$schema") != DRAFT:
            errors.append(f"{rel}: $schema must be {DRAFT}")
        expected_id = BASE_ID + rel
        if schema.get("$id") != expected_id:
            errors.append(f"{rel}: $id must be {expected_id}")
            continue
        name = path.name.removesuffix(".schema.json")
        if name in by_name:
            errors.append(f"{rel}: schema name {name} is not unique")
        by_name[name] = expected_id
        schemas[expected_id] = schema

    # 2. References
    for schema_id, schema in schemas.items():
        for ref in iter_refs(schema):
            url, fragment = urldefrag(urljoin(schema_id, ref))
            target = schemas.get(url)
            if target is None:
                errors.append(f"{schema_id.removeprefix(BASE_ID)}: $ref {ref} points to a missing schema")
            elif not resolve_pointer(target, fragment):
                errors.append(f"{schema_id.removeprefix(BASE_ID)}: $ref {ref} points to a missing location")

    # Examples and the schema each one targets
    examples: list[tuple[pathlib.Path, str, bool]] = []
    for valid, folder in ((True, ROOT / "examples"), (False, ROOT / "examples" / "invalid")):
        for path in sorted(folder.glob("*.json")):
            match = EXAMPLE_NAME.match(path.name)
            if not match or match.group("schema") not in by_name:
                errors.append(f"{path.relative_to(ROOT)}: name does not start with a known schema name")
                continue
            try:
                load(path)
            except json.JSONDecodeError as exc:
                errors.append(f"{path.relative_to(ROOT)}: invalid JSON ({exc})")
                continue
            examples.append((path, by_name[match.group("schema")], valid))

    print(f"Structural checks: {len(schemas)} schemas, {len(examples)} examples, {len(errors)} problems.")
    if errors:
        print("\n".join(f"  FAIL {e}" for e in errors))
        return 1

    # 3. Full validation
    try:
        from jsonschema import Draft202012Validator
        from referencing import Registry, Resource
        from referencing.jsonschema import DRAFT202012
    except ImportError:
        print("Full validation SKIPPED: the 'jsonschema' package (4.18 or later) is not installed.")
        print('Run: uv run --no-project --isolated --python 3.12 --with \"jsonschema>=4.18\" python contracts/validate.py')
        return 2

    for schema_id, schema in schemas.items():
        try:
            Draft202012Validator.check_schema(schema)
        except Exception as exc:  # SchemaError, reported with its message
            errors.append(f"{schema_id.removeprefix(BASE_ID)}: not a valid 2020-12 schema ({getattr(exc, 'message', exc)})")
    if errors:  # examples can't be judged against a broken schema
        print(f"Meta-schema check: {len(errors)} problems.")
        print("\n".join(f"  FAIL {e}" for e in errors))
        return 1
    registry = Registry().with_resources(
        (schema_id, Resource.from_contents(schema, default_specification=DRAFT202012))
        for schema_id, schema in schemas.items()
    )

    covered: set[str] = set()
    for path, schema_id, should_be_valid in examples:
        instance = load(path)
        validator = Draft202012Validator(schemas[schema_id], registry=registry)
        problems = sorted(validator.iter_errors(instance), key=lambda e: list(e.absolute_path))
        rel = path.relative_to(ROOT)
        if should_be_valid and problems:
            first = problems[0]
            errors.append(f"{rel}: expected valid, got: {first.message} at /{'/'.join(map(str, first.absolute_path))}")
        elif not should_be_valid and not problems:
            errors.append(f"{rel}: expected to be rejected, but it is valid")
        if should_be_valid and not problems:
            covered.add(schema_id)
            event_type = instance.get("eventType") if isinstance(instance, dict) else None
            if event_type:
                payload = by_name.get(f"{kebab(event_type)}.v1")
                if payload:
                    covered.add(payload)

    for schema_id in schemas:
        if schema_id.endswith("/common/defs.v1.schema.json"):
            continue  # definitions only, exercised through the other schemas
        if schema_id not in covered:
            errors.append(f"{schema_id.removeprefix(BASE_ID)}: no valid example exercises this schema")

    valid_count = sum(1 for _, _, v in examples if v)
    print(f"Full validation: {valid_count} valid and {len(examples) - valid_count} invalid examples checked, "
          f"{len(errors)} problems.")
    if errors:
        print("\n".join(f"  FAIL {e}" for e in errors))
        return 1
    print("All contract checks passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
