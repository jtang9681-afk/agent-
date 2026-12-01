package com.heartharbor.agent.service.agent;

import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.service.ai.AiClient;
import com.heartharbor.agent.service.ai.AiMessage;
import com.heartharbor.agent.service.ai.PromptTemplates;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 心理支持 Agent。
 *
 * <p>处理咨询和风险场景，回复会结合 RAG 知识与 RiskGuardian 的后台评估结果。</p>
 */
@Component
public class CounselorAgent implements HeartHarborAgent {

    private final AiClient aiClient;
    private final HeartHarborSkillRegistry skillRegistry;

    public CounselorAgent(AiClient aiClient, HeartHarborSkillRegistry skillRegistry) {
        this.aiClient = aiClient;
        this.skillRegistry = skillRegistry;
    }

    @Override
    public AgentName name() {
        return AgentName.COUNSELOR_AGENT;
    }

    @Override
    public boolean supports(AgentContext context) {
        boolean initialPlan = !context.responsePlanned();
        boolean revision = context.revisionRequested() && context.responseAgent() == AgentName.COUNSELOR_AGENT;
        return context.riskAssessed()
                && context.intent() != IntentType.CHAT
                && (initialPlan || revision);
    }

    @Override
    public AgentDecision act(AgentContext context) {
        boolean revising = context.revisionRequested();
        context.setResponseAgent(AgentName.COUNSELOR_AGENT);
        String plan = planResponse(context, revising);
        context.setResponsePlan(plan);
        context.setResponseMessages(buildResponseMessages(context, plan));
        context.markResponsePlanned();
        if (revising) {
            context.completeRevision();
            return AgentDecision.continueWith(
                    AgentAction.REVISE_RESPONSE,
                    "revised support response proposal published for safety review; revision=%d"
                            .formatted(context.revisionCount()));
        }
        return AgentDecision.continueWith(
                AgentAction.PLAN_RESPONSE,
                "support response proposal published for safety review with risk=%s".formatted(context.riskLevel()));
    }

    private String planResponse(AgentContext context, boolean revising) {
        String revisionSection = revising
                ? "\n\n安全审核修订要求（第 %d 次修订，必须严格满足）：\n%s"
                        .formatted(context.revisionCount(), context.safetyCritiqueReason())
                : "";
        try {
            String plan = aiClient.complete(List.of(
                    AiMessage.system("""
                            你是 HeartHarbor 的 CounselorAgent。
                            你负责心理支持式回应策略，不直接给诊断。
                            请结合记忆摘要、风险守护结果和知识库命中，制定 2-3 句回复策略。
                            高风险时必须优先保护学生安全。
                            不要输出后台标签、风险等级、分数或报告口吻。
                            """),
                    AiMessage.system("可用业务 Skill 指引：\n" + skillRegistry.promptContext(
                            context.intent(), context.riskLevel(), context.modelInput())),
                    AiMessage.user("""
                            记忆摘要：
                            %s

                            当前输入：
                            %s

                            风险守护结果：
                            %s

                            知识库 query：
                            %s

                            知识库命中：
                            %s%s
                            """.formatted(
                            context.memoryBrief(),
                            context.modelInput(),
                            context.assessment() == null ? "无" : context.assessment().summary(),
                            context.knowledgeQuery(),
                            formatKnowledge(context),
                            revisionSection))
            )).trim();
            return plan.isBlank() ? "先共情，再给出具体支持步骤；高风险时优先安全。" : shorten(plan, 500);
        } catch (Exception ignored) {
            return "先共情，再给出具体支持步骤；高风险时优先安全。";
        }
    }

    private List<AiMessage> buildResponseMessages(AgentContext context, String plan) {
        String knowledgeContext = String.join("\n\n", context.retrievedKnowledge().stream()
                .map(result -> "- [" + result.source() + "] " + result.content())
                .toList());
        List<AiMessage> messages = new ArrayList<>();
        messages.add(PromptTemplates.answerSystemPrompt(
                context.intent(),
                context.riskLevel(),
                knowledgeContext,
                context.user().getDisplayName()));
        messages.add(AiMessage.system("""
                当前由 CounselorAgent 负责回复。
                记忆摘要：
                %s

                KnowledgeAgent 检索 query：
                %s

                回复策略：
                %s
                """.formatted(context.memoryBrief(), context.knowledgeQuery(), plan)));
        messages.add(AiMessage.system("业务 Skill 指引：\n" + skillRegistry.promptContext(
                context.intent(), context.riskLevel(), context.modelInput())));
        messages.addAll(context.modelHistory());
        return messages;
    }

    private String formatKnowledge(AgentContext context) {
        if (context.retrievedKnowledge().isEmpty()) {
            return "无";
        }
        return String.join("\n", context.retrievedKnowledge().stream()
                .limit(4)
                .map(result -> "- " + result.content())
                .toList());
    }

    private String shorten(String value, int maxLength) {
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }
}
