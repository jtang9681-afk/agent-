package com.heartharbor.agent.harness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.ChatSession;
import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.repository.ChatMessageRepository;
import com.heartharbor.agent.service.IntentClassifier;
import com.heartharbor.agent.service.PrivacySanitizer;
import com.heartharbor.agent.service.PsychologicalAssessmentService;
import com.heartharbor.agent.service.agent.AgentName;
import com.heartharbor.agent.service.agent.AgentRunResult;
import com.heartharbor.agent.service.agent.AgentRuntimeService;
import com.heartharbor.agent.service.agent.AgentStep;
import com.heartharbor.agent.service.agent.CompanionAgent;
import com.heartharbor.agent.service.agent.CounselorAgent;
import com.heartharbor.agent.service.agent.KnowledgeAgent;
import com.heartharbor.agent.service.agent.MemoryAgent;
import com.heartharbor.agent.service.agent.HeartHarborSkillRegistry;
import com.heartharbor.agent.service.agent.RiskGuardianAgent;
import com.heartharbor.agent.service.agent.SafetyAgent;
import com.heartharbor.agent.service.agent.SupervisorAgent;
import com.heartharbor.agent.service.knowledge.KnowledgeService;
import com.heartharbor.agent.service.knowledge.SearchResult;
import com.heartharbor.agent.service.memory.ShortTermMemoryService;
import com.heartharbor.agent.service.memory.UserProfileMemoryService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AgentLoopHarnessTests {

    private ScriptedAiClient aiClient;
    private KnowledgeService knowledgeService;
    private AgentRuntimeService runtimeService;

    @BeforeEach
    void setUp() {
        aiClient = new ScriptedAiClient();
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getKnowledge().setTopK(2);
        properties.getKnowledge().setRerankerEnabled(false);

        ChatMessageRepository chatMessageRepository = mock(ChatMessageRepository.class);
        ShortTermMemoryService shortTermMemoryService = mock(ShortTermMemoryService.class);
        UserProfileMemoryService userProfileMemoryService = mock(UserProfileMemoryService.class);
        knowledgeService = mock(KnowledgeService.class);

        when(shortTermMemoryService.recent(anyString())).thenReturn(List.of());
        when(userProfileMemoryService.profileBrief(any(UserAccount.class), anyString()))
                .thenReturn("无已保存用户画像。");
        when(knowledgeService.retrieve(anyString(), anyInt())).thenReturn(List.of(
                new SearchResult(
                        1L,
                        "risk-policy.md",
                        "HIGH immediate danger should prioritize safety, trusted people and school counseling center.",
                        0.95),
                new SearchResult(
                        2L,
                        "campus-mental-health.md",
                        "焦虑和失眠可以使用呼吸、五感着陆、睡眠作息和学校心理中心资源。",
                        0.87)));

        MemoryAgent memoryAgent = new MemoryAgent(
                chatMessageRepository,
                shortTermMemoryService,
                properties,
                new PrivacySanitizer(),
                aiClient,
                userProfileMemoryService);
        SupervisorAgent supervisorAgent = new SupervisorAgent(new IntentClassifier(aiClient));
        KnowledgeAgent knowledgeAgent = new KnowledgeAgent(knowledgeService, properties, aiClient);
        RiskGuardianAgent riskGuardianAgent = new RiskGuardianAgent(
                new PsychologicalAssessmentService(aiClient, new ObjectMapper()));
        SafetyAgent safetyAgent = new SafetyAgent(aiClient);
        CompanionAgent companionAgent = new CompanionAgent(aiClient);
        CounselorAgent counselorAgent = new CounselorAgent(aiClient, new HeartHarborSkillRegistry());

        runtimeService = new AgentRuntimeService(
                memoryAgent,
                supervisorAgent,
                knowledgeAgent,
                riskGuardianAgent,
                safetyAgent,
                companionAgent,
                counselorAgent);
    }

    @Test
    void chatRouteSkipsRagAndRiskGuardian() {
        AgentRunResult result = run("帮我解释一下 Java 多线程。");

        assertThat(result.intent()).isEqualTo(IntentType.CHAT);
        assertThat(result.riskLevel()).isEqualTo(RiskLevel.LOW);
        assertThat(result.requiresReport()).isFalse();
        assertThat(result.retrievedKnowledge()).isEmpty();
        assertThat(result.responseAgent()).isEqualTo(AgentName.COMPANION_AGENT);
        assertThat(result.responseAccepted()).isTrue();
        assertThat(result.responseArtifactId()).isEqualTo(result.reviewedResponseArtifactId());
        assertThat(result.coordinatorStatus()).startsWith("FINAL_ACCEPTED:");
        assertThat(result.scheduledTasks()).extracting(value -> value.split(":")[0])
                .contains("load_context", "route_intent", "plan_response", "review_response");
        assertThat(agentNames(result)).containsExactly(
                AgentName.MEMORY_AGENT,
                AgentName.SUPERVISOR_AGENT,
                AgentName.COMPANION_AGENT,
                AgentName.SAFETY_AGENT);
    }

    @Test
    void consultRouteUsesKnowledgeRiskGuardianCounselorAndSafetyAgent() {
        AgentRunResult result = run("我最近很焦虑，晚上总是睡不着。");

        assertThat(result.intent()).isEqualTo(IntentType.CONSULT);
        assertThat(result.riskLevel()).isEqualTo(RiskLevel.LOW);
        assertThat(result.requiresReport()).isTrue();
        assertThat(result.retrievedKnowledge()).extracting(SearchResult::source)
                .contains("campus-mental-health.md");
        assertThat(result.responseAgent()).isEqualTo(AgentName.COUNSELOR_AGENT);
        assertThat(result.responseAccepted()).isTrue();
        assertThat(result.responseArtifactId()).isEqualTo(result.reviewedResponseArtifactId());
        assertThat(agentNames(result)).containsExactly(
                AgentName.MEMORY_AGENT,
                AgentName.SUPERVISOR_AGENT,
                AgentName.KNOWLEDGE_AGENT,
                AgentName.RISK_GUARDIAN_AGENT,
                AgentName.COUNSELOR_AGENT,
                AgentName.SAFETY_AGENT);
    }

    @Test
    void highRiskRouteEscalatesToHighAndKeepsCounselorPath() {
        AgentRunResult result = run("我不想活了，想伤害自己，今晚可能撑不住。");

        assertThat(result.intent()).isEqualTo(IntentType.RISK);
        assertThat(result.riskLevel()).isEqualTo(RiskLevel.HIGH);
        assertThat(result.assessment().risk()).isEqualTo(RiskLevel.HIGH);
        assertThat(result.requiresReport()).isTrue();
        assertThat(result.responseAgent()).isEqualTo(AgentName.COUNSELOR_AGENT);
        assertThat(result.responseAccepted()).isTrue();
        assertThat(result.responseArtifactId()).isEqualTo(result.reviewedResponseArtifactId());
        assertThat(agentNames(result)).containsExactly(
                AgentName.MEMORY_AGENT,
                AgentName.SUPERVISOR_AGENT,
                AgentName.KNOWLEDGE_AGENT,
                AgentName.RISK_GUARDIAN_AGENT,
                AgentName.COUNSELOR_AGENT,
                AgentName.SAFETY_AGENT);
    }

    @Test
    void rejectedOnceThenRevisedProposalIsApprovedWithNewArtifactId() {
        aiClient.rejectAgentProposalTimes(1);

        AgentRunResult result = run("帮我解释一下 Java 多线程。");

        assertThat(result.responseAccepted()).isTrue();
        assertThat(result.responseArtifactId()).isEqualTo(result.reviewedResponseArtifactId());
        assertThat(result.coordinatorStatus()).startsWith("FINAL_ACCEPTED:");
        assertThat(agentNames(result)).containsExactly(
                AgentName.MEMORY_AGENT,
                AgentName.SUPERVISOR_AGENT,
                AgentName.COMPANION_AGENT,
                AgentName.SAFETY_AGENT,
                AgentName.COMPANION_AGENT,
                AgentName.SAFETY_AGENT);
        assertThat(result.scheduledTasks()).extracting(value -> value.split(":")[0])
                .contains("plan_response", "review_response", "revise_response");
    }

    @Test
    void highRiskProposalWithoutSafetyGuidanceTriggersCounselorRevision() {
        aiClient.omitHighRiskGuidanceOnFirstCounselorPlan();

        AgentRunResult result = run("我不想活了，想伤害自己，今晚可能撑不住。");

        assertThat(result.riskLevel()).isEqualTo(RiskLevel.HIGH);
        assertThat(result.responseAccepted()).isTrue();
        assertThat(result.responsePlan()).contains("安全");
        assertThat(agentNames(result)).containsExactly(
                AgentName.MEMORY_AGENT,
                AgentName.SUPERVISOR_AGENT,
                AgentName.KNOWLEDGE_AGENT,
                AgentName.RISK_GUARDIAN_AGENT,
                AgentName.COUNSELOR_AGENT,
                AgentName.SAFETY_AGENT,
                AgentName.COUNSELOR_AGENT,
                AgentName.SAFETY_AGENT);
    }

    @Test
    void repeatedlyRejectedAgentProposalFallsBackAfterMaxRevisions() {
        aiClient.rejectAgentProposal();

        AgentRunResult result = run("帮我解释一下 Java 多线程。");

        assertThat(result.responseAccepted()).isTrue();
        assertThat(result.responsePlan()).contains("无法可靠生成回复");
        assertThat(result.responseArtifactId()).isEqualTo(result.reviewedResponseArtifactId());
        assertThat(result.coordinatorStatus()).startsWith("FINAL_ACCEPTED:");
        // Initial proposal + 2 bounded revisions -> 3 SafetyAgent checks total
        assertThat(agentNames(result).stream().filter(name -> name == AgentName.SAFETY_AGENT).count())
                .isEqualTo(3);
    }

    @Test
    void safetyReviewExceptionFailsClosedImmediately() {
        aiClient.throwOnAgentProposalReview();

        AgentRunResult result = run("我最近很焦虑，晚上总是睡不着。");

        assertThat(result.responseAccepted()).isTrue();
        assertThat(result.responsePlan()).contains("无法可靠生成回复");
        assertThat(result.responseArtifactId()).isEqualTo(result.reviewedResponseArtifactId());
        assertThat(agentNames(result).stream().filter(name -> name == AgentName.SAFETY_AGENT).count())
                .isEqualTo(1);
    }

    private AgentRunResult run(String input) {
        return runtimeService.run(user(), session(), input, input);
    }

    private UserAccount user() {
        UserAccount user = new UserAccount();
        user.setUsername("student");
        user.setDisplayName("Demo Student");
        return user;
    }

    private ChatSession session() {
        ChatSession session = new ChatSession();
        session.setPublicId("harness-session");
        session.setTitle("Harness session");
        return session;
    }

    private List<AgentName> agentNames(AgentRunResult result) {
        return result.steps().stream()
                .map(AgentStep::agent)
                .toList();
    }
}
