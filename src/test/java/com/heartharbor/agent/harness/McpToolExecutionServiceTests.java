package com.heartharbor.agent.harness;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.EmotionLabel;
import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.PsychologicalReport;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import com.heartharbor.agent.service.DatabaseToolRateLimiter;
import com.heartharbor.agent.service.McpInvocationAuditService;
import com.heartharbor.agent.service.RiskCaseService;
import com.heartharbor.agent.service.mcp.McpToolExecutionService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailSendException;

import static org.mockito.Mockito.when;

class McpToolExecutionServiceTests {
    @Test
    void directMcpAlertRejectsNonHighRiskInput() {
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getMcp().getEmail().setRecipients(java.util.List.of("counselor@example.com"));
        PsychologicalReport report = report(RiskLevel.MEDIUM);
        PsychologicalReportRepository reports = mock(PsychologicalReportRepository.class);
        when(reports.findWithUserAndSessionById(7L)).thenReturn(Optional.of(report));
        McpInvocationAuditService auditService = auditService();
        McpToolExecutionService service = new McpToolExecutionService(
                mock(JavaMailSender.class), properties, mock(RiskCaseService.class), reports,
                mock(DatabaseToolRateLimiter.class), auditService);

        assertThatThrownBy(() -> service.sendRiskAlert("counselor@example.com", 7L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HIGH-risk");
    }

    @Test
    void directMcpAlertRejectsRecipientOutsideServerAllowList() {
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getMcp().getEmail().setRecipients(java.util.List.of("counselor@example.com"));
        PsychologicalReportRepository reports = mock(PsychologicalReportRepository.class);
        when(reports.findWithUserAndSessionById(7L)).thenReturn(Optional.of(report(RiskLevel.HIGH)));
        McpInvocationAuditService auditService = auditService();
        McpToolExecutionService service = new McpToolExecutionService(
                mock(JavaMailSender.class), properties, mock(RiskCaseService.class), reports,
                mock(DatabaseToolRateLimiter.class), auditService);

        assertThatThrownBy(() -> service.sendRiskAlert("attacker@example.com", 7L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("allow-list");
    }

    @Test
    void directMcpAlertUsesPersistedReportAndSharedRateLimit() {
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getMcp().getEmail().setRecipients(java.util.List.of("counselor@example.com"));
        properties.getMcp().getEmail().setMcpServerDeliveryMode("smtp");
        PsychologicalReportRepository reports = mock(PsychologicalReportRepository.class);
        when(reports.findWithUserAndSessionById(7L)).thenReturn(Optional.of(report(RiskLevel.HIGH)));
        DatabaseToolRateLimiter rateLimiter = mock(DatabaseToolRateLimiter.class);
        when(rateLimiter.tryAcquireAlertEmail()).thenReturn(new DatabaseToolRateLimiter.Admission(true, 0));
        McpInvocationAuditService auditService = auditService();
        JavaMailSender mailSender = mock(JavaMailSender.class);
        McpToolExecutionService service = new McpToolExecutionService(
                mailSender, properties, mock(RiskCaseService.class), reports, rateLimiter, auditService);

        service.sendRiskAlert("counselor@example.com", 7L);

        ArgumentCaptor<SimpleMailMessage> message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(message.capture());
        assertThat(message.getValue().getText()).contains("persisted conversation", "persisted summary");
        verify(rateLimiter).tryAcquireAlertEmail();
    }

    @Test
    void directMcpAlertDoesNotSendWhenSharedRateLimitRejects() {
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getMcp().getEmail().setRecipients(java.util.List.of("counselor@example.com"));
        properties.getMcp().getEmail().setMcpServerDeliveryMode("smtp");
        PsychologicalReportRepository reports = mock(PsychologicalReportRepository.class);
        when(reports.findWithUserAndSessionById(7L)).thenReturn(Optional.of(report(RiskLevel.HIGH)));
        DatabaseToolRateLimiter rateLimiter = mock(DatabaseToolRateLimiter.class);
        when(rateLimiter.tryAcquireAlertEmail()).thenReturn(new DatabaseToolRateLimiter.Admission(false, 12));
        McpInvocationAuditService auditService = auditService();
        JavaMailSender mailSender = mock(JavaMailSender.class);
        McpToolExecutionService service = new McpToolExecutionService(
                mailSender, properties, mock(RiskCaseService.class), reports, rateLimiter, auditService);

        assertThatThrownBy(() -> service.sendRiskAlert("counselor@example.com", 7L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("retry after 12 seconds");
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void directMcpAlertSuppressesDuplicateAfterSuccessfulDelivery() {
        HeartHarborProperties properties = new HeartHarborProperties();
        PsychologicalReportRepository reports = mock(PsychologicalReportRepository.class);
        when(reports.findWithUserAndSessionById(7L)).thenReturn(Optional.of(report(RiskLevel.HIGH)));
        McpInvocationAuditService auditService = mock(McpInvocationAuditService.class);
        when(auditService.beginAlert(7L, "counselor@example.com"))
                .thenReturn(new McpInvocationAuditService.Admission("key", 1,
                        McpInvocationAuditService.Decision.ALREADY_SUCCEEDED));
        McpToolExecutionService service = new McpToolExecutionService(
                mock(JavaMailSender.class), properties, mock(RiskCaseService.class), reports,
                mock(DatabaseToolRateLimiter.class), auditService);

        assertThat(service.sendRiskAlert("counselor@example.com", 7L)).contains("already sent");
        verify(auditService, never()).finish(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void directMcpAlertPersistsFailureStateForRetry() {
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getMcp().getEmail().setRecipients(java.util.List.of("counselor@example.com"));
        properties.getMcp().getEmail().setMcpServerDeliveryMode("smtp");
        PsychologicalReportRepository reports = mock(PsychologicalReportRepository.class);
        when(reports.findWithUserAndSessionById(7L)).thenReturn(Optional.of(report(RiskLevel.HIGH)));
        DatabaseToolRateLimiter rateLimiter = mock(DatabaseToolRateLimiter.class);
        when(rateLimiter.tryAcquireAlertEmail()).thenReturn(new DatabaseToolRateLimiter.Admission(true, 0));
        McpInvocationAuditService auditService = auditService();
        JavaMailSender mailSender = mock(JavaMailSender.class);
        org.mockito.Mockito.doThrow(new MailSendException("smtp unavailable"))
                .when(mailSender).send(any(SimpleMailMessage.class));
        McpToolExecutionService service = new McpToolExecutionService(
                mailSender, properties, mock(RiskCaseService.class), reports,
                rateLimiter, auditService);

        assertThatThrownBy(() -> service.sendRiskAlert("counselor@example.com", 7L))
                .isInstanceOf(MailSendException.class);
        verify(auditService).finish("test-idempotency-key", 1, false, false, "smtp unavailable");
    }

    private McpInvocationAuditService auditService() {
        McpInvocationAuditService auditService = mock(McpInvocationAuditService.class);
        when(auditService.beginAlert(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(new McpInvocationAuditService.Admission("test-idempotency-key", 1,
                        McpInvocationAuditService.Decision.EXECUTE));
        return auditService;
    }

    private PsychologicalReport report(RiskLevel riskLevel) {
        UserAccount user = new UserAccount();
        user.setUsername("student");
        user.setDisplayName("Student");
        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setContent("persisted conversation");
        report.setIntent(IntentType.RISK);
        report.setEmotion(EmotionLabel.HIGH_RISK);
        report.setEmotionScore(4.0);
        report.setRiskLevel(riskLevel);
        report.setConfidence(0.9);
        report.setSummary("persisted summary");
        return report;
    }
}
