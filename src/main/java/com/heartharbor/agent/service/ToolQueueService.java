package com.heartharbor.agent.service;

import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.PsychologicalReport;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.ToolDeadLetter;
import com.heartharbor.agent.domain.ToolJob;
import com.heartharbor.agent.domain.ToolJobKind;
import com.heartharbor.agent.domain.ToolJobStatus;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import com.heartharbor.agent.repository.ToolDeadLetterRepository;
import com.heartharbor.agent.repository.ToolJobRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Durable queue for report tools. Payloads contain only a report reference, never message text. */
@Service
public class ToolQueueService {

    private static final Logger log = LoggerFactory.getLogger(ToolQueueService.class);
    private final ToolJobRepository jobRepository;
    private final ToolDeadLetterRepository deadLetterRepository;
    private final PsychologicalReportRepository reportRepository;
    private final HeartHarborProperties properties;
    private final ObjectProvider<ToolOrchestrationService> orchestrationProvider;
    private final ObjectProvider<ToolQueueService> selfProvider;
    private final ToolGovernanceService governanceService;

    public ToolQueueService(
            ToolJobRepository jobRepository,
            ToolDeadLetterRepository deadLetterRepository,
            PsychologicalReportRepository reportRepository,
            HeartHarborProperties properties,
            ObjectProvider<ToolOrchestrationService> orchestrationProvider,
            ObjectProvider<ToolQueueService> selfProvider,
            ToolGovernanceService governanceService
    ) {
        this.jobRepository = jobRepository;
        this.deadLetterRepository = deadLetterRepository;
        this.reportRepository = reportRepository;
        this.properties = properties;
        this.orchestrationProvider = orchestrationProvider;
        this.selfProvider = selfProvider;
        this.governanceService = governanceService;
    }

    @Transactional
    public List<ToolJob> enqueue(Long reportId) {
        PsychologicalReport report = reportRepository.findLockedById(reportId)
                .orElseThrow(() -> new IllegalArgumentException("Report not found: " + reportId));
        ToolJob excel = jobRepository.findByReport_IdAndKind(reportId, ToolJobKind.EXCEL_REPORT)
                .orElseGet(() -> create(report, ToolJobKind.EXCEL_REPORT, null));
        List<ToolJob> jobs = new ArrayList<>(List.of(excel));
        ToolJob dependency = excel;
        if (report.getRiskLevel() == RiskLevel.MEDIUM || report.getRiskLevel() == RiskLevel.HIGH) {
            ToolJob riskCase = jobRepository.findByReport_IdAndKind(reportId, ToolJobKind.CASE_CREATE)
                    .orElseGet(() -> create(report, ToolJobKind.CASE_CREATE, excel));
            jobs.add(riskCase);
            dependency = riskCase;
        }
        if (report.getRiskLevel() == RiskLevel.HIGH) {
            ToolJob alertDependency = dependency;
            ToolJob alert = jobRepository.findByReport_IdAndKind(reportId, ToolJobKind.ALERT_SEND)
                    .orElseGet(() -> create(report, ToolJobKind.ALERT_SEND, alertDependency));
            jobs.add(alert);
        }
        return List.copyOf(jobs);
    }

    @Scheduled(fixedDelayString = "${heartharbor.tool-queue.poll-interval-ms:1000}")
    public void poll() {
        if (!properties.getToolQueue().isEnabled()) {
            return;
        }
        selfProvider.getObject().recoverExpiredLeases();
        List<Long> dueIds = jobRepository
                .findByStatusAndRunAfterLessThanEqualOrderByCreatedAtAsc(
                        ToolJobStatus.PENDING,
                        Instant.now(),
                        PageRequest.of(0, properties.getToolQueue().getBatchSize()))
                .stream().map(ToolJob::getId).toList();
        for (Long jobId : dueIds) {
            ClaimedToolJob claimed = selfProvider.getObject().claim(jobId);
            if (claimed == null) {
                continue;
            }
            if (!governanceService.authorizeAttempt(claimed.id(), claimed.attemptNo())) {
                continue;
            }
            try {
                boolean succeeded = orchestrationProvider.getObject().executeJob(claimed.kind(), claimed.reportId());
                governanceService.finishAttempt(claimed.id(), claimed.attemptNo(), succeeded,
                        succeeded ? "tool execution succeeded" : "tool returned failure status");
                selfProvider.getObject().finish(claimed.id(), succeeded, succeeded ? "" : "tool returned failure status");
            } catch (Exception exception) {
                governanceService.finishAttempt(claimed.id(), claimed.attemptNo(), false, exception.getMessage());
                selfProvider.getObject().finish(claimed.id(), false, exception.getMessage());
            }
        }
    }

