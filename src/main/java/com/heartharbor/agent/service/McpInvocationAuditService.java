package com.heartharbor.agent.service;

import com.heartharbor.agent.domain.McpInvocationAudit;
import com.heartharbor.agent.repository.McpInvocationAuditRepository;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Durable audit and natural-key idempotency for direct MCP alerts. */
@Service
public class McpInvocationAuditService {
    private static final String OPERATION = "SEND_RISK_ALERT";
    private static final String RUNNING = "RUNNING";
    private static final String SUCCEEDED = "SUCCEEDED";
    private static final String BLOCKED = "BLOCKED";
    private static final long LEASE_SECONDS = 120;

    private final McpInvocationAuditRepository auditRepository;
    private final PsychologicalReportRepository reportRepository;

    public McpInvocationAuditService(
            McpInvocationAuditRepository auditRepository,
            PsychologicalReportRepository reportRepository
    ) {
        this.auditRepository = auditRepository;
        this.reportRepository = reportRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Admission beginAlert(Long reportId, String recipient) {
        // Serialize first-use creation and retries for the same report across app instances.
        reportRepository.findLockedById(reportId)
                .orElseThrow(() -> new IllegalArgumentException("Psychological report not found"));
        String normalizedRecipient = recipient == null ? "" : recipient.trim().toLowerCase(java.util.Locale.ROOT);
        String key = digest("alert:" + reportId + ":" + normalizedRecipient);
        String recipientHash = digest(normalizedRecipient);
        Instant now = Instant.now();

        McpInvocationAudit audit = auditRepository.findLockedByIdempotencyKey(key).orElse(null);
        if (audit == null) {
            audit = new McpInvocationAudit();
            audit.setIdempotencyKey(key);
            audit.setOperation(OPERATION);
            audit.setReportId(reportId);
            audit.setRecipientHash(recipientHash);
            audit.setStatus(RUNNING);
            audit.incrementAttempts();
            audit.setLeaseUntil(now.plusSeconds(LEASE_SECONDS));
            audit.setReason("alert attempt admitted");
            auditRepository.saveAndFlush(audit);
            return new Admission(key, audit.getAttempts(), Decision.EXECUTE);
        }
        if (SUCCEEDED.equals(audit.getStatus())) {
            return new Admission(key, audit.getAttempts(), Decision.ALREADY_SUCCEEDED);
        }
        if (RUNNING.equals(audit.getStatus()) && audit.getLeaseUntil() != null
                && audit.getLeaseUntil().isAfter(now)) {
            return new Admission(key, audit.getAttempts(), Decision.ALREADY_RUNNING);
        }

        audit.incrementAttempts();
        audit.setStatus(RUNNING);
        audit.setLeaseUntil(now.plusSeconds(LEASE_SECONDS));
        audit.setReason("retry admitted after prior failure or expired lease");
        auditRepository.save(audit);
        return new Admission(key, audit.getAttempts(), Decision.EXECUTE);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(String idempotencyKey, int attempt, boolean succeeded, boolean blocked, String reason) {
        auditRepository.findLockedByIdempotencyKey(idempotencyKey).ifPresent(audit -> {
            // A stale worker must not overwrite the state owned by a later lease attempt.
            if (audit.getAttempts() != attempt || !RUNNING.equals(audit.getStatus())) return;
            audit.setStatus(succeeded ? SUCCEEDED : blocked ? BLOCKED : "FAILED");
            audit.setLeaseUntil(null);
            audit.setReason(reason);
            auditRepository.save(audit);
        });
    }

    private String digest(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    public enum Decision { EXECUTE, ALREADY_SUCCEEDED, ALREADY_RUNNING }
    public record Admission(String idempotencyKey, int attempt, Decision decision) { }
}
