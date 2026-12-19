"""The worker against a real database: lease, fencing, resume, cancellation and shutdown."""

import asyncio
import json
from collections.abc import Awaitable, Callable, Iterator
from contextlib import asynccontextmanager
from datetime import UTC, datetime
from typing import Any
from uuid import UUID, uuid4

import pytest
from jsonschema import Draft202012Validator
from langgraph.checkpoint.postgres.aio import AsyncPostgresSaver
from psycopg.types.json import Jsonb
from psycopg_pool import AsyncConnectionPool
from pydantic import SecretStr
from referencing import Registry, Resource
from testcontainers.core.container import DockerContainer
from testcontainers.core.waiting_utils import wait_for_logs

from app.config import Settings
from app.contracts.messages import ResearchExecutionRequested
from app.db.pool import create_pool
from app.db.repositories.jobs import JobRuns, Lease, LeaseLost, Refused
from app.worker.checkpoints import create_checkpoint_pool, purge_checkpoints, setup_checkpoints
from app.worker.consumer import Consumer, create_sqs_client
from app.worker.runtime import Runtime
from tests.integration.conftest import (
    AI_PASSWORD,
    MIGRATOR_PASSWORD,
    REPO,
    Database,
    apply_migration,
)

pytestmark = pytest.mark.integration

CONFIG = json.loads((REPO / "contracts" / "examples" / "execution-config.v1.example.json").read_text())
Hook = Callable[[str], Awaitable[None]]


class Crash(BaseException):
    """Stands in for a killed process: nothing gets the chance to clean up."""


@pytest.fixture(scope="module")
def db(database: Database) -> Database:
    apply_migration(database, "1")
    apply_migration(database, "2")
    return database


@pytest.fixture(scope="module")
def queue_url() -> Iterator[str]:
    container = (
        DockerContainer("softwaremill/elasticmq-native:1.7.1")
        .with_exposed_ports(9324)
        .with_copy_into_container(
            (REPO / "scripts" / "local" / "elasticmq.conf").read_bytes(), "/opt/elasticmq.conf", 0o644
        )
    )
    with container:
        wait_for_logs(container, "started", timeout=60)
        yield f"http://{container.get_container_host_ip()}:{container.get_exposed_port(9324)}"


def settings_for(db: Database, **overrides: Any) -> Settings:
    return Settings(
        SUNNY_DB_HOST=db.host,
        SUNNY_DB_PORT=db.port,
        SUNNY_DB_NAME=db.name,
        SUNNY_DB_AI_PASSWORD=SecretStr(AI_PASSWORD),
        **overrides,
    )


def admin(db: Database, sql: str, *params: object) -> list[tuple[Any, ...]]:
    with db.connect("sunny_migrator", MIGRATOR_PASSWORD) as conn:
        cursor = conn.execute(sql, params)
        return cursor.fetchall() if cursor.description else []


def ai(db: Database, sql: str, *params: object) -> list[tuple[Any, ...]]:
    with db.connect("sunny_ai", AI_PASSWORD) as conn:
        cursor = conn.execute(sql, params)
        return cursor.fetchall() if cursor.description else []


def new_execution(db: Database, config: dict[str, Any] = CONFIG) -> ResearchExecutionRequested:
    user, project, question, execution = (uuid4() for _ in range(4))
    admin(
        db,
        "INSERT INTO app.app_user (id, external_subject, display_name) VALUES (%s,%s,'t')",
        user,
        str(user),
    )
    admin(
        db,
        "INSERT INTO app.project (id, owner_id, title, created_at, updated_at) "
        "VALUES (%s,%s,'p',now(),now())",
        project,
        user,
    )
    admin(
        db,
        "INSERT INTO app.research_question (id, project_id, text, created_at) VALUES (%s,%s,'q',now())",
        question,
        project,
    )
    admin(
        db,
        """INSERT INTO app.research_execution (id, project_id, question_id, owner_id, domain, status, config,
               config_schema_version, correlation_id)
           VALUES (%s,%s,%s,%s,'GENERAL_RESEARCH','QUEUED',%s,1,%s)""",
        execution,
        project,
        question,
        user,
        Jsonb(config),
        uuid4(),
    )
    return message(execution, project, user)


