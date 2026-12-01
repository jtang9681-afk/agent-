package com.heartharbor.agent.service.agent;

import com.heartharbor.agent.domain.ChatSession;
import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.service.PsychologyAssessment;
import com.heartharbor.agent.service.ai.AiMessage;
import com.heartharbor.agent.service.knowledge.SearchResult;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 一轮对话的 Agent 工作上下文。
 *
 * <p>Agent loop 中的每个专家 Agent 只更新自己负责的字段，下一步 Agent 根据这些状态继续执行。</p>
 */
public class AgentContext {

    private final UserAccount user;
    private final ChatSession session;
    private final String originalInput;
    private final String modelInput;
    private final List<AgentStep> steps = new ArrayList<>();
    private final CollaborationBlackboard blackboard = new CollaborationBlackboard();

    private List<AiMessage> previousHistory = List.of();
    private List<AiMessage> modelHistory = List.of();
    private List<AiMessage> responseMessages = List.of();
    private List<SearchResult> retrievedKnowledge = List.of();
    private String memoryBrief = "无相关历史记忆。";
    private String knowledgeQuery;
    private String responsePlan = "自然回答当前问题。";
    private IntentType intent;
    private PsychologyAssessment assessment;
    private RiskLevel riskLevel = RiskLevel.LOW;
    private AgentName responseAgent = AgentName.COMPANION_AGENT;
    private boolean memoryLoaded;
    private boolean intentRouted;
    private boolean knowledgeHandled;
    private boolean riskAssessed;
    private boolean responsePlanned;
    private String responseArtifactId;
    private String reviewedResponseArtifactId;
    private CollaborationBlackboard.Artifact responseArtifact;
    private boolean safetyReviewAccepted;
    private int revisionCount;
    private int maxRevisions = 2;
    private boolean revisionRequested;
    private String safetyCritiqueReason = "";
    private String coordinatorStatus = "RUNNING";
    private List<String> scheduledTasks = List.of();
    private boolean budgetExhausted;
    private boolean finished;

    public AgentContext(UserAccount user, ChatSession session, String originalInput, String modelInput) {
        this.user = user;
        this.session = session;
        this.originalInput = originalInput;
        this.modelInput = modelInput;
    }

    public UserAccount user() {
        return user;
    }

    public ChatSession session() {
        return session;
    }

    public String originalInput() {
        return originalInput;
    }

    public String modelInput() {
        return modelInput;
    }

    public List<AgentStep> steps() {
        return List.copyOf(steps);
    }

    public void addStep(AgentStep step) {
        steps.add(step);
    }

    public List<AiMessage> previousHistory() {
        return previousHistory;
    }

    public void setPreviousHistory(List<AiMessage> previousHistory) {
        this.previousHistory = List.copyOf(previousHistory);
    }

    public List<AiMessage> modelHistory() {
        return modelHistory;
    }

    public void setModelHistory(List<AiMessage> modelHistory) {
        this.modelHistory = List.copyOf(modelHistory);
    }

    public List<AiMessage> responseMessages() {
        return responseMessages;
    }

    public void setResponseMessages(List<AiMessage> responseMessages) {
        this.responseMessages = List.copyOf(responseMessages);
        this.responseArtifactId = UUID.randomUUID().toString();
        this.responseArtifact = blackboard.publish(
                responseArtifactId, "response_proposal", responsePlan, responseAgent);
    }

    public List<SearchResult> retrievedKnowledge() {
        return retrievedKnowledge;
    }

    public void setRetrievedKnowledge(List<SearchResult> retrievedKnowledge) {
        this.retrievedKnowledge = List.copyOf(retrievedKnowledge);
    }

    public String memoryBrief() {
        return memoryBrief;
    }

    public void setMemoryBrief(String memoryBrief) {
        this.memoryBrief = memoryBrief;
    }

    public String knowledgeQuery() {
        return knowledgeQuery;
    }

    public void setKnowledgeQuery(String knowledgeQuery) {
        this.knowledgeQuery = knowledgeQuery;
    }

    public String responsePlan() {
        return responsePlan;
    }

    public void setResponsePlan(String responsePlan) {
        this.responsePlan = responsePlan;
    }

    public IntentType intent() {
        return intent;
    }

    public void setIntent(IntentType intent) {
        this.intent = intent;
    }

    public PsychologyAssessment assessment() {
        return assessment;
    }

    public void setAssessment(PsychologyAssessment assessment) {
        this.assessment = assessment;
    }

    public RiskLevel riskLevel() {
        return riskLevel;
    }

