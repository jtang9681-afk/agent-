package com.heartharbor.agent.harness;

import static org.assertj.core.api.Assertions.assertThat;

import com.heartharbor.agent.service.agent.AgentName;
import com.heartharbor.agent.service.agent.CollaborationBlackboard;
import org.junit.jupiter.api.Test;

class CollaborationBlackboardTests {
    @Test
    void recordsPublishedArtifactAndRelatedEventsWithoutChangingArtifactIdentity() {
        CollaborationBlackboard blackboard = new CollaborationBlackboard();
        var artifact = blackboard.publish("proposal-42", "response_proposal", "supportive reply",
                AgentName.COUNSELOR_AGENT);
        blackboard.record("SAFETY_APPROVED", artifact.id(), AgentName.RISK_GUARDIAN_AGENT);

        assertThat(blackboard.find("proposal-42")).isEqualTo(artifact);
        assertThat(blackboard.artifacts()).containsExactly(artifact);
        assertThat(blackboard.events()).extracting(CollaborationBlackboard.Event::type)
                .containsExactly("ARTIFACT_PUBLISHED", "SAFETY_APPROVED");
        assertThat(blackboard.events().get(1).detail()).isEqualTo(artifact.id());
    }
}
