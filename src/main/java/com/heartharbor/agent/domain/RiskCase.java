package com.heartharbor.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@Entity
@Table(name = "risk_cases", uniqueConstraints =
        @UniqueConstraint(name = "uk_risk_case_report", columnNames = "report_id"))
public class RiskCase {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id", nullable = false)
    private PsychologicalReport report;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private RiskCaseStatus status = RiskCaseStatus.OPEN;

    @Column(name = "assigned_to", length = 240)
    private String assignedTo;

    @Column(name = "created_by", nullable = false, length = 64)
    private String createdBy = ToolAuditRecord.SERVICE_ACTOR;

    @Column(name = "last_updated_by", nullable = false, length = 64)
    private String lastUpdatedBy = ToolAuditRecord.SERVICE_ACTOR;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    public Long getId() { return id; }
    public PsychologicalReport getReport() { return report; }
    public void setReport(PsychologicalReport report) { this.report = report; touch(); }
    public RiskCaseStatus getStatus() { return status; }
    public void setStatus(RiskCaseStatus status) { this.status = status; touch(); }
    public String getAssignedTo() { return assignedTo; }
    public void setAssignedTo(String assignedTo) { this.assignedTo = assignedTo; touch(); }
    public String getCreatedBy() { return createdBy; }
    public String getLastUpdatedBy() { return lastUpdatedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void recordServiceUpdate() { touch(); }
    private void touch() { updatedAt = Instant.now(); lastUpdatedBy = ToolAuditRecord.SERVICE_ACTOR; }
}
