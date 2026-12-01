package com.heartharbor.agent.service;

import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.PsychologicalReport;
import com.heartharbor.agent.domain.RiskCase;
import com.heartharbor.agent.domain.RiskCaseNote;
import com.heartharbor.agent.domain.RiskCaseStatus;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import com.heartharbor.agent.repository.RiskCaseNoteRepository;
import com.heartharbor.agent.repository.RiskCaseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Staff case workflow. Actor identity is always the authenticated internal MCP service, never caller supplied. */
@Service
public class RiskCaseService {
    private static final int MAX_NOTE_LENGTH = 2000;
    private final PsychologicalReportRepository reportRepository;
    private final RiskCaseRepository caseRepository;
    private final RiskCaseNoteRepository noteRepository;
    private final HeartHarborProperties properties;

    public RiskCaseService(
            PsychologicalReportRepository reportRepository,
            RiskCaseRepository caseRepository,
            RiskCaseNoteRepository noteRepository,
            HeartHarborProperties properties
    ) {
        this.reportRepository = reportRepository;
        this.caseRepository = caseRepository;
        this.noteRepository = noteRepository;
        this.properties = properties;
    }

    @Transactional
    public RiskCase createOrReuse(Long reportId) {
        PsychologicalReport report = reportRepository.findLockedById(reportId)
                .orElseThrow(() -> new IllegalArgumentException("Report not found"));
        if (report.getRiskLevel() != RiskLevel.MEDIUM && report.getRiskLevel() != RiskLevel.HIGH) {
            throw new IllegalArgumentException("Cases can only be created for MEDIUM or HIGH risk reports");
        }
        return caseRepository.findByReport_Id(reportId).orElseGet(() -> {
            RiskCase riskCase = new RiskCase();
            riskCase.setReport(report);
            return caseRepository.save(riskCase);
        });
    }

    @Transactional
    public RiskCase claim(Long caseId, String assignee) {
        String normalizedAssignee = assignee == null ? "" : assignee.trim();
        boolean configuredStaff = properties.getMcp().getEmail().getRecipients() != null
                && properties.getMcp().getEmail().getRecipients().stream()
                        .filter(java.util.Objects::nonNull)
                        .map(String::trim)
                        .anyMatch(value -> value.equalsIgnoreCase(normalizedAssignee));
        if (normalizedAssignee.isBlank() || !configuredStaff) {
            throw new IllegalArgumentException("Assignee must be a configured staff recipient");
        }
        RiskCase riskCase = caseRepository.findLockedById(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Risk case not found"));
        if (riskCase.getStatus() == RiskCaseStatus.CLOSED) {
            throw new IllegalStateException("Closed risk cases cannot be claimed");
        }
        if (riskCase.getAssignedTo() != null && !riskCase.getAssignedTo().equalsIgnoreCase(normalizedAssignee)) {
            throw new IllegalStateException("Risk case is already assigned to another staff member");
        }
        riskCase.setAssignedTo(normalizedAssignee);
        riskCase.setStatus(RiskCaseStatus.CLAIMED);
        return caseRepository.save(riskCase);
    }

    @Transactional
    public RiskCaseNote appendNote(Long caseId, String content) {
        RiskCase riskCase = caseRepository.findLockedById(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Risk case not found"));
        if (riskCase.getStatus() == RiskCaseStatus.CLOSED) {
            throw new IllegalStateException("Notes cannot be appended to a closed case");
        }
        String normalized = content == null ? "" : content.trim();
        if (normalized.isBlank() || normalized.length() > MAX_NOTE_LENGTH) {
            throw new IllegalArgumentException("Note must contain 1 to 2000 characters");
        }
        RiskCaseNote note = new RiskCaseNote();
        note.setRiskCase(riskCase);
        note.setContent(normalized);
        riskCase.recordServiceUpdate();
        caseRepository.save(riskCase);
        return noteRepository.save(note);
    }
}