def message(execution: UUID, project: UUID, user: UUID) -> ResearchExecutionRequested:
    return ResearchExecutionRequested(
        messageId=uuid4(),
        messageType="research.execution.requested",
        messageVersion=1,
        correlationId=uuid4(),
        occurredAt=datetime(2026, 1, 1, tzinfo=UTC),
        projectId=project,
        ownerId=user,
        executionId=execution,
        dispatchNo=1,
    )


class Worker:
    def __init__(self, pool: AsyncConnectionPool, saver: AsyncPostgresSaver, hook: Hook | None = None):
        self.stop = asyncio.Event()
        self.jobs = JobRuns(pool, f"w-{uuid4()}", lease_seconds=180, max_attempts=4)
        self.visited: list[str] = []

        async def record(point: str) -> None:
            self.visited.append(point.removeprefix("before:"))
            if hook:
                await hook(point)

        self.runtime = Runtime(
            self.jobs, saver, self.stop, step_seconds=0.01, heartbeat_seconds=30, hook=record
        )

    async def lease(self, request: ResearchExecutionRequested) -> Lease:
        claim = await self.runtime.claim(request)
        assert isinstance(claim, Lease), claim
        return claim

    async def handle(self, request: ResearchExecutionRequested) -> None:
        await self.runtime.run(await self.lease(request))


@asynccontextmanager
async def resources(db: Database) -> Any:
    settings = settings_for(db)
    pool, checkpoints = create_pool(settings), create_checkpoint_pool(settings)
    await pool.open()
    await checkpoints.open()
    try:
        await setup_checkpoints(checkpoints)
        yield pool, AsyncPostgresSaver(checkpoints), checkpoints
    finally:
        await checkpoints.close()
        await pool.close()


def events(db: Database, execution: UUID) -> list[tuple[int, str, dict[str, Any]]]:
    return ai(
        db,
        "SELECT seq, event_type, payload FROM research.processing_event WHERE subject_id=%s ORDER BY seq",
        execution,
    )


def types(db: Database, execution: UUID) -> list[str]:
    return [row[1] for row in events(db, execution)]


def runs(db: Database, execution: UUID) -> list[tuple[int, str | None]]:
    return ai(
        db, "SELECT attempt, end_state FROM research.job_run WHERE subject_id=%s ORDER BY attempt", execution
    )


def expire_lease(db: Database, execution: UUID) -> None:
    ai(
        db,
        "UPDATE research.job_run SET lease_expires_at = now() - interval '1 second' "
        "WHERE subject_id = %s AND ended_at IS NULL",
        execution,
    )


def assert_events_match_the_contract(db: Database, execution: UUID) -> None:
    contracts = REPO / "contracts"
    registry = Registry().with_resources(
        (schema["$id"], Resource.from_contents(schema))
        for schema in (json.loads(p.read_text()) for p in contracts.rglob("*.schema.json"))
    )
    envelope = json.loads((contracts / "events" / "processing-event.v1.schema.json").read_text())
    rows = ai(
        db,
        """SELECT event_type, schema_version, subject_type, subject_id, project_id, seq, audience,
                  created_at, correlation_id, payload, dedupe_key
           FROM research.processing_event WHERE subject_id = %s ORDER BY seq""",
        execution,
    )
    for r in rows:
        Draft202012Validator(envelope, registry=registry).validate(
            {
                "eventType": r[0],
                "schemaVersion": r[1],
                "subjectType": r[2],
                "subjectId": str(r[3]),
                "projectId": str(r[4]),
                "seq": r[5],
                "audience": r[6],
                "occurredAt": r[7].strftime("%Y-%m-%dT%H:%M:%SZ"),
                "correlationId": str(r[8]),
                "payload": r[9],
                "dedupeKey": r[10],
            }
        )


def test_runs_to_completion_with_contract_conforming_events(db: Database) -> None:
    request = new_execution(db)

    async def scenario() -> None:
        async with resources(db) as (pool, saver, _):
            worker = Worker(pool, saver)
            await worker.handle(request)
            # a late duplicate of the message does nothing
            assert isinstance(await worker.runtime.claim(request), Refused)

    asyncio.run(scenario())
    recorded = events(db, request.executionId)
    assert [r[0] for r in recorded] == list(range(1, len(recorded) + 1))
    assert types(db, request.executionId) == [
        "EXECUTION_STARTED",
        *["STAGE_CHANGED"] * 4,
        "EXECUTION_COMPLETED",
    ]
    assert recorded[-1][2]["outcome"] == "INCOMPLETE"
    assert runs(db, request.executionId) == [(1, "FINISHED")]
    assert_events_match_the_contract(db, request.executionId)


