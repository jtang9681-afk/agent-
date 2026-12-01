package com.heartharbor.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.heartharbor.agent.domain.ChatMessage;
import com.heartharbor.agent.domain.ChatSession;
import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.MessageRole;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.EmotionLabel;
import com.heartharbor.agent.domain.PsychologicalReport;
import com.heartharbor.agent.domain.ToolJobKind;
import com.heartharbor.agent.domain.ToolJobStatus;
import com.heartharbor.agent.domain.ToolAuditRecord;
import com.heartharbor.agent.domain.McpInvocationAudit;
import com.heartharbor.agent.domain.RiskCase;
import com.heartharbor.agent.domain.RiskCaseNote;
import com.heartharbor.agent.domain.ToolStatus;
import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.dto.AgentRunTraceResponse;
import com.heartharbor.agent.repository.ChatMessageRepository;
import com.heartharbor.agent.repository.ChatSessionRepository;
import com.heartharbor.agent.repository.UserAccountRepository;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import com.heartharbor.agent.repository.ToolJobRepository;
import com.heartharbor.agent.repository.ToolDeadLetterRepository;
import com.heartharbor.agent.repository.ToolAuditRecordRepository;
import com.heartharbor.agent.repository.McpInvocationAuditRepository;
import com.heartharbor.agent.repository.RiskCaseRepository;
import com.heartharbor.agent.repository.RiskCaseNoteRepository;
import com.heartharbor.agent.repository.ToolRateLimitBucketRepository;
import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.service.AgentRunTraceService;
import com.heartharbor.agent.service.ToolOrchestrationService;
import com.heartharbor.agent.service.ToolQueueService;
import com.heartharbor.agent.service.ToolGovernanceService;
import com.heartharbor.agent.service.DatabaseToolRateLimiter;
import com.heartharbor.agent.service.mcp.McpToolExecutionService;
import com.heartharbor.agent.service.CounselorHandoffSummaryService;
import com.heartharbor.agent.service.RiskCaseService;
import com.heartharbor.agent.service.agent.AgentAction;
import com.heartharbor.agent.service.agent.AgentName;
import com.heartharbor.agent.service.agent.AgentRunResult;
import com.heartharbor.agent.service.agent.AgentStep;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:heartharbor-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "heartharbor.tool-queue.enabled=false",
        "heartharbor.ai.provider=ollama"
})
class AgentApplicationTests {

    @Autowired
    private AgentRunTraceService agentRunTraceService;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private ChatSessionRepository chatSessionRepository;

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    @Autowired
    private PsychologicalReportRepository reportRepository;

    @Autowired
    private ToolJobRepository toolJobRepository;

    @Autowired
    private ToolDeadLetterRepository deadLetterRepository;

    @Autowired
    private ToolAuditRecordRepository toolAuditRecordRepository;

    @Autowired
    private McpInvocationAuditRepository mcpInvocationAuditRepository;

    @Autowired
    private RiskCaseRepository riskCaseRepository;

    @Autowired
    private RiskCaseNoteRepository riskCaseNoteRepository;

    @Autowired
    private ToolRateLimitBucketRepository rateLimitBucketRepository;

    @Autowired
    private ToolQueueService toolQueueService;

    @Autowired
    private ToolGovernanceService toolGovernanceService;

    @Autowired
    private DatabaseToolRateLimiter databaseToolRateLimiter;

    @Autowired
    private CounselorHandoffSummaryService counselorHandoffSummaryService;

    @Autowired
    private RiskCaseService riskCaseService;

    @Autowired
    private ToolOrchestrationService toolOrchestrationService;

    @Autowired
    private McpToolExecutionService mcpToolExecutionService;

    @Autowired
    private HeartHarborProperties properties;

    @Test
    void contextLoads() {
    }

