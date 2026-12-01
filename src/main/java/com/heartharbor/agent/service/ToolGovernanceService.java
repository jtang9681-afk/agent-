package com.heartharbor.agent.service;

import com.heartharbor.agent.domain.ToolAuditRecord;
import com.heartharbor.agent.domain.ToolJob;
import com.heartharbor.agent.domain.ToolJobStatus;
import com.heartharbor.agent.repository.ToolAuditRecordRepository;
import com.heartharbor.agent.repository.ToolJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Revalidates report risk immediately before side effects and stores a fixed service identity. */
@Service
public class ToolGovernanceService {
    private final ToolJobRepository jobRepository;
    private final ToolAuditRecordRepository auditRepository;

    public ToolGovernanceService(ToolJobRepository jobRepository, ToolAuditRecordRepository auditRepository) {
        this.jobRepository = jobRepository;
        this.auditRepository = auditRepository;
    }

    @Transactional
    public boolean authorizeAttempt(Long jobId, int attemptNo) {
        ToolJob job = jobRepository.findLockedById(jobId).orElse(null);
        if (job == null || job.getStatus() != ToolJobStatus.RUNNING) return false;
        var report = job.getReport();
        boolean allowed = ToolPolicyRegistry.allows(job.getKind(), report.getRiskLevel());
        String reason = allowed ? "allowed" : "risk level is not permitted for this tool";

        ToolAuditRecord audit = new ToolAuditRecord();
        audit.setJobId(job.getId());
        audit.setReportId(report.getId());
        audit.setToolKind(job.getKind().name());
        audit.setAttemptNo(attemptNo);
        audit.setPolicy(ToolPolicyRegistry.name(job.getKind()));
        audit.setAllowed(allowed);
        audit.setStatus(allowed ? "AUTHORIZED" : "BLOCKED");
        audit.setReason(reason);
        auditRepository.save(audit);

        if (!allowed) {
            job.setStatus(ToolJobStatus.BLOCKED);
            job.setLeaseUntil(null);
            job.setLastError(reason);
        }
        return allowed;
    }

    @Transactional
    public void finishAttempt(Long jobId, int attemptNo, boolean succeeded, String reason) {
        auditRepository.findByJobIdAndAttemptNo(jobId, attemptNo).ifPresent(audit -> {
            audit.setStatus(succeeded ? "SUCCEEDED" : "FAILED");
            audit.setReason(reason);
            auditRepository.save(audit);
        });
    }

    @Transactional
    public void markLeaseExpired(Long jobId, int attemptNo) {
        auditRepository.findByJobIdAndAttemptNo(jobId, attemptNo).ifPresent(audit -> {
            audit.setStatus("LEASE_EXPIRED");
            audit.setReason("worker lease expired before a durable completion result was recorded");
            auditRepository.save(audit);
        });
    }
}
