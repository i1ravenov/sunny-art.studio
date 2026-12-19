"""SQS consumer. The message only starts the work: it is deleted as soon as the lease is
held (or nothing is left to do). A message that cannot be parsed is never deleted, so it
reaches the dead-letter queue (messaging.md §8.5)."""

import asyncio
from typing import Any

import boto3
import structlog
from botocore.config import Config
from pydantic import ValidationError

from app.config import Settings
from app.contracts.messages import ResearchExecutionRequested
from app.db.repositories.jobs import Refused
from app.worker.runtime import Runtime

log = structlog.get_logger(__name__)


def create_sqs_client(settings: Settings) -> Any:
    options: dict[str, Any] = {}
    if settings.sqs_endpoint:
        # Fixed dummy credentials: real AWS keys on the machine are never read or sent.
        options = {
            "endpoint_url": settings.sqs_endpoint,
            "aws_access_key_id": "local",
            "aws_secret_access_key": "local",
        }
    return boto3.client(
        "sqs",
        region_name=settings.aws_region,
        config=Config(connect_timeout=3, read_timeout=settings.sqs_wait_seconds + 10),
        **options,
    )


class Consumer:
    def __init__(self, sqs: Any, runtime: Runtime, settings: Settings, stop: asyncio.Event) -> None:
        self._sqs = sqs
        self._runtime = runtime
        self._settings = settings
        self._stop = stop
        self._running: set[asyncio.Task[None]] = set()
        self._queue_url: str | None = None

    async def serve(self) -> None:
        """Receives until ``stop`` is set, then waits for the running work to release."""
        stopping = asyncio.create_task(self._stop.wait())
        try:
            while not self._stop.is_set():
                if len(self._running) >= self._settings.worker_concurrency:
                    await asyncio.wait({stopping, *self._running}, return_when=asyncio.FIRST_COMPLETED)
                    continue
                poll = asyncio.create_task(self.poll_once())
                await asyncio.wait({stopping, poll}, return_when=asyncio.FIRST_COMPLETED)
                if not poll.done():
                    poll.cancel()  # a message received late becomes visible again
                elif (error := poll.exception()) is not None:
                    log.warning("queue_poll_failed", error_type=type(error).__name__)
                    self._queue_url = None
                    await asyncio.wait({stopping}, timeout=2)
        finally:
            stopping.cancel()
            await self.drain()

    async def poll_once(self) -> None:
        free = self._settings.worker_concurrency - len(self._running)
        if self._queue_url is None:
            response = await asyncio.to_thread(
                self._sqs.get_queue_url, QueueName=self._settings.research_queue
            )
            self._queue_url = response["QueueUrl"]
        response = await asyncio.to_thread(
            self._sqs.receive_message,
            QueueUrl=self._queue_url,
            MaxNumberOfMessages=min(free, 10),
            WaitTimeSeconds=self._settings.sqs_wait_seconds,
        )
        for message in response.get("Messages", []):
            if not self._stop.is_set():
                await self._handle(message)

    async def drain(self) -> None:
        if self._running:
            await asyncio.wait(self._running, timeout=self._settings.shutdown_timeout_s)

    async def _handle(self, message: dict[str, Any]) -> None:
        try:
            request = ResearchExecutionRequested.model_validate_json(message["Body"])
        except ValidationError:
            log.error("unreadable_message", message_id=message.get("MessageId"))
            return
        claim = await self._runtime.claim(request)
        if isinstance(claim, Refused):
            log.info("message_dropped", execution_id=str(request.executionId), reason=claim.reason)
        else:
            task = asyncio.create_task(self._runtime.run(claim))
            self._running.add(task)
            task.add_done_callback(self._running.discard)
        try:
            await asyncio.to_thread(
                self._sqs.delete_message,
                QueueUrl=self._queue_url,
                ReceiptHandle=message["ReceiptHandle"],
            )
        except Exception as exc:  # a redelivered copy is harmless: it finds the lease
            log.warning("message_delete_failed", error_type=type(exc).__name__)