    @Test
    void persistsAndReadsAgentRunTrace() {
        UserAccount user = new UserAccount();
        user.setUsername("trace-student");
        user.setDisplayName("Trace Student");
        user.setPassword("encoded");
        user.setRoles(Set.of("ROLE_USER"));
        user = userAccountRepository.save(user);

        ChatSession session = new ChatSession();
        session.setPublicId("trace-session");
        session.setTitle("Trace session");
        session.setUser(user);
        session = chatSessionRepository.save(session);

        ChatMessage message = new ChatMessage();
        message.setUser(user);
        message.setSession(session);
        message.setRole(MessageRole.USER);
        message.setContent("hello trace");
        message = chatMessageRepository.save(message);

        Instant startedAt = Instant.now();
        AgentRunResult result = new AgentRunResult(
                IntentType.CHAT,
                RiskLevel.LOW,
                null,
                List.of(),
                List.of(),
                List.of(),
                "memory loaded",
                null,
                "answer naturally",
                AgentName.COMPANION_AGENT,
                List.of(new AgentStep(
                        1,
                        AgentName.MEMORY_AGENT,
                        AgentAction.READ_MEMORY,
                        "loaded short-term memory",
                        startedAt)),
                "FINAL_ACCEPTED:COORDINATOR",
                List.of("load_context:COMPLETED"),
                "response-1",
                "response-1",
                true,
                false
        );

        String traceId = agentRunTraceService
                .saveRun(user, session, message, "hello trace", result, startedAt, Instant.now())
                .getTraceId();

        AgentRunTraceResponse trace = agentRunTraceService.trace(traceId);
        assertThat(trace.sessionId()).isEqualTo("trace-session");
        assertThat(trace.stepCount()).isEqualTo(1);
        assertThat(trace.steps()).singleElement()
                .satisfies(step -> {
                    assertThat(step.agent()).isEqualTo(AgentName.MEMORY_AGENT);
                    assertThat(step.action()).isEqualTo(AgentAction.READ_MEMORY);
                    assertThat(step.observation()).isEqualTo("loaded short-term memory");
                });
        assertThat(agentRunTraceService.tracesForSession("trace-session"))
                .extracting(AgentRunTraceResponse::traceId)
                .contains(traceId);
    }

    @Test
    void highRiskQueueIsIdempotentAndRecordsDeadLetter() {
        UserAccount user = new UserAccount();
        user.setUsername("queue-" + UUID.randomUUID());
        user.setDisplayName("Queue Student");
        user.setPassword("encoded");
        user.setRoles(Set.of("ROLE_USER"));
        user = userAccountRepository.save(user);

        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setContent("not copied into queue payload");
        report.setIntent(IntentType.RISK);
        report.setEmotion(EmotionLabel.HIGH_RISK);
        report.setEmotionScore(4.0);
        report.setRiskLevel(RiskLevel.HIGH);
        report.setConfidence(0.95);
        report = reportRepository.save(report);

        List<com.heartharbor.agent.domain.ToolJob> first = toolQueueService.enqueue(report.getId());
        List<com.heartharbor.agent.domain.ToolJob> duplicate = toolQueueService.enqueue(report.getId());
        assertThat(first).hasSize(3);
        assertThat(duplicate).extracting(com.heartharbor.agent.domain.ToolJob::getId)
                .containsExactlyElementsOf(first.stream().map(com.heartharbor.agent.domain.ToolJob::getId).toList());

        com.heartharbor.agent.domain.ToolJob excel = first.stream()
                .filter(job -> job.getKind() == ToolJobKind.EXCEL_REPORT).findFirst().orElseThrow();
        com.heartharbor.agent.domain.ToolJob alert = first.stream()
                .filter(job -> job.getKind() == ToolJobKind.ALERT_SEND).findFirst().orElseThrow();
        com.heartharbor.agent.domain.ToolJob caseJob = first.stream()
                .filter(job -> job.getKind() == ToolJobKind.CASE_CREATE).findFirst().orElseThrow();
        assertThat(caseJob.getDependsOn().getId()).isEqualTo(excel.getId());
        assertThat(alert.getDependsOn().getId()).isEqualTo(caseJob.getId());

        excel.setMaxAttempts(1);
        toolJobRepository.save(excel);
        ToolQueueService.ClaimedToolJob claim = toolQueueService.claim(excel.getId());
        assertThat(claim).isNotNull();
        toolQueueService.finish(claim.id(), false, "simulated tool outage");
        assertThat(toolJobRepository.findById(excel.getId()).orElseThrow().getStatus()).isEqualTo(ToolJobStatus.DEAD);
        assertThat(deadLetterRepository.findAll()).anySatisfy(row ->
                assertThat(row.getReason()).contains("simulated tool outage"));

        toolQueueService.claim(caseJob.getId());
        toolQueueService.claim(alert.getId());
        assertThat(toolJobRepository.findById(alert.getId()).orElseThrow().getStatus()).isEqualTo(ToolJobStatus.SKIPPED);
    }

