package com.heartharbor.agent.dto;

import com.heartharbor.agent.domain.AgentRunTrace;
import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.service.agent.AgentName;
import java.time.Instant;
import java.util.List;

/**
 * 管理员查看 agent run trace 详情的响应体。
 */
public record AgentRunTraceResponse(
        String traceId,
        String sessionId,
        Long userId,
        String username,
        String displayName,
        Long triggerMessageId,
        String input,
        IntentType intent,
        RiskLevel riskLevel,
        String memoryBrief,
        String knowledgeQuery,
        String responsePlan,
        AgentName responseAgent,
        int stepCount,
        Instant startedAt,
        Instant completedAt,
        String coordinatorStatus,
        String scheduledTasks,
        String responseArtifactId,
        String reviewedResponseArtifactId,
        boolean responseAccepted,
        boolean budgetExhausted,
        List<AgentRunTraceStepResponse> steps
) {
    public static AgentRunTraceResponse from(AgentRunTrace trace) {
        return new AgentRunTraceResponse(
                trace.getTraceId(),
                trace.getSession().getPublicId(),
                trace.getUser().getId(),
                trace.getUser().getUsername(),
                trace.getUser().getDisplayName(),
                trace.getTriggerMessage() == null ? null : trace.getTriggerMessage().getId(),
                trace.getInput(),
                trace.getIntent(),
                trace.getRiskLevel(),
                trace.getMemoryBrief(),
                trace.getKnowledgeQuery(),
                trace.getResponsePlan(),
                trace.getResponseAgent(),
                trace.getStepCount(),
                trace.getStartedAt(),
                trace.getCompletedAt(),
                trace.getCoordinatorStatus(),
                trace.getScheduledTasks(),
                trace.getResponseArtifactId(),
                trace.getReviewedResponseArtifactId(),
                trace.isResponseAccepted(),
                trace.isBudgetExhausted(),
                trace.getSteps().stream()
                        .map(AgentRunTraceStepResponse::from)
                        .toList());
    }
}
