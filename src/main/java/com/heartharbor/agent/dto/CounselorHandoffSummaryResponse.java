package com.heartharbor.agent.dto;

import java.time.Instant;

/** Staff-only structured summary; it must only be served by an ADMIN-protected endpoint. */
public record CounselorHandoffSummaryResponse(Long reportId, String summary, Instant createdAt) { }
