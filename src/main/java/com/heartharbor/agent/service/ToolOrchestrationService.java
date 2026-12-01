package com.heartharbor.agent.service;

import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.AlertRecord;
import com.heartharbor.agent.domain.PsychologicalReport;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.ToolStatus;
import com.heartharbor.agent.domain.ToolJobKind;
import com.heartharbor.agent.repository.AlertRecordRepository;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import com.heartharbor.agent.service.mcp.AlertNotifier;
import com.heartharbor.agent.service.mcp.ExcelReportWriter;
import com.heartharbor.agent.service.mcp.McpAlertNotifier;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
/**
 * 后台工具编排服务。
 *
 * <p>心理报告生成后，按“写 Excel -> 高风险发预警”的顺序执行工具链并持久化状态。</p>
 */
public class ToolOrchestrationService {

    private final ExcelReportWriter excelReportWriter;
    private final AlertNotifier alertNotifier;
    private final PsychologicalReportRepository reportRepository;
    private final AlertRecordRepository alertRecordRepository;
    private final HeartHarborProperties properties;
    private final ToolQueueService toolQueueService;
    private final DatabaseToolRateLimiter rateLimiter;
    private final RiskCaseService riskCaseService;

    public ToolOrchestrationService(
            ExcelReportWriter excelReportWriter,
            AlertNotifier alertNotifier,
            PsychologicalReportRepository reportRepository,
            AlertRecordRepository alertRecordRepository,
            HeartHarborProperties properties,
            ToolQueueService toolQueueService,
            DatabaseToolRateLimiter rateLimiter,
            RiskCaseService riskCaseService
    ) {
        this.excelReportWriter = excelReportWriter;
        this.alertNotifier = alertNotifier;
        this.reportRepository = reportRepository;
        this.alertRecordRepository = alertRecordRepository;
        this.properties = properties;
        this.toolQueueService = toolQueueService;
        this.rateLimiter = rateLimiter;
        this.riskCaseService = riskCaseService;
    }

    public void handleAsync(Long reportId) {
        toolQueueService.enqueue(reportId);
    }

    @Transactional
    public boolean executeJob(ToolJobKind kind, Long reportId) {
        PsychologicalReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new IllegalArgumentException("Report not found: " + reportId));
        if (kind == ToolJobKind.EXCEL_REPORT) {
            boolean succeeded = writeExcel(report);
            reportRepository.save(report);
            return succeeded;
        }
        if (kind == ToolJobKind.CASE_CREATE) {
            riskCaseService.createOrReuse(reportId);
            return true;
        }
        boolean succeeded = sendAlerts(report);
        reportRepository.save(report);
        return succeeded;
    }

    @Transactional
    public void handle(Long reportId) {
        handleInTransaction(reportId);
    }

    private void handleInTransaction(Long reportId) {
        PsychologicalReport managedReport = reportRepository.findById(reportId)
                .orElseThrow(() -> new IllegalArgumentException("Report not found: " + reportId));
        writeExcel(managedReport);
        // 只有 Excel 写入成功且风险等级为 HIGH，才进入预警通知，和文档中的工具链顺序保持一致。
        if (managedReport.getRiskLevel() == RiskLevel.HIGH && managedReport.getExcelStatus() == ToolStatus.SUCCESS) {
            sendAlerts(managedReport);
        }
        reportRepository.save(managedReport);
    }

    private boolean writeExcel(PsychologicalReport report) {
        try {
            excelReportWriter.write(report);
            report.setExcelStatus(ToolStatus.SUCCESS);
            return true;
        } catch (Exception exception) {
            report.setExcelStatus(ToolStatus.FAILED);
            report.setToolError(shorten(exception.getMessage()));
            return false;
        }
    }

    private boolean sendAlerts(PsychologicalReport report) {
        List<String> recipients = properties.getMcp().getEmail().getRecipients() == null
                ? List.of()
                : properties.getMcp().getEmail().getRecipients().stream()
                        .filter(recipient -> recipient != null)
                        .map(String::trim)
                        .filter(recipient -> !recipient.isBlank())
                        .distinct()
                        .toList();
        if (recipients.isEmpty()) {
            report.setEmailStatus(ToolStatus.FAILED);
            report.setToolError("No alert recipients are configured");
            return false;
        }
        boolean allSuccess = true;
        for (String recipient : recipients) {
            AlertRecord alertRecord = alertRecordRepository.findByReport_IdAndRecipient(report.getId(), recipient)
                    .orElseGet(() -> {
                        AlertRecord created = new AlertRecord();
                        created.setReport(report);
                        created.setRecipient(recipient);
                        return alertRecordRepository.save(created);
                    });
            if (alertRecord.getStatus() == ToolStatus.SUCCESS) {
                continue;
            }

            boolean sent = false;
            int maxAttempts = Math.max(1, properties.getMcp().getEmail().getMaxRetries() + 1);
            // 每个收件人独立重试和落库，管理员后台可以看到每封通知的最终状态。
            for (int attempt = 0; attempt < maxAttempts && !sent; attempt++) {
                try {
                    alertRecord.incrementAttempts();
                    // MCP mode enforces the shared rate limit at the tool execution server,
                    // avoiding double-counting when this client connects to the local MCP server.
                    if (!(alertNotifier instanceof McpAlertNotifier)) {
                        DatabaseToolRateLimiter.Admission admission = rateLimiter.tryAcquireAlertEmail();
                        if (!admission.allowed()) {
                            alertRecord.setStatus(ToolStatus.FAILED);
                            alertRecord.setErrorMessage("Global alert rate limit reached; retry after %d seconds"
                                    .formatted(admission.retryAfterSeconds()));
                            break;
                        }
                    }
                    alertNotifier.notify(alertRecord, report);
                    alertRecord.setStatus(ToolStatus.SUCCESS);
                    sent = true;
                } catch (Exception exception) {
                    alertRecord.setStatus(ToolStatus.FAILED);
                    alertRecord.setErrorMessage(shorten(exception.getMessage()));
                }
            }
            alertRecordRepository.save(alertRecord);
            allSuccess = allSuccess && sent;
        }
        report.setEmailStatus(allSuccess ? ToolStatus.SUCCESS : ToolStatus.FAILED);
        return allSuccess;
    }

    private String shorten(String message) {
        if (message == null) {
            return "";
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }
}
