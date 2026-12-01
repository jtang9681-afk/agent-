package com.heartharbor.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/** Content-free audit and idempotency state for direct MCP side-effect invocations. */
@Entity
@Table(name = "mcp_invocation_audits",
        uniqueConstraints = @UniqueConstraint(name = "uk_mcp_invocation_idempotency_key", columnNames = "idempotency_key"),
        indexes = @Index(name = "idx_mcp_invocation_report_created", columnList = "report_id,created_at"))
public class McpInvocationAudit {
    public static final String SERVICE_ACTOR = "heartharbor-mcp-service";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "idempotency_key", nullable = false, length = 64)
    private String idempotencyKey;

    @Column(nullable = false, length = 48)
    private String operation;

    @Column(name = "report_id", nullable = false)
    private Long reportId;

    /** SHA-256 of the normalized recipient; never persist an email in the audit row. */
    @Column(name = "recipient_hash", nullable = false, length = 64)
    private String recipientHash;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(nullable = false, length = 500)
    private String reason = "";

    @Column(nullable = false, length = 64)
    private String actor = SERVICE_ACTOR;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    public McpInvocationAudit() { }

    public Long getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; touch(); }
    public String getOperation() { return operation; }
    public void setOperation(String operation) { this.operation = operation; touch(); }
    public Long getReportId() { return reportId; }
    public void setReportId(Long reportId) { this.reportId = reportId; touch(); }
    public String getRecipientHash() { return recipientHash; }
    public void setRecipientHash(String recipientHash) { this.recipientHash = recipientHash; touch(); }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; touch(); }
    public int getAttempts() { return attempts; }
    public void incrementAttempts() { attempts++; touch(); }
    public Instant getLeaseUntil() { return leaseUntil; }
    public void setLeaseUntil(Instant leaseUntil) { this.leaseUntil = leaseUntil; touch(); }
    public String getReason() { return reason; }
    public void setReason(String reason) {
        String value = reason == null ? "" : reason;
        this.reason = value.length() > 500 ? value.substring(0, 500) : value;
        touch();
    }
    public String getActor() { return actor; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    private void touch() { updatedAt = Instant.now(); }
}