def test_only_one_of_two_racing_workers_gets_the_lease(db: Database) -> None:
    request = new_execution(db)

    async def scenario() -> list[object]:
        async with resources(db) as (pool, saver, _):
            return await asyncio.gather(*(Worker(pool, saver).runtime.claim(request) for _ in range(2)))

    claims = asyncio.run(scenario())
    assert sorted(type(c).__name__ for c in claims) == ["Lease", "Refused"]
    assert runs(db, request.executionId) == [(1, None)]


def test_a_crashed_run_resumes_from_its_checkpoint_and_completes_once(db: Database) -> None:
    request = new_execution(db)

    async def crash(point: str) -> None:
        if point == "before:report":
            raise Crash

    async def scenario() -> list[str]:
        async with resources(db) as (pool, saver, _):
            with pytest.raises(Crash):
                await Worker(pool, saver, crash).handle(request)
            second = Worker(pool, saver)
            assert isinstance(await second.runtime.claim(request), Refused)  # lease still live
            expire_lease(db, request.executionId)
            await second.handle(request)
            return second.visited

    assert asyncio.run(scenario()) == ["report", "finalize"]  # plan and retrieve are not repeated
    assert runs(db, request.executionId) == [(1, "LOST"), (2, "FINISHED")]
    recorded = events(db, request.executionId)
    assert types(db, request.executionId).count("STAGE_CHANGED") == 4
    assert types(db, request.executionId).count("EXECUTION_COMPLETED") == 1
    started = [r[2] for r in recorded if r[1] == "EXECUTION_STARTED"]
    assert [s["resumedFromCheckpoint"] for s in started] == [False, True]
    assert started[0]["deadlineAt"] == started[1]["deadlineAt"]


def test_a_worker_that_lost_its_lease_can_write_nothing(db: Database) -> None:
    request = new_execution(db)

    async def scenario() -> None:
        async with resources(db) as (pool, saver, _):
            second = Worker(pool, saver)
            taken: list[Lease] = []

            async def take_over(point: str) -> None:
                if point == "before:retrieve":
                    expire_lease(db, request.executionId)
                    taken.append(await second.lease(request))

            first = Worker(pool, saver, take_over)
            stale = await first.lease(request)
            await first.runtime.run(stale)
            assert first.visited == ["plan", "retrieve"]  # stopped at the next guard
            with pytest.raises(LeaseLost):
                async with first.jobs.fenced(stale):
                    pass
            await second.runtime.run(taken[0])
            assert second.visited[0] == "retrieve"  # the stale worker's step left no checkpoint

    asyncio.run(scenario())
    assert runs(db, request.executionId) == [(1, "LOST"), (2, "FINISHED")]
    assert types(db, request.executionId).count("EXECUTION_COMPLETED") == 1


def test_shutdown_releases_the_lease_and_another_worker_resumes(db: Database) -> None:
    request = new_execution(db)

    async def scenario() -> None:
        async with resources(db) as (pool, saver, _):

            async def stop_first(point: str) -> None:
                if point == "before:retrieve":
                    first.stop.set()

            first = Worker(pool, saver, stop_first)
            await first.handle(request)
            assert runs(db, request.executionId) == [(1, "RELEASED")]
            await Worker(pool, saver).handle(request)

    asyncio.run(scenario())
    assert runs(db, request.executionId) == [(1, "RELEASED"), (2, "FINISHED")]


def test_cancellation_stops_at_the_next_node(db: Database) -> None:
    request = new_execution(db)

    async def cancel(point: str) -> None:
        if point == "before:plan":
            admin(
                db,
                "UPDATE app.research_execution SET cancel_requested_at = now() WHERE id = %s",
                request.executionId,
            )

    async def scenario() -> list[str]:
        async with resources(db) as (pool, saver, _):
            worker = Worker(pool, saver, cancel)
            await worker.handle(request)
            return worker.visited

    assert asyncio.run(scenario()) == ["plan"]
    assert types(db, request.executionId)[-1] == "EXECUTION_CANCELLED"
    assert runs(db, request.executionId) == [(1, "FINISHED")]
    assert_events_match_the_contract(db, request.executionId)


