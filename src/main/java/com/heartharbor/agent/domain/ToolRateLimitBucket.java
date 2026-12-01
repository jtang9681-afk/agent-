package com.heartharbor.agent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Shared fixed-window counter; a row lock serializes admissions across app instances. */
@Entity
@Table(name = "tool_rate_limit_buckets")
public class ToolRateLimitBucket {
    @Id
    @Column(length = 80)
    private String id;

    @Column(name = "window_start_epoch_second", nullable = false)
    private long windowStartEpochSecond;

    @Column(name = "request_count", nullable = false)
    private int requestCount;

    protected ToolRateLimitBucket() { }
    public ToolRateLimitBucket(String id, long windowStartEpochSecond, int requestCount) {
        this.id = id;
        this.windowStartEpochSecond = windowStartEpochSecond;
        this.requestCount = requestCount;
    }
    public String getId() { return id; }
    public long getWindowStartEpochSecond() { return windowStartEpochSecond; }
    public void setWindowStartEpochSecond(long value) { windowStartEpochSecond = value; }
    public int getRequestCount() { return requestCount; }
    public void setRequestCount(int value) { requestCount = value; }
}
