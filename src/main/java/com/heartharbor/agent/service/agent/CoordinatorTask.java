package com.heartharbor.agent.service.agent;

import java.util.List;

/** One bounded unit of work owned by the turn coordinator. */
record CoordinatorTask(
        String id,
        String kind,
        AgentName owner,
        List<String> dependsOn,
        Status status,
        String claimedBy,
        String result
) {
    enum Status { OPEN, CLAIMED, COMPLETED, CLOSED }

    CoordinatorTask claim(AgentName agent) {
        return new CoordinatorTask(id, kind, owner, dependsOn, Status.CLAIMED, agent.name(), result);
    }

    CoordinatorTask complete(String outcome) {
        return new CoordinatorTask(id, kind, owner, dependsOn, Status.COMPLETED, claimedBy, outcome);
    }

    CoordinatorTask close(String reason) {
        return new CoordinatorTask(id, kind, owner, dependsOn, Status.CLOSED, claimedBy, reason);
    }
}