def test_a_passed_deadline_ends_the_run_as_incomplete(db: Database) -> None:
    request = new_execution(db)

    async def scenario() -> None:
        async with resources(db) as (pool, saver, _):
            worker = Worker(pool, saver)
            lease = await worker.lease(request)
            past = Lease(**{**lease.__dict__, "deadline_at": lease.deadline_at.replace(year=2000)})
            await worker.runtime.run(past)

    asyncio.run(scenario())
    assert events(db, request.executionId)[-1][2]["completionReason"] == "TIME_LIMIT"


def test_refuses_when_nothing_is_left_to_do(db: Database) -> None:
    cancelled, exhausted, invalid = new_execution(db), new_execution(db), new_execution(db, {"bad": 1})
    admin(db, "UPDATE app.research_execution SET status = 'CANCELLED' WHERE id = %s", cancelled.executionId)

    async def scenario() -> None:
        async with resources(db) as (pool, saver, _):
            worker = Worker(pool, saver)
            for _ in range(4):
                await worker.lease(exhausted)
                expire_lease(db, exhausted.executionId)
            for request in (cancelled, exhausted, invalid, message(uuid4(), uuid4(), uuid4())):
                assert isinstance(await worker.runtime.claim(request), Refused)

    asyncio.run(scenario())
    assert runs(db, exhausted.executionId) == [(n, "LOST") for n in range(1, 5)]
    assert events(db, invalid.executionId)[-1][2]["failureCode"] == "INVALID_MESSAGE"
    assert runs(db, cancelled.executionId) == []


def test_consumer_deletes_handled_messages_and_dead_letters_unreadable_ones(
    db: Database, queue_url: str
) -> None:
    request = new_execution(db)
    name = f"jobs-{uuid4().hex[:8]}"
    settings = settings_for(db, SUNNY_SQS_ENDPOINT=queue_url, SUNNY_RESEARCH_QUEUE=name, sqs_wait_seconds=1)
    sqs = create_sqs_client(settings)
    dead = sqs.create_queue(QueueName=f"{name}-dlq")["QueueUrl"]
    arn = sqs.get_queue_attributes(QueueUrl=dead, AttributeNames=["QueueArn"])["Attributes"]["QueueArn"]
    url = sqs.create_queue(
        QueueName=name,
        Attributes={
            "VisibilityTimeout": "1",
            "RedrivePolicy": json.dumps({"deadLetterTargetArn": arn, "maxReceiveCount": "2"}),
        },
    )["QueueUrl"]
    sqs.send_message(QueueUrl=url, MessageBody=request.model_dump_json())
    sqs.send_message(QueueUrl=url, MessageBody="not a message")

    async def scenario() -> None:
        async with resources(db) as (pool, saver, _):
            consumer = Consumer(sqs, Worker(pool, saver).runtime, settings, asyncio.Event())
            for _ in range(4):
                await consumer.poll_once()
                await asyncio.sleep(1.1)
            await consumer.drain()

    asyncio.run(scenario())
    assert runs(db, request.executionId) == [(1, "FINISHED")]
    poisoned = sqs.receive_message(QueueUrl=dead, WaitTimeSeconds=2)["Messages"]
    assert [m["Body"] for m in poisoned] == ["not a message"]
    assert not sqs.receive_message(QueueUrl=url, WaitTimeSeconds=1).get("Messages")


def test_concurrent_setup_and_purge_of_old_checkpoints(db: Database) -> None:
    request = new_execution(db)

    async def scenario() -> tuple[int, int]:
        async with resources(db) as (pool, saver, checkpoints):
            await checkpoints_reset(db)
            await asyncio.wait_for(
                asyncio.gather(setup_checkpoints(checkpoints), setup_checkpoints(checkpoints)), 30
            )
            await Worker(pool, saver).handle(request)
            kept = await purge_checkpoints(checkpoints, 7)
            admin(
                db,
                "UPDATE app.research_execution SET finished_at = now() - interval '8 days' WHERE id = %s",
                request.executionId,
            )
            return kept, await purge_checkpoints(checkpoints, 7)

    kept, purged = asyncio.run(scenario())
    assert kept >= 0 and purged >= 1
    assert not ai(db, "SELECT 1 FROM langgraph.checkpoints WHERE thread_id = %s", str(request.executionId))


async def checkpoints_reset(db: Database) -> None:
    """Drops the library's tables so that both setup() calls start from nothing."""
    for (table,) in ai(db, "SELECT tablename FROM pg_tables WHERE schemaname = 'langgraph'"):
        ai(db, f'DROP TABLE langgraph."{table}" CASCADE')