    @Transactional
    public ClaimedToolJob claim(Long id) {
        ToolJob job = jobRepository.findLockedById(id).orElse(null);
        if (job == null || job.getStatus() != ToolJobStatus.PENDING || job.getRunAfter().isAfter(Instant.now())) {
            return null;
        }
        if (job.getDependsOn() != null) {
            ToolJobStatus dependencyStatus = job.getDependsOn().getStatus();
            if (dependencyStatus == ToolJobStatus.DEAD || dependencyStatus == ToolJobStatus.SKIPPED) {
                job.setStatus(ToolJobStatus.SKIPPED);
                job.setLastError("dependency did not succeed");
                return null;
            }
            if (dependencyStatus != ToolJobStatus.SUCCESS) {
                job.setRunAfter(Instant.now().plusMillis(properties.getToolQueue().getRetryDelayMs()));
                return null;
            }
        }
        job.setStatus(ToolJobStatus.RUNNING);
        job.setLeaseUntil(Instant.now().plusMillis(properties.getToolQueue().getLeaseDurationMs()));
        job.incrementAttempts();
        return new ClaimedToolJob(job.getId(), job.getReport().getId(), job.getKind(), job.getAttempts());
    }

    @Transactional
    public void finish(Long id, boolean succeeded, String error) {
        ToolJob job = jobRepository.findLockedById(id).orElse(null);
        if (job == null || job.getStatus() != ToolJobStatus.RUNNING) {
            return;
        }
        job.setLeaseUntil(null);
        if (succeeded) {
            job.setStatus(ToolJobStatus.SUCCESS);
            job.setLastError("");
            return;
        }
        String reason = shorten(error);
        job.setLastError(reason);
        if (job.getAttempts() >= job.getMaxAttempts()) {
            job.setStatus(ToolJobStatus.DEAD);
            ToolDeadLetter deadLetter = new ToolDeadLetter();
            deadLetter.setJob(job);
            deadLetter.setKind(job.getKind());
            deadLetter.setReportId(job.getReport().getId());
            deadLetter.setAttempts(job.getAttempts());
            deadLetter.setReason(reason.isBlank() ? "tool execution failed" : reason);
            deadLetterRepository.save(deadLetter);
            log.error("Tool job {} moved to dead letter after {} attempts", id, job.getAttempts());
            return;
        }
        long delay = properties.getToolQueue().getRetryDelayMs() * Math.min(job.getAttempts(), 10);
        job.setRunAfter(Instant.now().plusMillis(delay));
        job.setStatus(ToolJobStatus.PENDING);
    }

    @Transactional
    public void recoverExpiredLeases() {
        Instant now = Instant.now();
        List<ToolJob> expired = jobRepository.findByStatusAndLeaseUntilBefore(ToolJobStatus.RUNNING, now);
        for (ToolJob job : expired) {
            governanceService.markLeaseExpired(job.getId(), job.getAttempts());
            job.setLeaseUntil(null);
            job.setLastError("execution lease expired; recovered for retry");
            if (job.getAttempts() >= job.getMaxAttempts()) {
                job.setStatus(ToolJobStatus.DEAD);
                ToolDeadLetter deadLetter = new ToolDeadLetter();
                deadLetter.setJob(job);
                deadLetter.setKind(job.getKind());
                deadLetter.setReportId(job.getReport().getId());
                deadLetter.setAttempts(job.getAttempts());
                deadLetter.setReason(job.getLastError());
                deadLetterRepository.save(deadLetter);
            } else {
                job.setStatus(ToolJobStatus.PENDING);
                job.setRunAfter(now);
            }
        }
        jobRepository.saveAll(expired);
    }

    private ToolJob create(PsychologicalReport report, ToolJobKind kind, ToolJob dependency) {
        ToolJob job = new ToolJob();
        job.setReport(report);
        job.setKind(kind);
        job.setDependsOn(dependency);
        job.setMaxAttempts(properties.getToolQueue().getMaxAttempts());
        job.setRunAfter(Instant.now());
        return jobRepository.save(job);
    }

    private String shorten(String value) {
        if (value == null) return "";
        return value.length() > 500 ? value.substring(0, 500) : value;
    }

    public record ClaimedToolJob(Long id, Long reportId, ToolJobKind kind, int attemptNo) { }
}
