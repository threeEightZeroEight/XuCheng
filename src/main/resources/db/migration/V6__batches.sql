CREATE TABLE batches (
    id               CHAR(36)     NOT NULL,
    tenant_id        VARCHAR(64)  NOT NULL DEFAULT 'default',
    name             VARCHAR(200) NULL,
    status           VARCHAR(24)  NOT NULL,
    total            INT          NOT NULL,
    summary_task_id  CHAR(36)     NULL,
    result_json      JSON         NULL,
    created_at       DATETIME(6)  NOT NULL,
    updated_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_batches_tenant_created (tenant_id, created_at, id),
    KEY idx_batches_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE batch_items (
    id           CHAR(36)    NOT NULL,
    batch_id     CHAR(36)    NOT NULL,
    document_id  CHAR(36)    NOT NULL,
    task_id      CHAR(36)    NOT NULL,
    created_at   DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_batch_items_batch (batch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;