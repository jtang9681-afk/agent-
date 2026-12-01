package com.heartharbor.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "risk_case_notes")
public class RiskCaseNote {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "case_id", nullable = false)
    private RiskCase riskCase;

    @Lob
    @Column(nullable = false, length = 1_000_000)
    private String content;

    @Column(nullable = false, length = 64)
    private String author = ToolAuditRecord.SERVICE_ACTOR;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public RiskCase getRiskCase() { return riskCase; }
    public void setRiskCase(RiskCase riskCase) { this.riskCase = riskCase; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getAuthor() { return author; }
    public Instant getCreatedAt() { return createdAt; }
}
