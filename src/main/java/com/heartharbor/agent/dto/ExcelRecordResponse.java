package com.heartharbor.agent.dto;

import com.heartharbor.agent.domain.EmotionLabel;
import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.PsychologicalReport;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.ToolStatus;
import java.time.Instant;

/**
 * 管理员后台 Excel 写入数据响应。
 */
public record ExcelRecordResponse(
        Long reportId,
        Long userId,
        String username,
        String sessionId,
        IntentType intent,
        EmotionLabel emotion,
        double emotionScore,
        RiskLevel riskLevel,
        double confidence,
        String summary,
        String content,
        ToolStatus excelStatus,
        Instant createdAt
) {
    public static ExcelRecordResponse from(PsychologicalReport report) {
        return new ExcelRecordResponse(
                report.getId(),
                report.getUser().getId(),
                report.getUser().getUsername(),
                report.getSession() == null ? null : report.getSession().getPublicId(),
                report.getIntent(),
                report.getEmotion(),
                report.getEmotionScore(),
                report.getRiskLevel(),
                report.getConfidence(),
                report.getSummary(),
                report.getContent(),
                report.getExcelStatus(),
                report.getCreatedAt());
    }
}
