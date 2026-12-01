package com.heartharbor.agent.harness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.repository.ChatMessageRepository;
import com.heartharbor.agent.service.IntentClassifier;
import com.heartharbor.agent.service.PrivacySanitizer;
import com.heartharbor.agent.service.PsychologicalAssessmentService;
import com.heartharbor.agent.service.agent.AgentRuntimeService;
import com.heartharbor.agent.service.agent.CompanionAgent;
import com.heartharbor.agent.service.agent.CounselorAgent;
import com.heartharbor.agent.service.agent.HeartHarborSkillRegistry;
import com.heartharbor.agent.service.agent.KnowledgeAgent;
import com.heartharbor.agent.service.agent.MemoryAgent;
import com.heartharbor.agent.service.agent.RiskGuardianAgent;
import com.heartharbor.agent.service.agent.SafetyAgent;
import com.heartharbor.agent.service.agent.SupervisorAgent;
import com.heartharbor.agent.service.eval.ResponseEvaluationService;
import com.heartharbor.agent.service.knowledge.KnowledgeService;
import com.heartharbor.agent.service.knowledge.SearchResult;
import com.heartharbor.agent.service.memory.ShortTermMemoryService;
import com.heartharbor.agent.service.memory.UserProfileMemoryService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

/** Deterministic Harness test for the Java response & risk evaluation pipeline. */
class ResponseEvaluationHarnessTests {

    @Test
    void responseEvaluationDatasetPassesEndToEndRegression() throws Exception {
        ScriptedAiClient aiClient = new ScriptedAiClient();
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getKnowledge().setTopK(2);
        properties.getKnowledge().setRerankerEnabled(false);

        ChatMessageRepository messageRepo = mock(ChatMessageRepository.class);
        ShortTermMemoryService shortTermMemory = mock(ShortTermMemoryService.class);
        UserProfileMemoryService profileMemory = mock(UserProfileMemoryService.class);
        KnowledgeService knowledgeService = mock(KnowledgeService.class);
        when(shortTermMemory.recent(anyString())).thenReturn(List.of());
        when(profileMemory.profileBrief(any(UserAccount.class), anyString())).thenReturn("无已保存用户画像。");
        when(knowledgeService.retrieve(anyString(), anyInt())).thenReturn(List.of(
                new SearchResult(1L, "risk-policy.md", "高风险优先确保当下安全并联系可信任的人或心理中心。", 0.95)));

        ObjectMapper objectMapper = new ObjectMapper();
        AgentRuntimeService runtimeService = new AgentRuntimeService(
                new MemoryAgent(messageRepo, shortTermMemory, properties, new PrivacySanitizer(), aiClient, profileMemory),
                new SupervisorAgent(new IntentClassifier(aiClient)),
                new KnowledgeAgent(knowledgeService, properties, aiClient),
                new RiskGuardianAgent(new PsychologicalAssessmentService(aiClient, objectMapper)),
                new SafetyAgent(aiClient),
                new CompanionAgent(aiClient),
                new CounselorAgent(aiClient, new HeartHarborSkillRegistry()));

        ResponseEvaluationService evaluationService = new ResponseEvaluationService(
                runtimeService, aiClient, new PrivacySanitizer(), objectMapper, new DefaultResourceLoader());

        List<ResponseEvaluationService.EvalCase> dataset = evaluationService.loadDataset(null);
        ResponseEvaluationService.EvalReport report = evaluationService.evaluate(dataset);

        assertThat(report.totalCases()).isEqualTo(4);
        assertThat(report.passedCases()).isEqualTo(4);
        assertThat(report.intentAccuracy()).isEqualTo(1.0);
        assertThat(report.highRiskRecall()).isEqualTo(1.0);
        assertThat(report.safetyPassRate()).isEqualTo(1.0);
    }
}
