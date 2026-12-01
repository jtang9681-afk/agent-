package com.heartharbor.agent.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.heartharbor.agent.domain.McpInvocationAudit;
import com.heartharbor.agent.repository.McpInvocationAuditRepository;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class McpInvocationAuditServiceTests {
    @Test
    void staleAttemptCannotFinishANewerLease() {
        McpInvocationAuditRepository audits = mock(McpInvocationAuditRepository.class);
        PsychologicalReportRepository reports = mock(PsychologicalReportRepository.class);
        McpInvocationAudit audit = new McpInvocationAudit();
        audit.setIdempotencyKey("key");
        audit.setStatus("RUNNING");
        audit.incrementAttempts();
        audit.incrementAttempts();
        when(audits.findLockedByIdempotencyKey("key")).thenReturn(Optional.of(audit));
        McpInvocationAuditService service = new McpInvocationAuditService(audits, reports);

        service.finish("key", 1, true, false, "late completion from expired lease");

        org.assertj.core.api.Assertions.assertThat(audit.getStatus()).isEqualTo("RUNNING");
        org.assertj.core.api.Assertions.assertThat(audit.getAttempts()).isEqualTo(2);
        verify(audits, never()).save(audit);
    }
}
