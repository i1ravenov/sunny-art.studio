-- V2: asynchronous research lifecycle (Phase 2; ADR-002, data-model.md §4.2-4.4).
-- Runs as sunny_migrator. Default privileges from V1 give sunny_backend write access to
-- app.* and read access to research.*, and sunny_ai write access to research.*.

CREATE TABLE app.research_execution (
    id                    uuid          PRIMARY KEY,
    project_id            uuid          NOT NULL REFERENCES app.project (id) ON DELETE CASCADE,
    question_id           uuid          NOT NULL REFERENCES app.research_question (id) ON DELETE CASCADE,
    owner_id              uuid          NOT NULL REFERENCES app.app_user (id),
    domain                text          NOT NULL CHECK (domain IN ('GENERAL_RESEARCH')),
    status                text          NOT NULL CHECK (status IN
                              ('PENDING', 'QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED')),
    current_stage         text          CHECK (current_stage IN
                              ('PLANNING', 'RETRIEVING', 'PROCESSING_SOURCES', 'EXTRACTING_CLAIMS',
                               'ANALYZING_EVIDENCE', 'ANALYZING_GAPS', 'REPORTING', 'FINALIZING')),
    outcome               text          CHECK (outcome IN ('COMPLETE', 'INCOMPLETE')),
    completion_reason     text          CHECK (completion_reason IN
                              ('CRITERIA_MET', 'ITERATION_LIMIT', 'NO_NEW_EVIDENCE', 'BUDGET_EXHAUSTED',
                               'TIME_LIMIT', 'NO_SOURCES')),
    failure_code          text          CHECK (failure_code IN
                              ('PROVIDER_UNAVAILABLE', 'SEARCH_UNAVAILABLE', 'INVALID_MODEL_OUTPUT',
                               'WORKER_LOST', 'TIMEOUT', 'QUEUE_TIMEOUT', 'INVALID_MESSAGE', 'INTERNAL_ERROR')),
    failure_message       varchar(500),
    config                jsonb         NOT NULL,
    config_schema_version integer       NOT NULL,
    workflow_version      text,
    parent_execution_id   uuid          REFERENCES app.research_execution (id) ON DELETE SET NULL,
    correlation_id        uuid          NOT NULL,
    cancel_requested_at   timestamptz,
    dispatch_count        integer       NOT NULL DEFAULT 1,
    -- Watchdog bookkeeping: the attempt it last re-dispatched after, and when.
    redispatched_attempt  integer       NOT NULL DEFAULT 0,
    last_dispatched_at    timestamptz   NOT NULL DEFAULT now(),
    created_at            timestamptz   NOT NULL DEFAULT now(),
    queued_at             timestamptz,
    started_at            timestamptz,
    finished_at           timestamptz,
    deadline_at           timestamptz,
    input_tokens          bigint        NOT NULL DEFAULT 0,
    output_tokens         bigint        NOT NULL DEFAULT 0,
    estimated_cost_usd    numeric(12,6) NOT NULL DEFAULT 0,
    search_calls          integer       NOT NULL DEFAULT 0,
    sources_collected     integer       NOT NULL DEFAULT 0,
    last_event_seq        bigint        NOT NULL DEFAULT 0,
    version               bigint        NOT NULL DEFAULT 0,  -- bumped on every visible change (SSE snapshots)
    CHECK ((status = 'COMPLETED') = (outcome IS NOT NULL AND completion_reason IS NOT NULL)),
    CHECK ((status = 'FAILED') = (failure_code IS NOT NULL))
);
CREATE INDEX research_execution_project_idx ON app.research_execution (project_id, created_at DESC);
CREATE INDEX research_execution_active_idx ON app.research_execution (status, owner_id)
    WHERE status IN ('PENDING', 'QUEUED', 'RUNNING');

CREATE TABLE app.outbox_message (
    id              uuid        PRIMARY KEY,
    aggregate_type  text        NOT NULL,
    aggregate_id    uuid        NOT NULL,
    message_type    text        NOT NULL,
    message_version integer     NOT NULL,
    destination     text        NOT NULL,
    payload         jsonb       NOT NULL,
    correlation_id  uuid        NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    attempts        integer     NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    last_error      text,
    published_at    timestamptz
);
CREATE INDEX outbox_unpublished_idx ON app.outbox_message (next_attempt_at) WHERE published_at IS NULL;

-- The only part of "app" the AI service can read.
CREATE VIEW app.worker_execution_v AS
    SELECT e.id, e.project_id, e.owner_id, e.domain, e.status, q.text AS question_text,
           e.parent_execution_id, e.config, e.cancel_requested_at, e.finished_at
    FROM app.research_execution e
    JOIN app.research_question q ON q.id = e.question_id;
GRANT SELECT ON app.worker_execution_v TO sunny_ai;

-- The lease and fencing token (ADR-002). project_id exists so that project deletion cascades.
CREATE TABLE research.job_run (
    id               uuid        PRIMARY KEY,
    project_id       uuid        NOT NULL REFERENCES app.project (id) ON DELETE CASCADE,
    subject_type     text        NOT NULL CHECK (subject_type IN ('EXECUTION', 'DOCUMENT')),
    subject_id       uuid        NOT NULL,
    job_type         text        NOT NULL CHECK (job_type IN ('EXECUTION', 'INGESTION', 'DELETION')),
    attempt          integer     NOT NULL CHECK (attempt >= 1),
    worker_id        text        NOT NULL,
    lease_expires_at timestamptz NOT NULL,
    started_at       timestamptz NOT NULL DEFAULT now(),
    ended_at         timestamptz,
    end_state        text        CHECK (end_state IN ('FINISHED', 'RELEASED', 'LOST')),
    UNIQUE (subject_id, job_type, attempt),
    CHECK ((ended_at IS NULL) = (end_state IS NULL))
);
CREATE UNIQUE INDEX job_run_one_open_per_subject ON research.job_run (subject_id) WHERE ended_at IS NULL;

CREATE TABLE research.processing_event (
    id             bigserial   PRIMARY KEY,
    subject_type   text        NOT NULL CHECK (subject_type IN ('EXECUTION', 'DOCUMENT')),
    subject_id     uuid        NOT NULL,
    project_id     uuid        NOT NULL REFERENCES app.project (id) ON DELETE CASCADE,
    seq            bigint      NOT NULL CHECK (seq >= 1),
    event_type     text        NOT NULL,
    schema_version integer     NOT NULL,
    payload        jsonb       NOT NULL,
    audience       text        NOT NULL CHECK (audience IN ('USER', 'INTERNAL')),
    dedupe_key     text        UNIQUE,
    correlation_id uuid        NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now(),
    UNIQUE (subject_id, seq)
);

-- LangGraph checkpoint tables are created and migrated by the library (ADR-002, D-04):
-- the documented exception to ADR-004. Private to the AI service.
CREATE SCHEMA langgraph;
GRANT USAGE, CREATE ON SCHEMA langgraph TO sunny_ai;
