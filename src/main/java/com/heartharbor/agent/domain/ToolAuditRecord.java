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

/** Durable, content-free audit record for each governed tool attempt. */
@Entity
@Table(name = "tool_audit_records",
        uniqueConstraints = @UniqueConstraint(name = "uk_tool_audit_job_attempt", columnNames = {"job_id", "attempt_no"}),
        indexes = @Index(name = "idx_tool_audit_report_created", columnList = "report_id,created_at"))
public class ToolAuditRecord {
    public static final String SERVICE_ACTOR = "heartharbor-mcp-service";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "report_id", nullable = false)
    private Long reportId;

    @Column(name = "tool_kind", nullable = false, length = 32)
    private String toolKind;

    @Column(name = "attempt_no", nullable = false)
    private int attemptNo;

    @Column(nullable = false, length = 64)
    private String policy;

    @Column(nullable = false)
    private boolean allowed;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(nullable = false, length = 500)
    private String reason = "";

    @Column(nullable = false, length = 64)
    private String actor = SERVICE_ACTOR;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    public Long getId() { return id; }
    public Long getJobId() { return jobId; }
    public void setJobId(Long jobId) { this.jobId = jobId; }
    public Long getReportId() { return reportId; }
    public void setReportId(Long reportId) { this.reportId = reportId; }
    public String getToolKind() { return toolKind; }
    public void setToolKind(String toolKind) { this.toolKind = toolKind; }
    public int getAttemptNo() { return attemptNo; }
    public void setAttemptNo(int attemptNo) { this.attemptNo = attemptNo; }
    public String getPolicy() { return policy; }
    public void setPolicy(String policy) { this.policy = policy; }
    public boolean isAllowed() { return allowed; }
    public void setAllowed(boolean allowed) { this.allowed = allowed; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; touch(); }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason == null ? "" : shorten(reason); touch(); }
    public String getActor() { return actor; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    private void touch() { updatedAt = Instant.now(); }
    private String shorten(String value) { return value.length() > 500 ? value.substring(0, 500) : value; }
}
