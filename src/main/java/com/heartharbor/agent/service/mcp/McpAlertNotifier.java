package com.heartharbor.agent.service.mcp;

import com.heartharbor.agent.domain.AlertRecord;
import com.heartharbor.agent.domain.PsychologicalReport;
import java.util.Map;
import java.util.LinkedHashMap;

public class McpAlertNotifier implements AlertNotifier {

    private final McpToolClient mcpToolClient;

    public McpAlertNotifier(McpToolClient mcpToolClient) {
        this.mcpToolClient = mcpToolClient;
    }

    @Override
    public void notify(AlertRecord alertRecord, PsychologicalReport report) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipient", alertRecord.getRecipient());
        payload.put("reportId", report.getId());
        mcpToolClient.call(McpToolNames.SEND_RISK_ALERT, payload);
    }
}
