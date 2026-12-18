# Local Development Setup

**Status:** Skeleton from Phase 0. There is no application code yet, so none of the commands below exist. Each section is filled in by the phase named in it.

The design behind the local environment is in [ADR-011](../architecture/decisions/ADR-011-local-development-environment.md) (still *Proposed*, decision D-13).

## Prerequisites (Phase 1)

To be written once the toolchain is pinned. Expected: Docker with Compose, Java 25, Python (the version the AI service container is pinned to), Node.js, and `uv`.

## Configuration

Copy `.env.example` to `.env` and fill in values. `.env` is git-ignored and must never be committed. Fake AI mode (`AI_MODE=fake`) needs no AWS account and no API keys.

## Starting the stack (Phase 1, extended in Phase 2 and Phase 3)

To be written: `docker compose up`, the services it starts, and how to log in as a seeded dev user.

## Validating the contracts (available now)

Structural checks only (standard library):

```bash
python3 contracts/validate.py
```

Full validation, in a temporary isolated environment:

```bash
uv run --no-project --isolated --python 3.12 --with "jsonschema>=4.18" python contracts/validate.py
```

See [contracts/README.md](../../contracts/README.md) for what the script checks and the one library it needs.

## Live mode (Phase 3)

To be written: how to use Bedrock (`eu-central-1`, EU inference profiles) and the search provider with your own credentials.
