package com.heartharbor.agent.service;

import com.heartharbor.agent.domain.PsychologicalReport;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.dto.CounselorHandoffSummaryResponse;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import com.heartharbor.agent.service.agent.HeartHarborSkillRegistry;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Renders a factual counselor handoff from the reviewed assessment and bounded source excerpt. */
@Service
public class CounselorHandoffSummaryService {
    private static final int MAX_EXCERPT_CHARS = 240;
    private final PsychologicalReportRepository reports;
    private final HeartHarborSkillRegistry skills;

    public CounselorHandoffSummaryService(PsychologicalReportRepository reports, HeartHarborSkillRegistry skills) {
        this.reports = reports;
        this.skills = skills;
    }

    @Transactional(readOnly = true)
    public CounselorHandoffSummaryResponse forStaff(Long reportId) {
        PsychologicalReport report = reports.findById(reportId)
                .orElseThrow(() -> new IllegalArgumentException("Report not found"));
        String rendered = skills.handoffTemplate();
        if (rendered.isBlank()) throw new IllegalStateException("Counselor handoff skill is unavailable");
        String student = report.getUser() == null ? "未知" : report.getUser().getDisplayName();
        String summary = render(rendered, Map.of(
                "report_id", value(report.getId()),
                "student", value(student),
                "risk_level", value(report.getRiskLevel()),
                "emotion", value(report.getEmotion()),
                "confidence", "%.2f".formatted(report.getConfidence()),
                "summary", value(report.getSummary()),
                "next_steps", nextSteps(report.getRiskLevel()),
                "content_excerpt", excerpt(report.getContent())));
        return new CounselorHandoffSummaryResponse(report.getId(), summary, report.getCreatedAt());
    }

    private String render(String template, Map<String, String> values) {
        String result = template;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            result = result.replace("{{" + entry.getKey() + "}}", entry.getValue());
        }
        return result;
    }

    private String nextSteps(RiskLevel risk) {
        if (risk == RiskLevel.HIGH) return "尽快由合适的工作人员联系学生，确认其当前安全并协助连接现实支持资源。";
        if (risk == RiskLevel.MEDIUM) return "安排适当的辅导员跟进，了解学生近期状态和可用支持。";
        return "按常规支持流程跟进；如学生后续表达变化，应重新评估。";
    }

    private String excerpt(String content) {
        if (content == null || content.isBlank()) return "无可用原文摘录";
        String compact = content.replaceAll("\\s+", " ").trim();
        return compact.length() > MAX_EXCERPT_CHARS ? compact.substring(0, MAX_EXCERPT_CHARS) + "…" : compact;
    }

    private String value(Object value) { return value == null ? "未记录" : value.toString(); }
}
