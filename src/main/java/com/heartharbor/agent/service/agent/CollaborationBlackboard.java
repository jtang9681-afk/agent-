package com.heartharbor.agent.service.agent;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Per-run collaboration record for task state, typed artifacts and scheduling events. */
public final class CollaborationBlackboard {

    private final List<Artifact> artifacts = new ArrayList<>();
    private final List<Event> events = new ArrayList<>();

    public Artifact publish(String type, String content, AgentName publisher) {
        return publish(UUID.randomUUID().toString(), type, content, publisher);
    }

    public Artifact publish(String id, String type, String content, AgentName publisher) {
        Artifact artifact = new Artifact(id, type, content, publisher, Instant.now());
        artifacts.add(artifact);
        events.add(new Event("ARTIFACT_PUBLISHED", artifact.id(), publisher, Instant.now()));
        return artifact;
    }

    public void record(String type, String detail, AgentName actor) {
        events.add(new Event(type, detail, actor, Instant.now()));
    }

    public Artifact find(String id) {
        return artifacts.stream().filter(artifact -> artifact.id().equals(id)).findFirst().orElse(null);
    }

    public List<Artifact> artifacts() { return List.copyOf(artifacts); }
    public List<Event> events() { return List.copyOf(events); }

    public record Artifact(String id, String type, String content, AgentName publisher, Instant createdAt) { }
    public record Event(String type, String detail, AgentName actor, Instant createdAt) { }
}
