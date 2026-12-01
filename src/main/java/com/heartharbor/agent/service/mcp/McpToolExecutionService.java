package com.heartharbor.agent.service.mcp;

import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.PsychologicalReport;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import com.heartharbor.agent.service.DatabaseToolRateLimiter;
import com.heartharbor.agent.service.McpInvocationAuditService;
import com.heartharbor.agent.service.RiskCaseService;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class McpToolExecutionService {

    private static final Logger logger = LoggerFactory.getLogger(McpToolExecutionService.class);

    private final Path excelPath;
    private final Object excelLock = new Object();
    private final JavaMailSender mailSender;
    private final HeartHarborProperties properties;
    private final RiskCaseService riskCaseService;
    private final PsychologicalReportRepository reportRepository;
    private final DatabaseToolRateLimiter rateLimiter;
    private final McpInvocationAuditService invocationAuditService;

    public McpToolExecutionService(
            JavaMailSender mailSender,
            HeartHarborProperties properties,
            RiskCaseService riskCaseService,
            PsychologicalReportRepository reportRepository,
            DatabaseToolRateLimiter rateLimiter,
            McpInvocationAuditService invocationAuditService
    ) {
        this.mailSender = mailSender;
        this.properties = properties;
        this.riskCaseService = riskCaseService;
        this.reportRepository = reportRepository;
        this.rateLimiter = rateLimiter;
        this.invocationAuditService = invocationAuditService;
        this.excelPath = Path.of(properties.getMcp().getExcel().getLocalPath());
    }

    public String createRiskCase(Long reportId) {
        var riskCase = riskCaseService.createOrReuse(reportId);
        return "Risk case created or reused: " + riskCase.getId();
    }

    public String claimRiskCase(Long caseId, String assignee) {
        var riskCase = riskCaseService.claim(caseId, assignee);
        return "Risk case claimed: " + riskCase.getId();
    }

    public String appendRiskCaseNote(Long caseId, String note) {
        var saved = riskCaseService.appendNote(caseId, note);
        return "Risk case note appended: " + saved.getId();
    }

    public String writeExcelReport(
            Long reportId,
            Long userId,
            String username,
            String sessionId,
            String intent,
            String emotion,
            double emotionScore,
            String riskLevel,
            double confidence,
            String summary,
            String content,
            String createdAt
    ) {
        synchronized (excelLock) {
            try {
                if (excelPath.getParent() != null) {
                    Files.createDirectories(excelPath.getParent());
                }
                Workbook workbook = openWorkbook();
                Sheet sheet = workbook.getNumberOfSheets() == 0
                        ? workbook.createSheet("reports")
                        : workbook.getSheetAt(0);
                if (sheet.getPhysicalNumberOfRows() == 0) {
                    writeHeader(sheet.createRow(0));
                }
                Row row = sheet.createRow(sheet.getLastRowNum() + 1);
                cell(row, 0).setCellValue(nullSafe(reportId));
                cell(row, 1).setCellValue(nullSafe(userId));
                cell(row, 2).setCellValue(nullSafe(username));
                cell(row, 3).setCellValue(nullSafe(sessionId));
                cell(row, 4).setCellValue(nullSafe(intent));
                cell(row, 5).setCellValue(nullSafe(emotion));
                cell(row, 6).setCellValue(emotionScore);
                cell(row, 7).setCellValue(nullSafe(riskLevel));
                cell(row, 8).setCellValue(confidence);
                cell(row, 9).setCellValue(nullSafe(summary));
                cell(row, 10).setCellValue(nullSafe(content));
                cell(row, 11).setCellValue(nullSafe(createdAt));
                for (int i = 0; i < 12; i++) {
                    sheet.autoSizeColumn(i);
                }
                try (OutputStream outputStream = Files.newOutputStream(excelPath)) {
                    workbook.write(outputStream);
                }
                workbook.close();
                return "Excel report written: " + reportId;
            } catch (Exception exception) {
                throw new IllegalStateException("Failed to write report through MCP tool", exception);
            }
        }
    }

    public String sendRiskAlert(String recipient, Long reportId) {
        PsychologicalReport report = reportRepository.findWithUserAndSessionById(reportId)
                .orElseThrow(() -> new IllegalArgumentException("Psychological report not found"));
        McpInvocationAuditService.Admission audit = invocationAuditService.beginAlert(reportId, recipient);
        if (audit.decision() == McpInvocationAuditService.Decision.ALREADY_SUCCEEDED) {
            return "Risk alert already sent: " + reportId;
        }
        if (audit.decision() == McpInvocationAuditService.Decision.ALREADY_RUNNING) {
            throw new IllegalStateException("Risk alert is already being processed");
        }
        if (report.getRiskLevel() != RiskLevel.HIGH) {
            invocationAuditService.finish(audit.idempotencyKey(), audit.attempt(), false, true, "risk level is not HIGH");
            throw new IllegalArgumentException("Risk alerts are restricted to HIGH-risk reports");
        }
        boolean configuredRecipient = properties.getMcp().getEmail().getRecipients() != null
                && properties.getMcp().getEmail().getRecipients().stream()
                        .filter(java.util.Objects::nonNull)
                        .map(String::trim)
                        .anyMatch(configured -> configured.equalsIgnoreCase(nullSafe(recipient).trim()));
        if (!configuredRecipient) {
            invocationAuditService.finish(audit.idempotencyKey(), audit.attempt(), false, true,
                    "recipient is not in the server allow-list");
            throw new IllegalArgumentException("Alert recipient is not in the server allow-list");
        }
        DatabaseToolRateLimiter.Admission admission = rateLimiter.tryAcquireAlertEmail();
        if (!admission.allowed()) {
            invocationAuditService.finish(audit.idempotencyKey(), audit.attempt(), false, false, "global alert rate limit reached");
            throw new IllegalStateException("Global alert rate limit reached; retry after %d seconds"
                    .formatted(admission.retryAfterSeconds()));
        }
        Long reportUserId = report.getUser().getId();
        String username = report.getUser().getUsername();
        String displayName = report.getUser().getDisplayName();
        String riskLevel = report.getRiskLevel().name();
        String emotion = report.getEmotion().name();
        double emotionScore = report.getEmotionScore();
        String summary = report.getSummary();
        String content = report.getContent();
        if ("log".equalsIgnoreCase(properties.getMcp().getEmail().getMcpServerDeliveryMode())) {
            logger.warn(
                    "MCP risk alert recipient={} reportId={} userId={} username={} riskLevel={} summary={}",
                    recipient, reportId, reportUserId, username, riskLevel, summary);
            invocationAuditService.finish(audit.idempotencyKey(), audit.attempt(), true, false, "alert logged");
            return "Risk alert logged: " + reportId;
        }

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(properties.getMcp().getEmail().getFrom());
            message.setTo(recipient);
            message.setSubject("【高危心理预警】学生用户 %s 存在高风险信号".formatted(username));
            message.setText("""
                系统在对话中监测到 1 名学生出现高风险心理状态，请及时关注并干预。

                【预警信息如下】
                报告ID：%s
                用户ID：%s
                学生：%s
                对话内容：%s
                情绪判定：%s
                综合情绪得分：%.2f
                风险等级：%s
                判断摘要：%s
                发送时间：%s

                """.formatted(
                reportId,
                reportUserId,
                nullSafe(displayName),
                nullSafe(content),
                nullSafe(emotion),
                emotionScore,
                nullSafe(riskLevel),
                nullSafe(summary),
                    Instant.now()));
            mailSender.send(message);
            invocationAuditService.finish(audit.idempotencyKey(), audit.attempt(), true, false, "alert sent");
            return "Risk alert sent: " + reportId;
        } catch (RuntimeException exception) {
            invocationAuditService.finish(audit.idempotencyKey(), audit.attempt(), false, false, exception.getMessage());
            throw exception;
        }
    }

    private Workbook openWorkbook() throws Exception {
        if (!Files.exists(excelPath)) {
            return new XSSFWorkbook();
        }
        try (InputStream inputStream = Files.newInputStream(excelPath)) {
            return WorkbookFactory.create(inputStream);
        }
    }

    private void writeHeader(Row row) {
        String[] headers = {
                "报告ID", "用户ID", "账号", "会话ID", "意图", "情绪标签", "情绪总分",
                "风险等级", "置信度", "判断摘要", "对话内容", "对话时间"
        };
        for (int i = 0; i < headers.length; i++) {
            cell(row, i).setCellValue(headers[i]);
        }
    }

    private Cell cell(Row row, int index) {
        return row.createCell(index);
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private long nullSafe(Long value) {
        return value == null ? 0L : value;
    }
}
