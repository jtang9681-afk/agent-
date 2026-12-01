-- Manual migration for direct MCP risk-alert audit/idempotency.
-- For unprefixed deployments only. The local mysql profile uses java_* tables;
-- use scripts/run-mysql.ps1 -InitializeSchema for that shared-schema setup.
-- Review the target database and take a backup before applying.
-- This script is intentionally not auto-applied: the project does not use Flyway/Liquibase.

CREATE TABLE IF NOT EXISTS mcp_invocation_audits (
    id BIGINT NOT NULL AUTO_INCREMENT,
    idempotency_key VARCHAR(64) NOT NULL,
    operation VARCHAR(48) NOT NULL,
    report_id BIGINT NOT NULL,
    recipient_hash VARCHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    attempts INT NOT NULL,
    lease_until TIMESTAMP(6) NULL,
    reason VARCHAR(500) NOT NULL,
    actor VARCHAR(64) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_mcp_invocation_idempotency_key UNIQUE (idempotency_key),
    INDEX idx_mcp_invocation_report_created (report_id, created_at)
) ENGINE=InnoDB
  DEFAULT CHARACTER SET=utf8mb4
  COLLATE=utf8mb4_unicode_ci;
