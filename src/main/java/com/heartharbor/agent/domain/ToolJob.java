package com.heartharbor.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@Entity
@Table(name = "tool_jobs", uniqueConstraints = {
        @UniqueConstraint(name = "uk_tool_job_report_kind", columnNames = {"report_id", "kind"})
}, indexes = {
        @Index(name = "idx_tool_job_due", columnList = "status,run_after,created_at")
})
public class ToolJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id", nullable = false)
    private PsychologicalReport report;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private ToolJobKind kind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ToolJobStatus status = ToolJobStatus.PENDING;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "depends_on_job_id")
    private ToolJob dependsOn;

    @Column(nullable = false)
    private int attempts;

    @Column(nullable = false)
    private int maxAttempts;

    @Column(name = "run_after", nullable = false)
    private Instant runAfter = Instant.now();

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(length = 500)
    private String lastError;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    public Long getId() { return id; }
    public PsychologicalReport getReport() { return report; }
    public void setReport(PsychologicalReport report) { this.report = report; }
    public ToolJobKind getKind() { return kind; }
    public void setKind(ToolJobKind kind) { this.kind = kind; }
    public ToolJobStatus getStatus() { return status; }
    public void setStatus(ToolJobStatus status) { this.status = status; touch(); }
    public ToolJob getDependsOn() { return dependsOn; }
    public void setDependsOn(ToolJob dependsOn) { this.dependsOn = dependsOn; }
    public int getAttempts() { return attempts; }
    public void incrementAttempts() { attempts++; touch(); }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = Math.max(1, maxAttempts); }
    public Instant getRunAfter() { return runAfter; }
    public void setRunAfter(Instant runAfter) { this.runAfter = runAfter; touch(); }
    public Instant getLeaseUntil() { return leaseUntil; }
    public void setLeaseUntil(Instant leaseUntil) { this.leaseUntil = leaseUntil; touch(); }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; touch(); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    private void touch() { updatedAt = Instant.now(); }
}
