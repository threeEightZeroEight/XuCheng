ALTER TABLE outbox_events
    ADD COLUMN locked_by VARCHAR(100) NULL,
    ADD COLUMN lease_expires_at DATETIME(6) NULL,
    ADD KEY idx_outbox_lease (status, lease_expires_at);