package com.example.oktasync;

import java.sql.Timestamp;

/**
 * Per-configuration polling statistics model class.
 * Tracks individual config row performance separately from application-level stats.
 * 
 * This enables granular visibility into which specific provider configuration
 * (e.g., Config 1 vs Config 2) is succeeding or failing, rather than just
 * knowing that "the application" had issues.
 * 
 * @author OktaSync Team
 * @version 2.0
 * @since November 11, 2025
 */
public class ConfigPollStats {
    private final int id;
    private final int applicationId;
    private final int configRowId;
    private final String configIdentifier;
    private final long totalPolls;
    private final long successfulPolls;
    private final long failedPolls;
    private final Timestamp lastPollAt;
    private final Timestamp lastSuccessAt;
    private final String lastError;

    /**
     * Constructor for ConfigPollStats
     * 
     * @param id Record ID
     * @param applicationId Application ID this config belongs to
     * @param configRowId Config row ID from provider_configs table
     * @param configIdentifier Human-readable identifier (e.g., "Config 1", "dev.okta.com")
     * @param totalPolls Total number of polls attempted for this config
     * @param successfulPolls Number of successful polls
     * @param failedPolls Number of failed polls
     * @param lastPollAt Timestamp of last poll attempt
     * @param lastSuccessAt Timestamp of last successful poll
     * @param lastError Last error message (null if no error or last poll succeeded)
     */
    public ConfigPollStats(int id, int applicationId, int configRowId, String configIdentifier,
                           long totalPolls, long successfulPolls, long failedPolls,
                           Timestamp lastPollAt, Timestamp lastSuccessAt, String lastError) {
        this.id = id;
        this.applicationId = applicationId;
        this.configRowId = configRowId;
        this.configIdentifier = configIdentifier;
        this.totalPolls = totalPolls;
        this.successfulPolls = successfulPolls;
        this.failedPolls = failedPolls;
        this.lastPollAt = lastPollAt;
        this.lastSuccessAt = lastSuccessAt;
        this.lastError = lastError;
    }

    // Getters
    public int getId() {
        return id;
    }

    public int getApplicationId() {
        return applicationId;
    }

    public int getConfigRowId() {
        return configRowId;
    }

    public String getConfigIdentifier() {
        return configIdentifier != null ? configIdentifier : "Config " + configRowId;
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

    /**
     * Calculate success rate as a percentage
     * 
     * @return Success rate (0.0 to 100.0), or 0.0 if no polls have been attempted
     */
    public double getSuccessRate() {
        return totalPolls > 0 ? (double) successfulPolls / totalPolls * 100.0 : 0.0;
    }

    /**
     * Check if this configuration is currently healthy
     * Considered healthy if:
     * - Has at least one successful poll
     * - Last poll was successful (no error)
     * - Success rate >= 80%
     * 
     * @return true if configuration is healthy, false otherwise
     */
    public boolean isHealthy() {
        return successfulPolls > 0 && lastError == null && getSuccessRate() >= 80.0;
    }

    /**
     * Get health status as string
     * 
     * @return "Healthy", "Warning", or "Critical"
     */
    public String getHealthStatus() {
        if (totalPolls == 0) {
            return "Unknown";
        }
        double successRate = getSuccessRate();
        if (successRate >= 95.0 && lastError == null) {
            return "Healthy";
        } else if (successRate >= 80.0) {
            return "Warning";
        } else {
            return "Critical";
        }
    }

    @Override
    public String toString() {
        return "ConfigPollStats{" +
                "id=" + id +
                ", appId=" + applicationId +
                ", configId='" + getConfigIdentifier() + '\'' +
                ", total=" + totalPolls +
                ", success=" + successfulPolls +
                ", failed=" + failedPolls +
                ", successRate=" + String.format("%.1f%%", getSuccessRate()) +
                ", status=" + getHealthStatus() +
                ", lastPoll=" + (lastPollAt != null ? lastPollAt : "Never") +
                ", lastError=" + (lastError != null ? ("'" + lastError.substring(0, Math.min(50, lastError.length())) + "...'") : "None") +
                '}';
    }

    /**
     * Generate a summary line suitable for logging
     * 
     * @return Formatted summary string
     */
    public String toSummaryString() {
        return String.format("%s: %d/%d polls successful (%.1f%%) - %s",
                getConfigIdentifier(),
                successfulPolls,
                totalPolls,
                getSuccessRate(),
                getHealthStatus());
    }
}