    public void setRiskLevel(RiskLevel riskLevel) {
        this.riskLevel = riskLevel;
    }

    public AgentName responseAgent() {
        return responseAgent;
    }

    public void setResponseAgent(AgentName responseAgent) {
        this.responseAgent = responseAgent;
    }

    public boolean memoryLoaded() {
        return memoryLoaded;
    }

    public void markMemoryLoaded() {
        this.memoryLoaded = true;
    }

    public boolean intentRouted() {
        return intentRouted;
    }

    public void markIntentRouted() {
        this.intentRouted = true;
    }

    public boolean knowledgeHandled() {
        return knowledgeHandled;
    }

    public void markKnowledgeHandled() {
        this.knowledgeHandled = true;
    }

    public boolean riskAssessed() {
        return riskAssessed;
    }

    public void markRiskAssessed() {
        this.riskAssessed = true;
    }

    public boolean responsePlanned() {
        return responsePlanned;
    }

    public void markResponsePlanned() {
        this.responsePlanned = true;
    }

    public String responseArtifactId() {
        return responseArtifactId;
    }

    public String reviewedResponseArtifactId() {
        return reviewedResponseArtifactId;
    }

    public CollaborationBlackboard blackboard() { return blackboard; }

    public CollaborationBlackboard.Artifact responseArtifact() { return responseArtifact; }

    public void reviewResponse(boolean accepted) {
        this.reviewedResponseArtifactId = responseArtifactId;
        this.safetyReviewAccepted = accepted;
        if (accepted) {
            this.revisionRequested = false;
        }
        blackboard.record(accepted ? "SAFETY_APPROVED" : "SAFETY_REJECTED", responseArtifactId,
                AgentName.SAFETY_AGENT);
    }

    public int revisionCount() {
        return revisionCount;
    }

    public int maxRevisions() {
        return maxRevisions;
    }

    public void setMaxRevisions(int maxRevisions) {
        this.maxRevisions = Math.max(0, maxRevisions);
    }

    public boolean canRevise() {
        return revisionCount < maxRevisions;
    }

    public boolean revisionRequested() {
        return revisionRequested;
    }

    public String safetyCritiqueReason() {
        return safetyCritiqueReason;
    }

    public void requestRevision(String sanitizedReason) {
        this.reviewedResponseArtifactId = responseArtifactId;
        this.safetyReviewAccepted = false;
        this.revisionRequested = true;
        this.safetyCritiqueReason = sanitizedReason == null ? "" : sanitizedReason;
        this.revisionCount++;
        blackboard.record("SAFETY_REVISION_REQUESTED",
                responseArtifactId + ":" + this.revisionCount, AgentName.SAFETY_AGENT);
    }

    public void completeRevision() {
        this.revisionRequested = false;
    }

    public boolean responseReviewedForCurrentArtifact() {
        return responseArtifactId != null
                && responseArtifactId.equals(reviewedResponseArtifactId)
                && safetyReviewAccepted;
    }

    public void useSafeFallbackResponse() {
        String fallback = riskLevel == RiskLevel.HIGH
                ? "先确保当下安全，尽快联系身边可信任的人、辅导员或学校心理中心；若存在立即危险，请联系当地紧急救助服务。"
                : "我现在无法可靠生成回复。你可以稍后重试，或联系身边可信任的人与学校支持资源。";
        this.responsePlan = fallback;
        this.responseMessages = List.of(
                com.heartharbor.agent.service.ai.PromptTemplates.answerSystemPrompt(
                        intent, riskLevel, "", user.getDisplayName()),
                AiMessage.user(fallback));
        this.responseArtifactId = UUID.randomUUID().toString();
        this.responseArtifact = blackboard.publish(
                responseArtifactId, "safe_fallback_response", fallback, AgentName.SAFETY_AGENT);
        this.responsePlanned = true;
        this.revisionRequested = false;
    }

    public void setCoordinatorStatus(String coordinatorStatus) {
        this.coordinatorStatus = coordinatorStatus;
    }

    public String coordinatorStatus() {
        return coordinatorStatus;
    }

    public void setScheduledTasks(List<String> scheduledTasks) {
        this.scheduledTasks = List.copyOf(scheduledTasks);
    }

    public List<String> scheduledTasks() {
        return scheduledTasks;
    }

    public void markBudgetExhausted() {
        this.budgetExhausted = true;
    }

    public boolean budgetExhausted() {
        return budgetExhausted;
    }

    public boolean finished() {
        return finished;
    }

    public void finish() {
        this.finished = true;
    }
}
