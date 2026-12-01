package com.heartharbor.agent.harness;

import static org.assertj.core.api.Assertions.assertThat;

import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.service.agent.HeartHarborSkillRegistry;
import org.junit.jupiter.api.Test;

class HeartHarborSkillRegistryTests {
    private final HeartHarborSkillRegistry registry = new HeartHarborSkillRegistry();

    @Test
    void highRiskLoadsBaselineAndSafetyPlan() {
        String context = registry.promptContext(IntentType.RISK, RiskLevel.HIGH, "我很害怕");
        assertThat(context).contains("Supportive Response Baseline", "High Risk Safety Plan");
    }

    @Test
    void highRiskSafetySkillIsForcedEvenForChatIntent() {
        String context = registry.promptContext(IntentType.CHAT, RiskLevel.HIGH, "hello");
        assertThat(context).contains("High Risk Safety Plan");
    }

    @Test
    void selectsDomainSkillFromStudentInput() {
        String context = registry.promptContext(IntentType.CONSULT, RiskLevel.LOW, "最近考试压力很大");
        assertThat(context).contains("Academic Stress Planning").doesNotContain("High Risk Safety Plan");
    }

    @Test
    void loadsHandoffTemplateSeparatelyFromStudentSkills() {
        assertThat(registry.loadedSkillNames()).contains("counselor_handoff_summary");
        assertThat(registry.handoffTemplate()).contains("报告ID", "学生表达摘录");
        assertThat(registry.promptContext(IntentType.CHAT, RiskLevel.LOW, "你好"))
                .doesNotContain("Counselor Handoff Summary");
    }

    @Test
    void requiredOperationalSkillsArePackaged() {
        assertThat(registry.loadedSkillNames()).contains(
                "supportive_response_baseline", "high_risk_safety_plan", "counselor_handoff_summary");
    }
}