    @Test
    void emptyAlertRecipientListDoesNotReportSuccess() {
        UserAccount user = new UserAccount();
        user.setUsername("empty-recipient-" + UUID.randomUUID());
        user.setDisplayName("Queue Student");
        user.setPassword("encoded");
        user.setRoles(Set.of("ROLE_USER"));
        user = userAccountRepository.save(user);

        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setContent("report with no recipients");
        report.setIntent(IntentType.RISK);
        report.setEmotion(EmotionLabel.HIGH_RISK);
        report.setEmotionScore(4.0);
        report.setRiskLevel(RiskLevel.HIGH);
        report.setConfidence(0.95);
        report = reportRepository.save(report);

        List<String> originalRecipients = properties.getMcp().getEmail().getRecipients();
        properties.getMcp().getEmail().setRecipients(List.of(" ", "\t"));
        try {
            boolean succeeded = toolOrchestrationService.executeJob(ToolJobKind.ALERT_SEND, report.getId());

            assertThat(succeeded).isFalse();
            PsychologicalReport refreshed = reportRepository.findById(report.getId()).orElseThrow();
            assertThat(refreshed.getEmailStatus()).isEqualTo(ToolStatus.FAILED);
            assertThat(refreshed.getToolError()).contains("No alert recipients");
        } finally {
            properties.getMcp().getEmail().setRecipients(originalRecipients);
        }
    }

    @Test
    void expiredToolLeaseIsRecoveredForRetry() {
        UserAccount user = new UserAccount();
        user.setUsername("lease-recovery-" + UUID.randomUUID());
        user.setDisplayName("Queue Student");
        user.setPassword("encoded");
        user.setRoles(Set.of("ROLE_USER"));
        user = userAccountRepository.save(user);

        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setContent("report for lease recovery");
        report.setIntent(IntentType.RISK);
        report.setEmotion(EmotionLabel.HIGH_RISK);
        report.setEmotionScore(4.0);
        report.setRiskLevel(RiskLevel.HIGH);
        report.setConfidence(0.95);
        report = reportRepository.save(report);

        com.heartharbor.agent.domain.ToolJob excel = toolQueueService.enqueue(report.getId()).stream()
                .filter(job -> job.getKind() == ToolJobKind.EXCEL_REPORT).findFirst().orElseThrow();
        ToolQueueService.ClaimedToolJob claim = toolQueueService.claim(excel.getId());
        assertThat(claim).isNotNull();
        assertThat(toolGovernanceService.authorizeAttempt(claim.id(), claim.attemptNo())).isTrue();

        com.heartharbor.agent.domain.ToolJob running = toolJobRepository.findById(excel.getId()).orElseThrow();
        running.setLeaseUntil(Instant.now().minusSeconds(1));
        toolJobRepository.saveAndFlush(running);

        toolQueueService.recoverExpiredLeases();

        com.heartharbor.agent.domain.ToolJob recovered = toolJobRepository.findById(excel.getId()).orElseThrow();
        assertThat(recovered.getStatus()).isEqualTo(ToolJobStatus.PENDING);
        assertThat(recovered.getLeaseUntil()).isNull();
        assertThat(recovered.getAttempts()).isEqualTo(1);
        assertThat(toolAuditRecordRepository.findByJobIdAndAttemptNo(claim.id(), claim.attemptNo())
                .orElseThrow().getStatus()).isEqualTo("LEASE_EXPIRED");
    }

