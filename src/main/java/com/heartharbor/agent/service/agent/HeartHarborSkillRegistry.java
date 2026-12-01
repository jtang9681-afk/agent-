package com.heartharbor.agent.service.agent;

import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.RiskLevel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/** Loads and selects trusted, classpath-packaged SKILL.md instructions. */
@Component
public class HeartHarborSkillRegistry {
    private static final Pattern NAME = Pattern.compile("(?m)^name:\\s*([a-z0-9_-]+)\\s*$");
    private final Map<String, Skill> skills;

    public HeartHarborSkillRegistry() {
        this.skills = loadSkills();
    }

    public String promptContext(IntentType intent, RiskLevel risk, String input) {
        String text = input == null ? "" : input.toLowerCase(java.util.Locale.ROOT);
        List<String> selected = new java.util.ArrayList<>();
        if (intent != IntentType.CHAT) selected.add("supportive_response_baseline");
        if (risk == RiskLevel.HIGH) selected.add("high_risk_safety_plan");
        if (containsAny(text, "焦虑", "惊恐", "panic", "anxiety")) selected.add("anxiety_grounding_support");
        if (containsAny(text, "失眠", "睡不着", "睡眠")) selected.add("sleep_routine_support");
        if (containsAny(text, "考试", "作业", "论文", "绩点")) selected.add("academic_stress_planning");
        if (containsAny(text, "心理中心", "辅导员", "转介", "求助资源")) selected.add("referral_resource_guidance");
        return selected.stream().distinct().map(skills::get).filter(java.util.Objects::nonNull)
                .map(Skill::body).collect(java.util.stream.Collectors.joining("\n\n"));
    }

    public String handoffTemplate() {
        Skill skill = skills.get("counselor_handoff_summary");
        return skill == null ? "" : skill.body();
    }

    public List<String> loadedSkillNames() { return List.copyOf(skills.keySet()); }

    private Map<String, Skill> loadSkills() {
        Map<String, Skill> loaded = new LinkedHashMap<>();
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:skills/*/SKILL.md");
            for (Resource resource : resources) {
                String body;
                try (var input = resource.getInputStream()) {
                    body = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                }
                if (!body.startsWith("---")) {
                    throw new IllegalStateException("Skill is missing YAML front matter: " + resource.getFilename());
                }
                int frontMatterEnd = body.indexOf("---", 3);
                if (frontMatterEnd < 0) {
                    throw new IllegalStateException("Skill front matter is not closed: " + resource.getFilename());
                }
                String metadata = body.substring(3, frontMatterEnd);
                Matcher matcher = NAME.matcher(body);
                if (!matcher.find() || !Pattern.compile("(?m)^description:\\s*\\S.*$").matcher(metadata).find()) {
                    throw new IllegalStateException("Skill requires a valid name and description: " + resource.getFilename());
                }
                String name = matcher.group(1);
                String instructions = stripFrontMatter(body);
                if (instructions.isBlank()) {
                    throw new IllegalStateException("Skill instructions are empty: " + resource.getFilename());
                }
                if (loaded.putIfAbsent(name, new Skill(name, instructions)) != null) {
                    throw new IllegalStateException("Duplicate HeartHarbor skill name: " + name);
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to load packaged HeartHarbor skills", exception);
        }
        for (String required : List.of("supportive_response_baseline", "high_risk_safety_plan", "counselor_handoff_summary")) {
            if (!loaded.containsKey(required)) {
                throw new IllegalStateException("Required HeartHarbor skill is missing: " + required);
            }
        }
        return Map.copyOf(loaded);
    }

    private String stripFrontMatter(String body) {
        if (body.startsWith("---")) {
            int end = body.indexOf("---", 3);
            if (end >= 0) return body.substring(end + 3).trim();
        }
        return body.trim();
    }

    private boolean containsAny(String value, String... candidates) {
        for (String candidate : candidates) if (value.contains(candidate)) return true;
        return false;
    }

    private record Skill(String name, String body) { }
}
