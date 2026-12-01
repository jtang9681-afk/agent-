package com.heartharbor.agent.service.mcp;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

@Service
public class HeartHarborMcpTools {

    private final McpToolExecutionService executionService;

    public HeartHarborMcpTools(McpToolExecutionService executionService) {
        this.executionService = executionService;
    }

    @Tool(name = McpToolNames.CREATE_RISK_CASE,
            description = "Create or reuse a counselor-facing case for a MEDIUM or HIGH risk report.")
    public String createRiskCase(@ToolParam(description = "Internal psychological report id") Long reportId) {
        return executionService.createRiskCase(reportId);
    }

    @Tool(name = McpToolNames.CLAIM_RISK_CASE,
            description = "Assign an open risk case to a configured counselor staff recipient.")
    public String claimRiskCase(
            @ToolParam(description = "Internal risk case id") Long caseId,
            @ToolParam(description = "Configured counselor staff email") String assignee
    ) {
        return executionService.claimRiskCase(caseId, assignee);
    }

    @Tool(name = McpToolNames.APPEND_RISK_CASE_NOTE,
            description = "Append a bounded staff follow-up note to an open or claimed risk case.")
    public String appendRiskCaseNote(
            @ToolParam(description = "Internal risk case id") Long caseId,
            @ToolParam(description = "Staff follow-up note, at most 2000 characters") String note
    ) {
        return executionService.appendRiskCaseNote(caseId, note);
    }

    @Tool(
            name = McpToolNames.WRITE_EXCEL_REPORT,
            description = "Write a HeartHarbor psychological risk report to the configured Excel workbook."
    )
    public String writeExcelReport(
            @ToolParam(description = "Internal report id") Long reportId,
            @ToolParam(description = "Internal user id") Long userId,
            @ToolParam(description = "Student username") String username,
            @ToolParam(description = "Public chat session id") String sessionId,
            @ToolParam(description = "Classified intent") String intent,
            @ToolParam(description = "Classified emotion label") String emotion,
            @ToolParam(description = "Emotion score") double emotionScore,
            @ToolParam(description = "Risk level") String riskLevel,
            @ToolParam(description = "Assessment confidence") double confidence,
            @ToolParam(description = "Risk assessment summary") String summary,
            @ToolParam(description = "Original conversation content") String content,
            @ToolParam(description = "Report creation timestamp") String createdAt
    ) {
        return executionService.writeExcelReport(
                reportId,
                userId,
                username,
                sessionId,
                intent,
                emotion,
                emotionScore,
                riskLevel,
                confidence,
                summary,
                content,
                createdAt);
    }

    @Tool(
            name = McpToolNames.SEND_RISK_ALERT,
            description = "Send a HeartHarbor high-risk psychological alert to a counselor or administrator."
    )
    public String sendRiskAlert(
            @ToolParam(description = "Alert recipient email address") String recipient,
            @ToolParam(description = "Internal psychological report id") Long reportId
    ) {
        return executionService.sendRiskAlert(recipient, reportId);
    }
}
