package com.example.oktasync;

import java.util.concurrent.*;

/**
 * Manages per-application polling tasks with individual schedules.
 * Thread-safe implementation using ScheduledExecutorService and ConcurrentHashMap.
 */
public class PerAppPollingManager {
    private static final PerAppPollingManager instance = new PerAppPollingManager();
    
    private final ScheduledExecutorService scheduler;
    private final ConcurrentHashMap<Integer, ScheduledFuture<?>> scheduledTasks;
    private final ConcurrentHashMap<Integer, Integer> taskIntervals; // Track intervals for comparison
    
    private PerAppPollingManager() {
        // Thread pool sized for multiple applications
        this.scheduler = Executors.newScheduledThreadPool(
            Math.max(4, Runtime.getRuntime().availableProcessors()),
            new ThreadFactory() {
                private int counter = 0;
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "PerAppPoller-" + (++counter));
                    t.setDaemon(true);
                    return t;
                }
            }
        );
        this.scheduledTasks = new ConcurrentHashMap<>();
        this.taskIntervals = new ConcurrentHashMap<>();
    }
    
    public static PerAppPollingManager getInstance() {
        return instance;
    }
    
    /**
     * Start or restart polling for a specific application based on its config
     */
    public void startPollingForApp(int applicationId) {
        try {
            AppPollingConfig config = DatabaseConnection.getAppPollingConfig(applicationId);
            
            if (config == null) {
                System.out.println("[INFO] No polling config found for application " + applicationId + ", skipping polling initialization");
                stopPollingForApp(applicationId);
                return;
            }
            
            if (!config.isEnabled()) {
                System.out.println("[INFO] Polling disabled for application " + applicationId);
                stopPollingForApp(applicationId);
                return;
            }
            
            int intervalSeconds = config.getPollIntervalSeconds();
            
            // Check if already running with same interval
            Integer currentInterval = taskIntervals.get(applicationId);
            if (currentInterval != null && currentInterval == intervalSeconds) {
                System.out.println("[INFO] Polling already running for application " + applicationId + 
                                 " with interval " + intervalSeconds + "s");
                return;
            }
            
            // Cancel existing task if running
            ScheduledFuture<?> existingTask = scheduledTasks.remove(applicationId);
            if (existingTask != null) {
                existingTask.cancel(false);
                System.out.println("[INFO] Cancelled existing polling task for application " + applicationId);
            }
            
            // Create and schedule new task
            AppPollingTask task = new AppPollingTask(applicationId);
            ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(
                task,
                0, // Start immediately
                intervalSeconds,
                TimeUnit.SECONDS
            );
            
            scheduledTasks.put(applicationId, future);
            taskIntervals.put(applicationId, intervalSeconds);
            
            System.out.println("[INFO] Started polling for application " + applicationId + 
                             " with interval " + intervalSeconds + " seconds");
            
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to start polling for application " + applicationId + ": " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Stop polling for a specific application
     */
    public void stopPollingForApp(int applicationId) {
        ScheduledFuture<?> future = scheduledTasks.remove(applicationId);
        taskIntervals.remove(applicationId);
        
        if (future != null) {
            future.cancel(false);
            System.out.println("[INFO] Stopped polling for application " + applicationId);
        }
    }
    
    /**
     * Check if polling is running for an application
     */
    public boolean isPollingActive(int applicationId) {
        ScheduledFuture<?> future = scheduledTasks.get(applicationId);
        return future != null && !future.isCancelled() && !future.isDone();
    }
    
    /**
     * Get current polling interval for an application
     */
    public Integer getCurrentInterval(int applicationId) {
        return taskIntervals.get(applicationId);
    }
    
    /**
     * Shutdown all polling tasks (called on application shutdown)
     */
    public void shutdown() {
        System.out.println("[INFO] Shutting down per-app polling manager...");
        
        // Cancel all tasks
        for (ScheduledFuture<?> future : scheduledTasks.values()) {
            future.cancel(false);
        }
        
        scheduledTasks.clear();
        taskIntervals.clear();
        
        // Shutdown scheduler
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
        
        System.out.println("[INFO] Per-app polling manager shut down");
    }
    
    /**
     * Get status of all polling tasks
     */
    public String getStatus() {
        StringBuilder sb = new StringBuilder();
        sb.append("PerAppPollingManager Status:\n");
        sb.append("  Active tasks: ").append(scheduledTasks.size()).append("\n");
        
        for (Integer appId : scheduledTasks.keySet()) {
            Integer interval = taskIntervals.get(appId);
            boolean active = isPollingActive(appId);
            sb.append("    App ").append(appId).append(": ")
              .append(active ? "ACTIVE" : "INACTIVE")
              .append(" (").append(interval).append("s interval)\n");
        }
        
        return sb.toString();
    }
}
