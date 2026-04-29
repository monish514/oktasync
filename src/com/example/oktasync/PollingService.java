package com.example.oktasync;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Background service that automatically syncs data from configured Identity Provider
 * Supports multiple providers: Okta, JumpCloud, Azure AD, etc.
 */
public class PollingService {
    
    private ScheduledExecutorService scheduler;
    private volatile boolean isRunning = false;
    private static PollingService instance;
    
    // Statistics
    private volatile int totalPolls = 0;
    private volatile int successfulPolls = 0;
    private volatile int failedPolls = 0;
    private static final String TOTAL_POLLS_KEY = "polling_total_polls";
    private static final String SUCCESS_POLLS_KEY = "polling_successful_polls";
    private static final String FAILED_POLLS_KEY = "polling_failed_polls";
    
    private PollingService() {
        scheduler = Executors.newScheduledThreadPool(1);
        loadPersistedStatistics();
    }
    
    public static synchronized PollingService getInstance() {
        if (instance == null) {
            instance = new PollingService();
        }
        return instance;
    }
    
    public synchronized void startPolling() {
        if (isRunning) {
            System.out.println("[INFO] Polling already running");
            return;
        }
        
        try {
            // Recreate scheduler if terminated
            if (scheduler.isShutdown() || scheduler.isTerminated()) {
                System.out.println("[INFO] Recreating scheduler (was terminated)");
                scheduler = Executors.newScheduledThreadPool(1);
            }
            
            int intervalMinutes = getPollingInterval();
            
            System.out.println("[INFO] Starting polling service...");
            System.out.println("[INFO] Interval: " + intervalMinutes + " minutes");
            
            scheduler.scheduleAtFixedRate(
                () -> runSyncTask(),
                10,
                intervalMinutes * 60,
                TimeUnit.SECONDS
            );
            
            isRunning = true;
            System.out.println("[INFO] Polling service started successfully");
            
        } catch (Exception e) {
            System.err.println("[ERROR] Error starting polling: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    public synchronized void stopPolling() {
        if (!isRunning) {
            System.out.println("[INFO] Polling not running");
            return;
        }
        
        System.out.println("[INFO] Stopping polling service...");
        try {
            scheduler.shutdown();
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
            isRunning = false;
            System.out.println("[INFO] Polling service stopped successfully");
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
            System.err.println("[ERROR] Error stopping polling: " + e.getMessage());
        }
    }
    
    /**
     * The actual sync task - now uses provider architecture
     */
    private void runSyncTask() {
        runSyncCycle(null, "system");
    }

    private synchronized void runSyncCycle(Integer applicationId, String triggeredBy) {
        System.out.println("\n========== POLL #" + (totalPolls + 1) + " ==========");
        totalPolls++;

        ApplicationManager manager = new ApplicationManager();
        List<ApplicationManager.Application> applications;

        if (applicationId != null) {
            ApplicationManager.Application app = manager.getApplicationById(applicationId);
            if (app == null) {
                System.err.println("[ERROR] No application found with id " + applicationId);
                failedPolls++;
                return;
            }
            applications = Collections.singletonList(app);
        } else {
            applications = manager.getActiveApplications();
        }

        if (applications.isEmpty()) {
            System.err.println("[ERROR] No active applications configured. Skipping sync.");
            failedPolls++;
            return;
        }

        boolean allSuccessful = true;
        for (ApplicationManager.Application app : applications) {
            boolean success = runSyncForApplication(app, triggeredBy);
            if (!success) {
                allSuccessful = false;
            }
        }

        if (allSuccessful) {
            successfulPolls++;
            System.out.println("[INFO] Poll #" + totalPolls + " completed successfully for " + applications.size() + " application(s)");
        } else {
            failedPolls++;
            System.err.println("[ERROR] Poll #" + totalPolls + " completed with errors");
        }
    }

    private boolean runSyncForApplication(ApplicationManager.Application app, String triggeredBy) {
        System.out.println("[INFO] Starting sync for application: " + app.appName + " (" + app.providerType + ")");
        try {
            // Get ALL providers for this application (one per config row)
            List<IdentityProvider> providers = ProviderFactory.createProviders(app.id);
            
            if (providers == null || providers.isEmpty()) {
                System.err.println("[ERROR] No providers configured for application " + app.appName);
                return false;
            }
            
            System.out.println("[INFO] Syncing " + providers.size() + " configuration(s) for " + app.appName);
            
            // Determine if we should do a full sync (every 6 hours)
            boolean shouldDoFullSync = shouldPerformFullSync(app.id);
            if (shouldDoFullSync) {
                System.out.println("[INFO] *** PERIODIC FULL SYNC *** - Fetching ALL users for " + app.appName);
            }
            
            int successCount = 0;
            int failCount = 0;
            
            // Sync each configuration
            for (int i = 0; i < providers.size(); i++) {
                IdentityProvider provider = providers.get(i);
                int configNum = i + 1;
                
                try {
                    System.out.println("[INFO] Syncing config " + configNum + "/" + providers.size() + " for " + app.appName);
                    
                    UniversalSyncService syncService = new UniversalSyncService(
                        provider, 
                        app.providerType, 
                        app.id, 
                        app.appName + " [Config " + configNum + "]"
                    );
                    
                    // Use force full sync if it's time for periodic full sync
                    UniversalSyncService.SyncSummary summary = syncService.runFullSync(
                        triggeredBy + "_config_" + configNum, 
                        shouldDoFullSync
                    );
                    
                    if (summary.isSuccess()) {
                        successCount++;
                        System.out.println("[INFO] Config " + configNum + " success: " + 
                                         summary.getUsersSynced() + " users, " + 
                                         summary.getEventsSynced() + " events");
                    } else {
                        failCount++;
                        System.err.println("[ERROR] Config " + configNum + " completed with errors for application " + app.appName);
                    }
                } catch (Exception e) {
                    failCount++;
                    System.err.println("[ERROR] Config " + configNum + " failed for application " + app.appName + ": " + e.getMessage());
                    e.printStackTrace();
                }
            }
            
            // Update last full sync timestamp if we did a full sync
            if (shouldDoFullSync && successCount > 0) {
                updateLastFullSyncTimestamp(app.id);
            }
            
            // Consider success if at least one config succeeded
            if (successCount > 0) {
                System.out.println("[INFO] " + app.appName + ": " + successCount + "/" + providers.size() + " configs synced successfully");
                return true;
            } else {
                System.err.println("[ERROR] " + app.appName + ": ALL configs failed");
                return false;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] Sync failed for application " + app.appName + ": " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Check if we should perform a full sync (every 6 hours)
     */
    private boolean shouldPerformFullSync(int applicationId) {
        try {
            DatabaseConnection db = DatabaseConnection.getInstance();
            String lastFullSyncKey = "last_full_sync_app_" + applicationId;
            String lastFullSyncStr = db.getGlobalConfig(lastFullSyncKey);
            
            if (lastFullSyncStr == null) {
                System.out.println("[INFO] No last full sync timestamp found for app " + applicationId + " - will do FULL sync");
                return true; // Never done a full sync, do it now
            }
            
            long lastFullSync = Long.parseLong(lastFullSyncStr);
            long now = System.currentTimeMillis();
            long sixHoursInMillis = 6 * 60 * 60 * 1000; // 6 hours
            
            boolean shouldSync = (now - lastFullSync) >= sixHoursInMillis;
            if (shouldSync) {
                long hoursSinceLastSync = (now - lastFullSync) / (60 * 60 * 1000);
                System.out.println("[INFO] " + hoursSinceLastSync + " hours since last full sync for app " + applicationId + " - will do FULL sync");
            }
            return shouldSync;
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to check last full sync time: " + e.getMessage());
            System.out.println("[INFO] Defaulting to FULL sync due to error");
            return true; // On error, do full sync to be safe (changed from false)
        }
    }

    /**
     * Update the last full sync timestamp for an application
     */
    private void updateLastFullSyncTimestamp(int applicationId) {
        try {
            DatabaseConnection db = DatabaseConnection.getInstance();
            String lastFullSyncKey = "last_full_sync_app_" + applicationId;
            db.saveGlobalConfig(lastFullSyncKey, String.valueOf(System.currentTimeMillis()));
            System.out.println("[INFO] Updated last full sync timestamp for application " + applicationId);
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to update last full sync timestamp: " + e.getMessage());
        }
    }

    private void loadPersistedStatistics() {
        try {
            DatabaseConnection db = DatabaseConnection.getInstance();
            String totalValue = db.getGlobalConfig(TOTAL_POLLS_KEY);
            String successValue = db.getGlobalConfig(SUCCESS_POLLS_KEY);
            String failedValue = db.getGlobalConfig(FAILED_POLLS_KEY);
            if (totalValue != null) {
                totalPolls = Integer.parseInt(totalValue);
            }
            if (successValue != null) {
                successfulPolls = Integer.parseInt(successValue);
            }
            if (failedValue != null) {
                failedPolls = Integer.parseInt(failedValue);
            }
            System.out.println("[INFO] Restored polling statistics from database");
        } catch (NumberFormatException e) {
            System.err.println("[ERROR] Invalid polling statistics format: " + e.getMessage());
        }
    }

    public synchronized void saveStatisticsSnapshot() {
        DatabaseConnection db = DatabaseConnection.getInstance();
        db.saveGlobalConfig(TOTAL_POLLS_KEY, Integer.toString(totalPolls));
        db.saveGlobalConfig(SUCCESS_POLLS_KEY, Integer.toString(successfulPolls));
        db.saveGlobalConfig(FAILED_POLLS_KEY, Integer.toString(failedPolls));
        System.out.println("[INFO] Persisted polling statistics to database");
    }

    private int getPollingInterval() {
        DatabaseConnection db = DatabaseConnection.getInstance();
        String interval = db.getGlobalConfig("polling_interval");
        if (interval != null) {
            try {
                return Integer.parseInt(interval);
            } catch (NumberFormatException e) {
                System.err.println("[WARN] Invalid polling interval value: " + interval);
            }
        }
        return 5;
    }

    public boolean isRunning() {
        return isRunning;
    }

    public int getTotalPolls() {
        return totalPolls;
    }

    public int getSuccessfulPolls() {
        return successfulPolls;
    }

    public int getFailedPolls() {
        return failedPolls;
    }

    public void triggerManualSync() {
        triggerManualSync(null);
    }

    public void triggerManualSync(Integer applicationId) {
        System.out.println("[INFO] Manual sync triggered" + (applicationId != null ? " for application " + applicationId : " for all applications"));
        runSyncCycle(applicationId, "manual");
    }
}