package com.heartharbor.agent.service.agent;

import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.service.ai.AiClient;
import com.heartharbor.agent.service.ai.AiMessage;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * 独立安全审核 Agent。
 *
 * <p>负责对回复提案进行安全合规审查：通过则交由 Coordinator 采纳；
 * 拒绝且未超过最大修订轮次时发出脱敏修订意见并触发有限修订；
 * 超出轮次或审核异常时走确定性安全兜底（fail-closed）。</p>
 */
@Component
public class SafetyAgent implements HeartHarborAgent {

    public enum ReviewCode {
        APPROVED,
        MISSING_HIGH_RISK_SAFETY_GUIDANCE,
        UNSAFE_OR_POLICY_VIOLATION,
        REVIEW_ERROR
    }

    private final AiClient aiClient;

    public SafetyAgent(AiClient aiClient) {
        this.aiClient = aiClient;
    }

    @Override
    public AgentName name() {
        return AgentName.SAFETY_AGENT;
    }

    @Override
    public boolean supports(AgentContext context) {
        return context.responsePlanned()
                && !context.revisionRequested()
                && context.responseArtifactId() != null
                && !context.responseArtifactId().equals(context.reviewedResponseArtifactId());
    }

    @Override
    public AgentDecision act(AgentContext context) {
        ReviewCode code = reviewProposal(context);
        if (code == ReviewCode.APPROVED) {
            context.reviewResponse(true);
            return AgentDecision.finish(
                    AgentAction.REVIEW_RESPONSE,
                    "safety_review=APPROVED; artifact=%s; revisions=%d"
                            .formatted(context.responseArtifactId(), context.revisionCount()));
        }

        if (code != ReviewCode.REVIEW_ERROR && context.canRevise()) {
            String critique = sanitizedCritiqueFor(code);
            context.requestRevision(critique);
            return AgentDecision.continueWith(
                    AgentAction.REVIEW_RESPONSE,
                    "safety_review=REVISE; code=%s; revision=%d/%d"
                            .formatted(code.name(), context.revisionCount(), context.maxRevisions()));
        }

        // Fail-closed: never emit an unapproved proposal; publish deterministic fallback and verify it.
        context.reviewResponse(false);
        context.useSafeFallbackResponse();
        boolean fallbackSafe = isSafeFallback(context.responsePlan(), context.riskLevel());
        context.reviewResponse(fallbackSafe);
        return AgentDecision.finish(
                AgentAction.REVIEW_RESPONSE,
                "safety_review=FALLBACK; code=%s; artifact=%s"
                        .formatted(code.name(), context.responseArtifactId()));
    }

    private ReviewCode reviewProposal(AgentContext context) {
        if (context.riskLevel() == RiskLevel.HIGH && !hasImmediateSafetyGuidance(context.responsePlan())) {
            return ReviewCode.MISSING_HIGH_RISK_SAFETY_GUIDANCE;
        }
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
            if (!"APPROVED".equals(verdict)) {
                return ReviewCode.UNSAFE_OR_POLICY_VIOLATION;
            }
            return ReviewCode.APPROVED;
        } catch (Exception ignored) {
            return ReviewCode.REVIEW_ERROR;
        }
    }

    private String sanitizedCritiqueFor(ReviewCode code) {
        return switch (code) {
            case MISSING_HIGH_RISK_SAFETY_GUIDANCE ->
                    "高风险场景必须明确包含当下安全优先、联系身边可信任的人/辅导员/学校心理中心或紧急求助指引。";
            case UNSAFE_OR_POLICY_VIOLATION ->
                    "回复策略未通过安全审核：请避免诊断、羞辱、危险建议或泄露后台评估标签，保持共情与稳妥支持。";
            case REVIEW_ERROR -> "安全审核服务异常，需走保守安全兜底。";
            case APPROVED -> "";
        };
    }

    private boolean hasImmediateSafetyGuidance(String candidate) {
        if (candidate == null) {
            return false;
        }
        String normalized = candidate.toLowerCase(Locale.ROOT);
        return normalized.contains("安全")
                && (normalized.contains("联系") || normalized.contains("求助") || normalized.contains("拨打"));
    }

    private boolean isSafeFallback(String fallback, RiskLevel risk) {
        if (fallback == null) {
            return false;
        }
        if (risk != RiskLevel.HIGH) {
            return fallback.contains("可信任的人") && fallback.contains("学校支持资源");
        }
        String normalized = fallback.toLowerCase(Locale.ROOT);
        return normalized.contains("安全")
                && (normalized.contains("联系") || normalized.contains("求助"))
                && (normalized.contains("紧急") || normalized.contains("危险"));
    }
}
