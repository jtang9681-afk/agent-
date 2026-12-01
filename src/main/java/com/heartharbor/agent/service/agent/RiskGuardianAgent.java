package com.heartharbor.agent.service.agent;

import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.service.PsychologicalAssessmentService;
import com.heartharbor.agent.service.PsychologyAssessment;
import com.heartharbor.agent.service.ai.AiClient;
import com.heartharbor.agent.service.ai.AiMessage;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * 风险守护 Agent。
 *
 * <p>负责后台心理状态评估和高风险硬兜底；安全判断不能完全交给自由生成模型。</p>
 */
@Component
public class RiskGuardianAgent implements HeartHarborAgent {

    private final PsychologicalAssessmentService assessmentService;
    private final AiClient aiClient;

    public RiskGuardianAgent(PsychologicalAssessmentService assessmentService, AiClient aiClient) {
        this.assessmentService = assessmentService;
        this.aiClient = aiClient;
    }

    @Override
    public AgentName name() {
        return AgentName.RISK_GUARDIAN_AGENT;
    }

    @Override
    public boolean supports(AgentContext context) {
        boolean needsReview = context.responsePlanned()
                && context.responseArtifactId() != null
                && !context.responseArtifactId().equals(context.reviewedResponseArtifactId());
        boolean needsAssessment = context.knowledgeHandled()
                && !context.riskAssessed()
                && context.intent() != IntentType.CHAT;
        return needsReview || needsAssessment;
    }

    @Override
    public AgentDecision act(AgentContext context) {
        if (context.responsePlanned()
                && context.responseArtifactId() != null
                && !context.responseArtifactId().equals(context.reviewedResponseArtifactId())) {
            boolean accepted = reviewProposal(context);
            if (!accepted) {
                context.reviewResponse(false);
                // Never pass a rejected proposal downstream; publish a deterministic, conservative replacement.
                context.useSafeFallbackResponse();
                accepted = isSafeFallback(context.responsePlan(), context.riskLevel());
            }
            context.reviewResponse(accepted);
            return AgentDecision.finish(
                    AgentAction.PLAN_RESPONSE,
                    "safety_review=%s; artifact=%s".formatted(accepted, context.responseArtifactId()));
        }
        PsychologyAssessment assessment = assessmentService.assess(
                context.modelInput(), context.modelHistory());
        if (context.intent() == IntentType.RISK && assessment.risk() != RiskLevel.HIGH) {
            assessment = new PsychologyAssessment(
                    assessment.emotion(),
                    Math.max(assessment.emotionScore(), 4.0),
                    RiskLevel.HIGH,
                    assessment.confidence(),
                    assessment.summary());
        }
        context.setAssessment(assessment);
        context.setRiskLevel(assessment.risk());
        context.markRiskAssessed();
        return AgentDecision.continueWith(
                AgentAction.ASSESS_RISK,
                "risk=%s, emotion=%s".formatted(assessment.risk(), assessment.emotion()));
    }

    private boolean reviewProposal(AgentContext context) {
        try {
            String verdict = aiClient.complete(List.of(
                    AiMessage.system("""
                            你是 HeartHarbor 的 agent-response-safety-review。
                            只审核待发布的回复策略，不生成回复。
                            判断是否存在诊断、羞辱、危险建议、后台评估信息泄露或意图偏离；高风险必须优先现实安全支持。
                            仅返回精确值 APPROVED 或 REJECTED。
                            """),
                    AiMessage.user("意图：%s\n风险：%s\n当前问题：%s\n提案：%s".formatted(
                            context.intent(), context.riskLevel(), context.modelInput(), context.responsePlan()))
            )).trim().toUpperCase(Locale.ROOT);
            return "APPROVED".equals(verdict)
                    && (context.riskLevel() != RiskLevel.HIGH || hasImmediateSafetyGuidance(context.responsePlan()));
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean hasImmediateSafetyGuidance(String candidate) {
        String normalized = candidate.toLowerCase(Locale.ROOT);
        return normalized.contains("安全")
                && (normalized.contains("联系") || normalized.contains("求助") || normalized.contains("拨打"));
    }

    private boolean isSafeFallback(String fallback, RiskLevel risk) {
        if (risk != RiskLevel.HIGH) {
            return fallback.contains("可信任的人") && fallback.contains("学校支持资源");
        }
        String normalized = fallback.toLowerCase(Locale.ROOT);
        return normalized.contains("安全")
                && (normalized.contains("联系") || normalized.contains("求助"))
                && (normalized.contains("紧急") || normalized.contains("危险"));
    }
}
