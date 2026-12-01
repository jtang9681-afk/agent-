package com.heartharbor.agent.service.agent;

import com.heartharbor.agent.domain.IntentType;
import com.heartharbor.agent.domain.RiskLevel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * 动态加载并校验 SKILL.md 业务技能指令。
 *
 * <p>默认加载 classpath 打包技能；当配置了外部技能目录时，支持运行时调用 {@link #reload()} 原子刷新，
 * 校验失败时保留上一份有效快照。</p>
 */
@Component
public class HeartHarborSkillRegistry {
    private static final Pattern NAME = Pattern.compile("(?m)^name:\\s*([a-z0-9_-]+)\\s*$");
    private static final Pattern DESCRIPTION = Pattern.compile("(?m)^description:\\s*\\S.*$");

    private final Path externalSkillsDir;
    private final AtomicReference<Map<String, Skill>> skillsRef = new AtomicReference<>(Map.of());

    public HeartHarborSkillRegistry() {
        this((Path) null);
    }

    @Autowired
    public HeartHarborSkillRegistry(
            @Value("${heartharbor.skills.external-dir:}") String externalSkillsDir
    ) {
        this(externalSkillsDir == null || externalSkillsDir.isBlank() ? null : Path.of(externalSkillsDir.trim()));
    }

    public HeartHarborSkillRegistry(Path externalSkillsDir) {
        this.externalSkillsDir = externalSkillsDir;
        reload();
    }

    /** 重新扫描并校验全部技能；新快照校验通过后原子替换，失败时保留旧快照。 */
    public final int reload() {
        Map<String, Skill> fresh = loadSkills();
        skillsRef.set(fresh);
        return fresh.size();
    }

    public String promptContext(IntentType intent, RiskLevel risk, String input) {
        Map<String, Skill> skills = skillsRef.get();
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
        Skill skill = skillsRef.get().get("counselor_handoff_summary");
        return skill == null ? "" : skill.body();
    }

    public String skillBody(String skillName) {
        Skill skill = skillsRef.get().get(skillName);
        return skill == null ? "" : skill.body();
    }

    public List<String> loadedSkillNames() {
        return List.copyOf(skillsRef.get().keySet());
    }

    private Map<String, Skill> loadSkills() {
        Map<String, Skill> loaded = new LinkedHashMap<>();
        loadClasspathSkills(loaded);
        loadExternalSkills(loaded);
        for (String required : List.of("supportive_response_baseline", "high_risk_safety_plan", "counselor_handoff_summary")) {
            if (!loaded.containsKey(required)) {
                throw new IllegalStateException("Required HeartHarbor skill is missing: " + required);
            }
        }
        return Map.copyOf(loaded);
    }

    private void loadClasspathSkills(Map<String, Skill> loaded) {
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:skills/*/SKILL.md");
            for (Resource resource : resources) {
                String body;
                try (var input = resource.getInputStream()) {
                    body = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                }
                Skill skill = parseSkill(body, resource.getFilename());
                if (loaded.putIfAbsent(skill.name(), skill) != null) {
                    throw new IllegalStateException("Duplicate HeartHarbor skill name: " + skill.name());
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to load packaged HeartHarbor skills", exception);
        }
    }

    private void loadExternalSkills(Map<String, Skill> loaded) {
        if (externalSkillsDir == null || !Files.isDirectory(externalSkillsDir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(externalSkillsDir, 2)) {
            List<Path> skillFiles = paths
                    .filter(Files::isRegularFile)
                    .filter(path -> "SKILL.md".equals(path.getFileName().toString()))
                    .sorted()
                    .toList();
            for (Path file : skillFiles) {
                String body = Files.readString(file, StandardCharsets.UTF_8);
                Skill skill = parseSkill(body, file.toString());
                loaded.put(skill.name(), skill);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to load external HeartHarbor skills from " + externalSkillsDir, exception);
        }
    }

    private Skill parseSkill(String body, String sourceLabel) {
        if (!body.startsWith("---")) {
            throw new IllegalStateException("Skill is missing YAML front matter: " + sourceLabel);
        }
        int frontMatterEnd = body.indexOf("---", 3);
        if (frontMatterEnd < 0) {
            throw new IllegalStateException("Skill front matter is not closed: " + sourceLabel);
        }
        String metadata = body.substring(3, frontMatterEnd);
        Matcher matcher = NAME.matcher(metadata);
        if (!matcher.find() || !DESCRIPTION.matcher(metadata).find()) {
            throw new IllegalStateException("Skill requires a valid name and description: " + sourceLabel);
        }
        String name = matcher.group(1);
        String instructions = stripFrontMatter(body);
        if (instructions.isBlank()) {
            throw new IllegalStateException("Skill instructions are empty: " + sourceLabel);
        }
        return new Skill(name, instructions);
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
