CREATE TABLE documents (
    id                 CHAR(36)     NOT NULL,
    tenant_id          VARCHAR(64)  NOT NULL DEFAULT 'default',
    original_filename  VARCHAR(400) NOT NULL,
    content_type       VARCHAR(160) NULL,
    size_bytes         BIGINT       NOT NULL,
    content_hash       CHAR(64)     NOT NULL,
    storage_key        VARCHAR(300) NOT NULL,
    status             VARCHAR(24)  NOT NULL,
    task_id            CHAR(36)     NULL,
    result_json        JSON         NULL,
    error_code         VARCHAR(80)  NULL,
    error_message      VARCHAR(500) NULL,
    created_at         DATETIME(6)  NOT NULL,
    updated_at         DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_documents_tenant_hash (tenant_id, content_hash),
    KEY idx_documents_tenant_created (tenant_id, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;