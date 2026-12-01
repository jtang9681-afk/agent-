package com.heartharbor.agent.harness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.service.agent.HeartHarborSkillRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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

    @Test
    void dynamicallyLoadsAndReloadsExternalSkills(@TempDir Path tempDir) throws Exception {
        HeartHarborSkillRegistry dynamicRegistry = new HeartHarborSkillRegistry(tempDir);
        assertThat(dynamicRegistry.loadedSkillNames()).doesNotContain("custom_exam_check");

        Path skillDir = Files.createDirectories(tempDir.resolve("custom_exam_check"));
        Files.writeString(skillDir.resolve("SKILL.md"), """
                ---
                name: custom_exam_check
                description: Custom external skill for runtime reload verification.
                ---
                # Custom Exam Check
                Provide calm step-by-step preparation advice.
                """);

        int count = dynamicRegistry.reload();
        assertThat(count).isGreaterThanOrEqualTo(8);
        assertThat(dynamicRegistry.loadedSkillNames()).contains("custom_exam_check");
        assertThat(dynamicRegistry.skillBody("custom_exam_check")).contains("Custom Exam Check");
    }

    @Test
    void invalidExternalSkillDoesNotCorruptExistingSnapshot(@TempDir Path tempDir) throws Exception {
        HeartHarborSkillRegistry dynamicRegistry = new HeartHarborSkillRegistry(tempDir);
        int initialSize = dynamicRegistry.loadedSkillNames().size();

        Path brokenDir = Files.createDirectories(tempDir.resolve("broken_skill"));
        Files.writeString(brokenDir.resolve("SKILL.md"), "missing front matter");

        assertThatThrownBy(dynamicRegistry::reload)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("YAML front matter");
        assertThat(dynamicRegistry.loadedSkillNames()).hasSize(initialSize);
    }
}
