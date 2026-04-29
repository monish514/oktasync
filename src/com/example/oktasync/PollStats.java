package com.example.oktasync;

import java.sql.Timestamp;

/**
 * Per-application polling statistics
 */
public class PollStats {
    private final int applicationId;
    private final long totalPolls;
    private final long successfulPolls;
    private final long failedPolls;
    private final Timestamp lastPollAt;
    private final Timestamp lastSuccessAt;
    private final String lastError;

    public PollStats(int applicationId, long totalPolls, long successfulPolls, long failedPolls,
                     Timestamp lastPollAt, Timestamp lastSuccessAt, String lastError) {
        this.applicationId = applicationId;
        this.totalPolls = totalPolls;
        this.successfulPolls = successfulPolls;
        this.failedPolls = failedPolls;
        this.lastPollAt = lastPollAt;
        this.lastSuccessAt = lastSuccessAt;
        this.lastError = lastError;
    }

    public int getApplicationId() {
        return applicationId;
    }

    public long getTotalPolls() {
        return totalPolls;
    }

    public long getSuccessfulPolls() {
        return successfulPolls;
    }

    public long getFailedPolls() {
        return failedPolls;
    }

    public Timestamp getLastPollAt() {
        return lastPollAt;
    }

    public Timestamp getLastSuccessAt() {
        return lastSuccessAt;
    }

    public String getLastError() {
        return lastError;
    }

    @Override
    public String toString() {
        return "PollStats{" +
                "applicationId=" + applicationId +
                ", totalPolls=" + totalPolls +
                ", successfulPolls=" + successfulPolls +
                ", failedPolls=" + failedPolls +
                ", lastPollAt=" + lastPollAt +
                ", lastSuccessAt=" + lastSuccessAt +
                ", lastError='" + lastError + '\'' +
                '}';
    }
}
