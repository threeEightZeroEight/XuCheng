ALTER TABLE tasks
    ADD COLUMN business_key CHAR(36) NULL AFTER id;

UPDATE tasks SET business_key = id WHERE business_key IS NULL;

CREATE INDEX idx_tasks_business_key ON tasks (business_key);