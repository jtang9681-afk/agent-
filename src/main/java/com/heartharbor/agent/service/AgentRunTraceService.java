package com.heartharbor.agent.service;

import com.heartharbor.agent.domain.AgentRunTrace;
import com.heartharbor.agent.domain.AgentRunTraceStep;
import com.heartharbor.agent.domain.ChatMessage;
import com.heartharbor.agent.domain.ChatSession;
import com.heartharbor.agent.domain.RiskLevel;
import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.dto.AgentRunTraceResponse;
import com.heartharbor.agent.dto.AgentRunTraceSummaryResponse;
import com.heartharbor.agent.repository.AgentRunTraceRepository;
import com.heartharbor.agent.service.agent.AgentRunResult;
import com.heartharbor.agent.service.agent.AgentStep;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
/**
 * Agent run trace 的落库与管理员查询服务。
 */
public class AgentRunTraceService {

    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    private final AgentRunTraceRepository agentRunTraceRepository;

    public AgentRunTraceService(AgentRunTraceRepository agentRunTraceRepository) {
        this.agentRunTraceRepository = agentRunTraceRepository;
    }

    @Transactional
    public AgentRunTrace saveRun(
            UserAccount user,
            ChatSession session,
            ChatMessage triggerMessage,
            String input,
            AgentRunResult agentRun,
            Instant startedAt,
            Instant completedAt
    ) {
        AgentRunTrace trace = new AgentRunTrace();
        trace.setTraceId(UUID.randomUUID().toString().replace("-", ""));
        trace.setUser(user);
        trace.setSession(session);
        trace.setTriggerMessage(triggerMessage);
        // Run traces are operational audit records; do not duplicate raw student text or prompt memory.
        trace.setInput("[redacted: see access-controlled chat history]");
        trace.setIntent(agentRun.intent());
        trace.setRiskLevel(agentRun.riskLevel() == null ? RiskLevel.LOW : agentRun.riskLevel());
        trace.setMemoryBrief("[not persisted]");
        trace.setKnowledgeQuery(agentRun.knowledgeQuery());
        trace.setResponsePlan("[not persisted]");
        trace.setResponseAgent(agentRun.responseAgent());
        trace.setStepCount(agentRun.steps().size());
        trace.setCoordinatorStatus(agentRun.coordinatorStatus());
        trace.setScheduledTasks(String.join("\n", agentRun.scheduledTasks()));
        trace.setResponseArtifactId(agentRun.responseArtifactId());
        trace.setReviewedResponseArtifactId(agentRun.reviewedResponseArtifactId());
        trace.setResponseAccepted(agentRun.responseAccepted());
        trace.setBudgetExhausted(agentRun.budgetExhausted());
        trace.setStartedAt(startedAt);
        trace.setCompletedAt(completedAt);
        agentRun.steps().forEach(step -> trace.addStep(toEntity(step)));
        return agentRunTraceRepository.save(trace);
    }

    @Transactional(readOnly = true)
    public List<AgentRunTraceSummaryResponse> latestTraces() {
        return agentRunTraceRepository.findTop100ByOrderByStartedAtDesc().stream()
                .filter(trace -> isStudentUser(trace.getUser()))
                .map(AgentRunTraceSummaryResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AgentRunTraceResponse> tracesForSession(String sessionId) {
        return agentRunTraceRepository.findBySession_PublicIdOrderByStartedAtAsc(sessionId).stream()
                .filter(trace -> isStudentUser(trace.getUser()))
                .map(AgentRunTraceResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public AgentRunTraceResponse trace(String traceId) {
        AgentRunTrace trace = agentRunTraceRepository.findByTraceId(traceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run trace not found"));
        if (!isStudentUser(trace.getUser())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Run trace not found");
        }
        return AgentRunTraceResponse.from(trace);
    }

    private static AgentRunTraceStep toEntity(AgentStep step) {
        AgentRunTraceStep entity = new AgentRunTraceStep();
        entity.setStepNumber(step.step());
        entity.setAgent(step.agent());
        entity.setAction(step.action());
        entity.setObservation(step.observation() == null ? "" : step.observation());
        entity.setCreatedAt(step.createdAt());
        return entity;
    }

    private static boolean isStudentUser(UserAccount user) {
        return user != null && !user.getRoles().contains(ROLE_ADMIN);
    }
}
