-- Core schema for the Xucheng durable task engine.
-- All timestamps are stored in UTC.

CREATE TABLE tasks (
    id                    CHAR(36)    NOT NULL,
    task_type             VARCHAR(80) NOT NULL,
    status                VARCHAR(24) NOT NULL,
    payload_json          JSON        NOT NULL,
    payload_hash          CHAR(64)    NOT NULL,
    result_json           JSON        NULL,
    progress_json         JSON        NULL,
    idempotency_key       VARCHAR(160) NOT NULL,
    client_scope          VARCHAR(100) NOT NULL DEFAULT 'local',
    attempt_count         INT         NOT NULL DEFAULT 0,
    max_attempts          INT         NOT NULL DEFAULT 3,
    priority              INT         NOT NULL DEFAULT 5,
    available_at          DATETIME(6) NOT NULL,
    lease_owner           VARCHAR(100) NULL,
    lease_generation      BIGINT      NOT NULL DEFAULT 0,
    lease_expires_at      DATETIME(6) NULL,
    heartbeat_at          DATETIME(6) NULL,
    cancel_requested_at   DATETIME(6) NULL,
    parent_task_id        CHAR(36)    NULL,
    error_code            VARCHAR(80) NULL,
    error_message         VARCHAR(500) NULL,
    created_at            DATETIME(6) NOT NULL,
    updated_at            DATETIME(6) NOT NULL,
    started_at            DATETIME(6) NULL,
    completed_at          DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tasks_scope_idem (client_scope, idempotency_key),
    KEY idx_tasks_poll (status, available_at, created_at),
    KEY idx_tasks_created (created_at, id),
    KEY idx_tasks_parent (parent_task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE task_steps (
    id                CHAR(36)    NOT NULL,
    task_id           CHAR(36)    NOT NULL,
    step_key          VARCHAR(80) NOT NULL,
    step_order        INT         NOT NULL,
    status            VARCHAR(16) NOT NULL,
    input_json        JSON        NULL,
    output_json       JSON        NULL,
    attempt_count     INT         NOT NULL DEFAULT 0,
    idempotency_key   VARCHAR(200) NOT NULL,
    started_at        DATETIME(6) NULL,
    completed_at      DATETIME(6) NULL,
    error_code        VARCHAR(80) NULL,
    error_message     VARCHAR(500) NULL,
    created_at        DATETIME(6) NOT NULL,
    updated_at        DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_steps_task_key (task_id, step_key),
    KEY idx_steps_task_order (task_id, step_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE task_attempts (
    id                CHAR(36)    NOT NULL,
    task_id           CHAR(36)    NOT NULL,
    attempt_no        INT         NOT NULL,
    worker_id         VARCHAR(100) NULL,
    lease_generation  BIGINT      NULL,
    status            VARCHAR(24) NOT NULL,
    started_at        DATETIME(6) NOT NULL,
    finished_at       DATETIME(6) NULL,
    error_code        VARCHAR(80) NULL,
    error_message     VARCHAR(500) NULL,
    PRIMARY KEY (id),
    KEY idx_attempts_task (task_id, attempt_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE task_events (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    task_id      CHAR(36)    NOT NULL,
    attempt_id   CHAR(36)    NULL,
    event_type   VARCHAR(48) NOT NULL,
    from_status  VARCHAR(24) NULL,
    to_status    VARCHAR(24) NULL,
    detail_json  JSON        NULL,
    occurred_at  DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_events_task (task_id, occurred_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE outbox_events (
    id             CHAR(36)    NOT NULL,
    aggregate_id   CHAR(36)    NOT NULL,
    event_type     VARCHAR(48) NOT NULL,
    payload_json   JSON        NOT NULL,
    status         VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt_count  INT         NOT NULL DEFAULT 0,
    available_at   DATETIME(6) NOT NULL,
    sent_at        DATETIME(6) NULL,
    last_error     VARCHAR(500) NULL,
    created_at     DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_outbox_dispatch (status, available_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Simulates a downstream system that owns the real side effect (report creation).
-- Deduplicates on the stable step idempotency key so retries never double-create.
CREATE TABLE simulated_reports (
    report_id        CHAR(36)     NOT NULL,
    idempotency_key  VARCHAR(200) NOT NULL,
    title            VARCHAR(300) NOT NULL,
    created_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (report_id),
    UNIQUE KEY uk_reports_idem (idempotency_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;