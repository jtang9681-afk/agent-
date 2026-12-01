package com.heartharbor.agent.service;

import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.domain.ToolRateLimitBucket;
import com.heartharbor.agent.repository.ToolRateLimitBucketRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Database-backed global fixed-window limit, shared by all application instances. */
@Service
public class DatabaseToolRateLimiter {
    private static final String ALERT_BUCKET = "alert-email-global";
    private final ToolRateLimitBucketRepository repository;
    private final HeartHarborProperties properties;

    public DatabaseToolRateLimiter(ToolRateLimitBucketRepository repository, HeartHarborProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Admission tryAcquireAlertEmail() {
        int limit = properties.getToolRateLimit().getAlertEmailsPerMinute();
        if (limit == 0) return new Admission(true, 0);
        ToolRateLimitBucket bucket = repository.findLockedById(ALERT_BUCKET)
                .orElseThrow(() -> new IllegalStateException("Tool rate-limit bucket was not initialized"));
        long now = Instant.now().getEpochSecond();
        long currentWindow = now / 60 * 60;
        if (bucket.getWindowStartEpochSecond() != currentWindow) {
            bucket.setWindowStartEpochSecond(currentWindow);
            bucket.setRequestCount(0);
        }
        if (bucket.getRequestCount() >= limit) {
            return new Admission(false, Math.max(1, currentWindow + 60 - now));
        }
        bucket.setRequestCount(bucket.getRequestCount() + 1);
        return new Admission(true, 0);
    }

    public record Admission(boolean allowed, long retryAfterSeconds) { }
}
