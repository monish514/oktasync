package com.example.oktasync;

/**
 * Per-application polling configuration
 */
public class AppPollingConfig {
    private final int applicationId;
    private final boolean enabled;
    private final int pollIntervalSeconds;
    private final int maxEventsPerPoll;

    public AppPollingConfig(int applicationId, boolean enabled, int pollIntervalSeconds, int maxEventsPerPoll) {
        this.applicationId = applicationId;
        this.enabled = enabled;
        this.pollIntervalSeconds = pollIntervalSeconds;
        this.maxEventsPerPoll = maxEventsPerPoll;
    }

    public int getApplicationId() {
        return applicationId;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getPollIntervalSeconds() {
        return pollIntervalSeconds;
    }

    public int getMaxEventsPerPoll() {
        return maxEventsPerPoll;
    }

    @Override
    public String toString() {
        return "AppPollingConfig{" +
                "applicationId=" + applicationId +
                ", enabled=" + enabled +
                ", pollIntervalSeconds=" + pollIntervalSeconds +
                ", maxEventsPerPoll=" + maxEventsPerPoll +
                '}';
    }
}