    @Test
    void toolExecutionRechecksRiskAndAuditsBlockedAttemptBeforeSideEffects() {
        UserAccount user = new UserAccount();
        user.setUsername("governance-" + UUID.randomUUID());
        user.setDisplayName("Governance Student");
        user.setPassword("encoded");
        user.setRoles(Set.of("ROLE_USER"));
        user = userAccountRepository.save(user);

        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setContent("content must not be copied to tool audit");
        report.setIntent(IntentType.RISK);
        report.setEmotion(EmotionLabel.HIGH_RISK);
        report.setEmotionScore(4.0);
        report.setRiskLevel(RiskLevel.HIGH);
        report.setConfidence(0.95);
        report = reportRepository.save(report);

        List<com.heartharbor.agent.domain.ToolJob> queued = toolQueueService.enqueue(report.getId());
        com.heartharbor.agent.domain.ToolJob excel = queued.stream()
                .filter(job -> job.getKind() == ToolJobKind.EXCEL_REPORT).findFirst().orElseThrow();
        ToolQueueService.ClaimedToolJob excelClaim = toolQueueService.claim(excel.getId());
        assertThat(excelClaim).isNotNull();
        toolQueueService.finish(excelClaim.id(), true, "");
        com.heartharbor.agent.domain.ToolJob caseJob = queued.stream()
                .filter(job -> job.getKind() == ToolJobKind.CASE_CREATE).findFirst().orElseThrow();
        ToolQueueService.ClaimedToolJob caseClaim = toolQueueService.claim(caseJob.getId());
        assertThat(caseClaim).isNotNull();
        toolQueueService.finish(caseClaim.id(), true, "");
        com.heartharbor.agent.domain.ToolJob alert = queued.stream()
                .filter(job -> job.getKind() == ToolJobKind.ALERT_SEND).findFirst().orElseThrow();
        report.setRiskLevel(RiskLevel.LOW);
        reportRepository.saveAndFlush(report);

        ToolQueueService.ClaimedToolJob claim = toolQueueService.claim(alert.getId());
        assertThat(claim).isNotNull();
        boolean allowed = toolGovernanceService.authorizeAttempt(claim.id(), claim.attemptNo());

        assertThat(allowed).isFalse();
        assertThat(toolJobRepository.findById(alert.getId()).orElseThrow().getStatus())
                .isEqualTo(ToolJobStatus.BLOCKED);
        ToolAuditRecord audit = toolAuditRecordRepository.findByJobIdAndAttemptNo(claim.id(), claim.attemptNo())
                .orElseThrow();
        assertThat(audit.isAllowed()).isFalse();
        assertThat(audit.getStatus()).isEqualTo("BLOCKED");
        assertThat(audit.getActor()).isEqualTo(ToolAuditRecord.SERVICE_ACTOR);
        assertThat(audit.getReason()).doesNotContain("content must not be copied");
    }

