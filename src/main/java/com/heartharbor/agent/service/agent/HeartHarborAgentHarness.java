package com.heartharbor.agent.service.agent;

import com.heartharbor.agent.domain.ChatSession;
import com.heartharbor.agent.domain.ChatMessage;
import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.MessageRole;
import com.heartharbor.agent.domain.PsychologicalReport;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.repository.ChatMessageRepository;
import com.heartharbor.agent.repository.ChatSessionRepository;
import com.heartharbor.agent.repository.PsychologicalReportRepository;
import com.heartharbor.agent.service.AgentRunTraceService;
import com.heartharbor.agent.service.PsychologyAssessment;
import com.heartharbor.agent.service.ToolOrchestrationService;
import com.heartharbor.agent.service.memory.ShortTermMemoryService;
import com.heartharbor.agent.service.memory.UserProfileMemoryService;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Coordinates an Agent run with ordered persistence, tracing, reporting and post-response tools. */
@Service
public class HeartHarborAgentHarness {
    private static final Logger log = LoggerFactory.getLogger(HeartHarborAgentHarness.class);

    private final AgentRuntimeService runtime;
    private final ChatMessageRepository messageRepository;
    private final ChatSessionRepository sessionRepository;
    private final PsychologicalReportRepository reportRepository;
    private final ShortTermMemoryService shortTermMemoryService;
    private final UserProfileMemoryService userProfileMemoryService;
    private final AgentRunTraceService traceService;
    private final ToolOrchestrationService toolOrchestrationService;

    public HeartHarborAgentHarness(
            AgentRuntimeService runtime,
            ChatMessageRepository messageRepository,
            ChatSessionRepository sessionRepository,
            PsychologicalReportRepository reportRepository,
            ShortTermMemoryService shortTermMemoryService,
            UserProfileMemoryService userProfileMemoryService,
            AgentRunTraceService traceService,
            ToolOrchestrationService toolOrchestrationService
    ) {
        this.runtime = runtime;
        this.messageRepository = messageRepository;
        this.sessionRepository = sessionRepository;
        this.reportRepository = reportRepository;
        this.shortTermMemoryService = shortTermMemoryService;
        this.userProfileMemoryService = userProfileMemoryService;
        this.traceService = traceService;
        this.toolOrchestrationService = toolOrchestrationService;
    }

    public Run run(UserAccount user, ChatSession session, String input, String modelInput) {
        Instant startedAt = Instant.now();
        AgentRunResult result = runtime.run(user, session, input, modelInput);
        Instant completedAt = Instant.now();
        if (!result.responseAccepted()
                || result.responseArtifactId() == null
                || !result.responseArtifactId().equals(result.reviewedResponseArtifactId())) {
            throw new IllegalStateException("No safety-reviewed response artifact is available.");
        }

        ChatMessage userMessage = saveMessage(user, session, MessageRole.USER, input);
        traceService.saveRun(user, session, userMessage, input, result, startedAt, completedAt);
        rememberUserProfile(user, session, input, result.memoryBrief());
        Long reportId = result.requiresReport()
                ? saveReport(user, session, input, result.intent(), result.assessment()).getId()
                : null;
        return new Run(result, startedAt, completedAt, reportId);
    }

    public void completeConversation(UserAccount user, ChatSession session, String assistantReply, Long reportId) {
        saveMessage(user, session, MessageRole.ASSISTANT, assistantReply);
        if (reportId != null) toolOrchestrationService.handleAsync(reportId);
    }

    private ChatMessage saveMessage(UserAccount user, ChatSession session, MessageRole role, String content) {
        ChatMessage message = new ChatMessage();
        message.setUser(user);
        message.setSession(session);
        message.setRole(role);
        message.setContent(content);
        messageRepository.save(message);
        session.touch();
        sessionRepository.save(session);
        shortTermMemoryService.append(session.getPublicId(), role, content);
        return message;
    }

    private void rememberUserProfile(UserAccount user, ChatSession session, String input, String memoryBrief) {
        try {
            userProfileMemoryService.rememberUserInput(user, session, input, memoryBrief);
        } catch (Exception exception) {
            log.debug("User profile memory update skipped: {}", exception.getMessage());
        }
    }

    private PsychologicalReport saveReport(
            UserAccount user,
            ChatSession session,
            String content,
            IntentType intent,
            PsychologyAssessment assessment
    ) {
        PsychologicalReport report = new PsychologicalReport();
        report.setUser(user);
        report.setSession(session);
        report.setContent(content);
        report.setIntent(intent);
        report.setEmotion(assessment.emotion());
        report.setEmotionScore(assessment.emotionScore());
        report.setRiskLevel(assessment.risk() == null ? RiskLevel.LOW : assessment.risk());
        report.setConfidence(assessment.confidence());
        report.setSummary(assessment.summary());
        return reportRepository.save(report);
    }

    public record Run(AgentRunResult result, Instant startedAt, Instant completedAt, Long reportId) { }
}
