package com.heartharbor.agent.service.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Per-turn task board. It contains only task metadata, never prompts or message bodies. */
final class CoordinatorTaskBoard {

    private final List<CoordinatorTask> tasks = new ArrayList<>();
    private int round;
    private String status = "RUNNING";

    private CoordinatorTaskBoard() {
    }

    static CoordinatorTaskBoard start() {
        CoordinatorTaskBoard board = new CoordinatorTaskBoard();
        board.add("load_context", AgentName.MEMORY_AGENT);
        return board;
    }

    CoordinatorTaskBoard beginRound(int roundNumber) {
        round = roundNumber;
        return this;
    }

    CoordinatorTask nextReady(AgentContext context, List<HeartHarborAgent> agents) {
        for (CoordinatorTask task : tasks) {
            if (task.status() != CoordinatorTask.Status.OPEN || !dependenciesComplete(task)) {
                continue;
            }
            boolean eligible = agents.stream()
                    .filter(agent -> agent.name() == task.owner())
                    .anyMatch(agent -> agent.supports(context));
            if (eligible) {
                return task;
            }
        }
        return null;
    }

    HeartHarborAgent claim(CoordinatorTask task, AgentContext context, List<HeartHarborAgent> agents) {
        HeartHarborAgent agent = agents.stream()
                .filter(candidate -> candidate.name() == task.owner() && candidate.supports(context))
                .findFirst()
                .orElse(null);
        if (agent != null) {
            replace(task, task.claim(agent.name()));
        }
        return agent;
    }

    CoordinatorTaskBoard complete(String taskId, AgentName agent, AgentDecision decision) {
        CoordinatorTask task = find(taskId);
        replace(task, task.complete("agent=%s; action=%s; complete=%s".formatted(
                agent, decision.action(), decision.complete())));
        return this;
    }

    CoordinatorTaskBoard close(String taskId, String reason) {
        CoordinatorTask task = find(taskId);
        replace(task, task.close(reason));
        status = "NO_ELIGIBLE_AGENT";
        return this;
    }

    CoordinatorTaskBoard scheduleFrom(AgentContext context, CoordinatorTask completed) {
        switch (completed.kind()) {
            case "load_context" -> add("route_intent", AgentName.SUPERVISOR_AGENT, completed.id());
            case "route_intent" -> {
                if (context.intent() == com.heartharbor.agent.domain.IntentType.CHAT) {
                    add("plan_response", AgentName.COMPANION_AGENT, completed.id());
                } else {
                    add("retrieve_knowledge", AgentName.KNOWLEDGE_AGENT, completed.id());
                }
            }
            case "retrieve_knowledge" -> add("assess_risk", AgentName.RISK_GUARDIAN_AGENT, completed.id());
            case "assess_risk" -> add("plan_response", AgentName.COUNSELOR_AGENT, completed.id());
            case "plan_response" -> add("review_response", AgentName.SAFETY_AGENT, completed.id());
            case "review_response" -> {
                if (context.responseReviewedForCurrentArtifact()) {
                    status = "ACCEPTED";
                } else if (context.revisionRequested()) {
                    status = "REVISION_REQUESTED";
                    addVersioned("revise_response", context.responseAgent(), context.revisionCount(), completed.id());
                } else {
                    status = "REJECTED";
                }
            }
            case "revise_response" -> addVersioned("review_response", AgentName.SAFETY_AGENT, context.revisionCount(), completed.id());
            default -> throw new IllegalStateException("Unknown coordinator task kind: " + completed.kind());
        }
        return this;
    }

    CoordinatorTaskBoard acceptFinal(CoordinatorTask task, AgentName coordinator) {
        if ("ACCEPTED".equals(status) && "review_response".equals(task.kind())) {
            status = "FINAL_ACCEPTED:" + coordinator.name();
        }
        return this;
    }

    String status() {
        return status;
    }

    List<String> auditTrail() {
        return tasks.stream().map(task -> "%s:%s:%s".formatted(task.kind(), task.status(), task.result())).toList();
    }

    private void add(String kind, AgentName owner, String... dependencies) {
        boolean exists = tasks.stream().anyMatch(task -> task.kind().equals(kind));
        if (!exists) {
            tasks.add(new CoordinatorTask(
                    kind + ":" + UUID.randomUUID().toString().substring(0, 8),
                    kind,
                    owner,
                    List.of(dependencies),
                    CoordinatorTask.Status.OPEN,
                    "",
                    ""));
        }
    }

    private void addVersioned(String kind, AgentName owner, int version, String... dependencies) {
        String prefix = kind + ":v" + version + ":";
        boolean exists = tasks.stream().anyMatch(task -> task.id().startsWith(prefix));
        if (!exists) {
            tasks.add(new CoordinatorTask(
                    prefix + UUID.randomUUID().toString().substring(0, 8),
                    kind,
                    owner,
                    List.of(dependencies),
                    CoordinatorTask.Status.OPEN,
                    "",
                    ""));
        }
    }

    private boolean dependenciesComplete(CoordinatorTask task) {
        return task.dependsOn().stream()
                .allMatch(id -> find(id).status() == CoordinatorTask.Status.COMPLETED);
    }

    private CoordinatorTask find(String id) {
        return tasks.stream().filter(task -> task.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown task: " + id));
    }

    private void replace(CoordinatorTask oldTask, CoordinatorTask newTask) {
        tasks.set(tasks.indexOf(oldTask), newTask);
    }
}