    @Test
    void authorizedToolAttemptAuditContainsNoConversationContent() {
        UserAccount user = new UserAccount();
        user.setUsername("authorized-" + UUID.randomUUID());
        user.setDisplayName("Authorized Student");
        user.setPassword("encoded");
        user.setRoles(Set.of("ROLE_USER"));
        user = userAccountRepository.save(user);

        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setContent("sensitive conversation body");
        report.setIntent(IntentType.CONSULT);
        report.setEmotion(EmotionLabel.ANXIETY);
        report.setEmotionScore(2.0);
        report.setRiskLevel(RiskLevel.MEDIUM);
        report.setConfidence(0.8);
        report = reportRepository.save(report);

        com.heartharbor.agent.domain.ToolJob excel = toolQueueService.enqueue(report.getId()).get(0);
        ToolQueueService.ClaimedToolJob claim = toolQueueService.claim(excel.getId());
        assertThat(claim).isNotNull();
        assertThat(toolGovernanceService.authorizeAttempt(claim.id(), claim.attemptNo())).isTrue();
        toolGovernanceService.finishAttempt(claim.id(), claim.attemptNo(), true, "archive completed");

        ToolAuditRecord audit = toolAuditRecordRepository.findByJobIdAndAttemptNo(claim.id(), claim.attemptNo())
                .orElseThrow();
        assertThat(audit.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(audit.getPolicy()).isEqualTo("report-archive-risk-v1");
        assertThat(audit.getActor()).isEqualTo(ToolAuditRecord.SERVICE_ACTOR);
        assertThat(audit.getReason()).doesNotContain("sensitive conversation body");
    }

    @Test
    void alertRateLimitIsStoredInSharedDatabaseBucket() {
        int originalLimit = properties.getToolRateLimit().getAlertEmailsPerMinute();
        com.heartharbor.agent.domain.ToolRateLimitBucket bucket = rateLimitBucketRepository
                .findById("alert-email-global").orElseThrow();
        long originalWindow = bucket.getWindowStartEpochSecond();
        int originalCount = bucket.getRequestCount();
        try {
            properties.getToolRateLimit().setAlertEmailsPerMinute(1);
            bucket.setWindowStartEpochSecond(0);
            bucket.setRequestCount(0);
            rateLimitBucketRepository.saveAndFlush(bucket);

            assertThat(databaseToolRateLimiter.tryAcquireAlertEmail().allowed()).isTrue();
            DatabaseToolRateLimiter.Admission second = databaseToolRateLimiter.tryAcquireAlertEmail();

            assertThat(second.allowed()).isFalse();
            assertThat(second.retryAfterSeconds()).isPositive();
            assertThat(rateLimitBucketRepository.findById("alert-email-global").orElseThrow().getRequestCount())
                    .isEqualTo(1);
        } finally {
            properties.getToolRateLimit().setAlertEmailsPerMinute(originalLimit);
            bucket.setWindowStartEpochSecond(originalWindow);
            bucket.setRequestCount(originalCount);
            rateLimitBucketRepository.saveAndFlush(bucket);
        }
    }

    @Test
    void concurrentAlertAdmissionsDoNotExceedSharedDatabaseLimit() throws Exception {
        int originalLimit = properties.getToolRateLimit().getAlertEmailsPerMinute();
        com.heartharbor.agent.domain.ToolRateLimitBucket bucket = rateLimitBucketRepository
                .findById("alert-email-global").orElseThrow();
        long originalWindow = bucket.getWindowStartEpochSecond();
        int originalCount = bucket.getRequestCount();
        ExecutorService executor = Executors.newFixedThreadPool(12);
        try {
            properties.getToolRateLimit().setAlertEmailsPerMinute(3);
            bucket.setWindowStartEpochSecond(0);
            bucket.setRequestCount(0);
            rateLimitBucketRepository.saveAndFlush(bucket);

            int requestCount = 12;
            CountDownLatch ready = new CountDownLatch(requestCount);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> admissions = new ArrayList<>();
            for (int i = 0; i < requestCount; i++) {
                admissions.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for concurrent start");
                    }
                    return databaseToolRateLimiter.tryAcquireAlertEmail().allowed();
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            long admitted = 0;
            for (Future<Boolean> admission : admissions) {
                if (admission.get(10, TimeUnit.SECONDS)) admitted++;
            }

            assertThat(admitted).isEqualTo(3);
            assertThat(rateLimitBucketRepository.findById("alert-email-global").orElseThrow().getRequestCount())
                    .isEqualTo(3);
        } finally {
            executor.shutdownNow();
            properties.getToolRateLimit().setAlertEmailsPerMinute(originalLimit);
            bucket.setWindowStartEpochSecond(originalWindow);
            bucket.setRequestCount(originalCount);
            rateLimitBucketRepository.saveAndFlush(bucket);
        }
    }

    @Test
    void directMcpAlertPersistsAuditAndSuppressesDuplicateDelivery() {
        UserAccount user = new UserAccount();
        user.setUsername("mcp-audit-" + UUID.randomUUID());
        user.setDisplayName("MCP Audit Student");
        user.setPassword("encoded");
        user.setRoles(Set.of("ROLE_USER"));
        user = userAccountRepository.save(user);

        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setContent("private report content");
        report.setIntent(IntentType.RISK);
        report.setEmotion(EmotionLabel.HIGH_RISK);
        report.setEmotionScore(4.5);
        report.setRiskLevel(RiskLevel.HIGH);
        report.setConfidence(0.95);
        report.setSummary("High risk report summary");
        report = reportRepository.save(report);
        Long reportId = report.getId();

        List<String> previousRecipients = properties.getMcp().getEmail().getRecipients();
        properties.getMcp().getEmail().setRecipients(List.of("audit-counselor@example.com"));
        try {
            String first = mcpToolExecutionService.sendRiskAlert("audit-counselor@example.com", reportId);
            String duplicate = mcpToolExecutionService.sendRiskAlert("AUDIT-COUNSELOR@example.com", reportId);

            assertThat(first).contains("logged");
            assertThat(duplicate).contains("already sent");
            List<McpInvocationAudit> audits = mcpInvocationAuditRepository.findAll().stream()
                    .filter(audit -> reportId.equals(audit.getReportId()))
                    .toList();
            assertThat(audits).hasSize(1);
            assertThat(audits.get(0).getStatus()).isEqualTo("SUCCEEDED");
            assertThat(audits.get(0).getAttempts()).isEqualTo(1);
            assertThat(audits.get(0).getActor()).isEqualTo(McpInvocationAudit.SERVICE_ACTOR);
            assertThat(audits.get(0).getRecipientHash()).doesNotContain("audit-counselor@example.com");
        } finally {
            properties.getMcp().getEmail().setRecipients(previousRecipients);
        }
    }

    @Test
    void createsBoundedStaffHandoffUsingRequiredSkillTemplate() {
        UserAccount user = new UserAccount();
        user.setUsername("handoff-" + UUID.randomUUID());
        user.setDisplayName("Handoff Student");
        user.setPassword("encoded");
        user.setRoles(Set.of("ROLE_USER"));
        user = userAccountRepository.save(user);

        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setContent("student source detail ".repeat(30));
        report.setIntent(IntentType.RISK);
        report.setEmotion(EmotionLabel.HIGH_RISK);
        report.setEmotionScore(4.0);
        report.setRiskLevel(RiskLevel.HIGH);
        report.setConfidence(0.95);
        report.setSummary("Assessment summary");
        report = reportRepository.save(report);

        var handoff = counselorHandoffSummaryService.forStaff(report.getId());

        assertThat(handoff.reportId()).isEqualTo(report.getId());
        assertThat(handoff.summary())
                .contains("Handoff Student", "HIGH", "Assessment summary")
                .doesNotContain("{{report_id}}", "{{content_excerpt}}", "{{next_steps}}");
        assertThat(handoff.summary()).contains("student source detail");
        assertThat(handoff.summary().length()).isLessThan(900);
    }

    @Test
    void riskCaseCreationClaimAndNoteAppendUseFixedServiceAuditIdentity() {
        UserAccount user = new UserAccount();
        user.setUsername("case-workflow-" + UUID.randomUUID());
        user.setDisplayName("Case Workflow Student");
        user.setPassword("encoded");
        user.setRoles(Set.of("ROLE_USER"));
        user = userAccountRepository.save(user);

        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setContent("case workflow source");
        report.setIntent(IntentType.CONSULT);
        report.setEmotion(EmotionLabel.ANXIETY);
        report.setEmotionScore(2.5);
        report.setRiskLevel(RiskLevel.MEDIUM);
        report.setConfidence(0.84);
        report = reportRepository.save(report);

        RiskCase created = riskCaseService.createOrReuse(report.getId());
        RiskCase reused = riskCaseService.createOrReuse(report.getId());
        String configuredStaff = properties.getMcp().getEmail().getRecipients().get(0);
        RiskCase claimed = riskCaseService.claim(created.getId(), configuredStaff);
        RiskCaseNote note = riskCaseService.appendNote(created.getId(), "安排辅导员在下个工作日联系学生。");

        assertThat(reused.getId()).isEqualTo(created.getId());
        assertThat(claimed.getAssignedTo()).isEqualTo(configuredStaff);
        assertThat(claimed.getCreatedBy()).isEqualTo(ToolAuditRecord.SERVICE_ACTOR);
        assertThat(note.getRiskCase().getId()).isEqualTo(created.getId());
        assertThat(note.getAuthor()).isEqualTo(ToolAuditRecord.SERVICE_ACTOR);
        assertThat(riskCaseRepository.findByReport_Id(report.getId())).isPresent();
        assertThat(riskCaseNoteRepository.count()).isGreaterThan(0);
    }
}
