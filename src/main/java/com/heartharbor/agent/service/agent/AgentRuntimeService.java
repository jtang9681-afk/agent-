package com.heartharbor.agent.service.agent;

import com.heartharbor.agent.domain.ChatSession;
import com.heartharbor.agent.domain.UserAccount;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * HeartHarbor Agent Loop 运行时。
 *
 * <p>Coordinator 维护本轮待办任务，专家 Agent 按能力认领可执行任务。
 * 运行时保留硬性预算，并要求候选回复经过安全审核、由 Coordinator 显式采纳后才能进入 SSE。</p>
 */
@Service
public class AgentRuntimeService {

    private static final int MAX_ROUNDS = 12;

    private final List<HeartHarborAgent> agents;

    public AgentRuntimeService(
            MemoryAgent memoryAgent,
            SupervisorAgent supervisorAgent,
            KnowledgeAgent knowledgeAgent,
            RiskGuardianAgent riskGuardianAgent,
            SafetyAgent safetyAgent,
            CompanionAgent companionAgent,
            CounselorAgent counselorAgent
    ) {
        // Registry 仅提供候选执行者；每个 turn 的具体任务与依赖由 CoordinatorTaskBoard 管理。
        this.agents = List.of(
                memoryAgent,
                supervisorAgent,
                knowledgeAgent,
                riskGuardianAgent,
                safetyAgent,
                companionAgent,
                counselorAgent);
    }

    public AgentRunResult run(UserAccount user, ChatSession session, String originalInput, String modelInput) {
        AgentContext context = new AgentContext(user, session, originalInput, modelInput);
        context.blackboard().record("RUN_STARTED", session.getPublicId(), AgentName.COORDINATOR_AGENT);
        CoordinatorTaskBoard board = CoordinatorTaskBoard.start();
        int step = 0;
        for (int round = 1; round <= MAX_ROUNDS && !context.finished(); round++) {
            board = board.beginRound(round);
            while (step < MAX_ROUNDS && !context.finished()) {
                CoordinatorTask task = board.nextReady(context, agents);
                if (task == null) {
                    break;
                }
                HeartHarborAgent agent = board.claim(task, context, agents);
                if (agent == null) {
                    board = board.close(task.id(), "no eligible agent");
                    continue;
                }
                context.blackboard().record("TASK_CLAIMED", task.id(), agent.name());
                AgentDecision decision = agent.act(context);
                context.addStep(AgentStep.of(++step, agent.name(), decision));
                board = board.complete(task.id(), agent.name(), decision);
                context.blackboard().record("TASK_COMPLETED", task.id() + ":" + decision.action(), agent.name());
                board = board.scheduleFrom(context, task);
                if (decision.complete()) {
                    context.finish();
                    board = board.acceptFinal(task, agent.name());
                    if (context.responseReviewedForCurrentArtifact()) {
                        context.blackboard().record("COORDINATOR_ACCEPTED_ARTIFACT",
                                context.reviewedResponseArtifactId(), AgentName.COORDINATOR_AGENT);
                    }
                }
            }
        }
        context.setCoordinatorStatus(board.status());
        context.setScheduledTasks(board.auditTrail());
        if (!context.finished()) {
            context.markBudgetExhausted();
            // Fail closed: only a deterministic fallback artifact can cross a failed/budget-exhausted run.
            context.useSafeFallbackResponse();
            context.reviewResponse(true);
            context.finish();
            context.setCoordinatorStatus("SAFE_FALLBACK_BUDGET_EXHAUSTED");
        }
        return AgentRunResult.from(context);
    }
}
