package com.heartharbor.agent.service;

import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.ToolJobKind;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Allow-list of tool actions and the report risk levels each action may process. */
public final class ToolPolicyRegistry {
    private static final Map<ToolJobKind, Set<RiskLevel>> POLICIES = Map.of(
            ToolJobKind.EXCEL_REPORT, EnumSet.allOf(RiskLevel.class),
            ToolJobKind.CASE_CREATE, EnumSet.of(RiskLevel.MEDIUM, RiskLevel.HIGH),
            ToolJobKind.ALERT_SEND, EnumSet.of(RiskLevel.HIGH));

    private ToolPolicyRegistry() { }

    public static boolean allows(ToolJobKind kind, RiskLevel riskLevel) {
        return kind != null && riskLevel != null && POLICIES.getOrDefault(kind, Set.of()).contains(riskLevel);
    }

    public static String name(ToolJobKind kind) {
        return switch (kind) {
            case EXCEL_REPORT -> "report-archive-risk-v1";
            case CASE_CREATE -> "medium-high-risk-case-v1";
            case ALERT_SEND -> "high-risk-alert-only-v1";
        };
    }
}
