package com.example.oktasync;

import java.util.List;
import java.util.Map;

/**
 * Runnable task that performs polling for a specific application.
 * Enhanced in v2.0 to support per-configuration tracking.
 * 
 * Each provider configuration is tracked individually in config_poll_stats table,
 * enabling granular visibility into which specific config succeeds or fails.
 */
public class AppPollingTask implements Runnable {
    private final int applicationId;
    
    public AppPollingTask(int applicationId) {
        this.applicationId = applicationId;
    }
    
    @Override
    public void run() {
        try {
            // Note: Application-level stats are now aggregated from config_poll_stats
            
            // Get application details
            ApplicationManager appManager = new ApplicationManager();
            ApplicationManager.Application app = appManager.getApplicationById(applicationId);
            
            if (app == null) {
                throw new IllegalStateException("Application " + applicationId + " not found");
            }
            
            // Get config rows WITH their IDs (new in v2.0)
            DatabaseConnection dbConn = DatabaseConnection.getInstance();
            List<Map<String, Object>> configRows = dbConn.getApplicationConfigRowsWithIds(applicationId);
            
            if (configRows == null || configRows.isEmpty()) {
                System.out.println("[WARN] No provider configurations found for application " + applicationId);
                return; // Exit gracefully without recording failure
            }
            
            System.out.println("[POLL] " + app.appName + " - checking " + configRows.size() + " config(s)");
            
            int totalUsersSynced = 0;
            int totalEventsSynced = 0;
            int successCount = 0;
            int failCount = 0;
            StringBuilder errors = new StringBuilder(256);
            
            // Poll each configuration (with per-config tracking)
            for (int i = 0; i < configRows.size(); i++) {
                Map<String, Object> configRow = configRows.get(i);
                int configRowId = (Integer) configRow.get("_row_id");
                int configNum = (Integer) configRow.get("_config_num");
                String configIdentifier = "Config " + configNum;
                
                // Record config-level poll start (new in v2.0)
                try {
                    DatabaseConnection.recordConfigPollStart(applicationId, configRowId, configIdentifier);
                } catch (Exception e) {
                    System.err.println("[WARN] Failed to record config poll start: " + e.getMessage());
                }
                
                try {
                    // Create provider from this specific config row
                    IdentityProvider provider = ProviderFactory.createProviderFromConfigRow(
                        app.providerType, configRow
                    );
                    
                    if (provider == null) {
                        throw new Exception("Failed to create provider from config row");
                    }
                    
                    // Create sync service and run sync
                    // v2.2: Pass configRowId for incremental sync tracking
                    UniversalSyncService syncService = new UniversalSyncService(
                        provider,
                        app.providerType,
                        applicationId,
                        app.appName + " [" + configIdentifier + "]",
                        configRowId
                    );
                    
                    // Run the sync
                    UniversalSyncService.SyncSummary summary = syncService.runFullSync(
                        "scheduled_poll_" + configIdentifier.toLowerCase().replace(" ", "_")
                    );
                    
                    if (summary.isSuccess()) {
                        successCount++;
                        totalUsersSynced += summary.getUsersSynced();
                        totalEventsSynced += summary.getEventsSynced();
                        
                        // Record config-level success (new in v2.0)
                        try {
                            DatabaseConnection.recordConfigPollSuccess(applicationId, configRowId);
                        } catch (Exception e) {
                            System.err.println("[WARN] Failed to record config success: " + e.getMessage());
                        }
                        
                        System.out.println("[POLL] " + configIdentifier + ": " + 
                                         summary.getUsersSynced() + " users ✓");
                    } else {
                        failCount++;
                        String errorMsg = summary.getErrorMessage() != null ? 
                                        summary.getErrorMessage() : "Unknown error";
                        
                        // Record config-level failure (new in v2.0)
                        try {
                            DatabaseConnection.recordConfigPollFailure(applicationId, configRowId, errorMsg);
                        } catch (Exception e) {
                            System.err.println("[WARN] Failed to record config failure: " + e.getMessage());
                        }
                        
                        if (errors.length() > 0) {
                            errors.append("; ");
                        }
                        errors.append(configIdentifier).append(": ").append(errorMsg);
                        
                        System.err.println("[ERROR] " + configIdentifier + " failed: " + errorMsg);
                    }
                    
                } catch (Exception e) {
                    failCount++;
                    String errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    
                    // Record config-level failure (new in v2.0)
                    try {
                        DatabaseConnection.recordConfigPollFailure(applicationId, configRowId, errorMsg);
                    } catch (Exception dbEx) {
                        System.err.println("[WARN] Failed to record config failure: " + dbEx.getMessage());
                    }
                    
                    if (errors.length() > 0) {
                        errors.append("; ");
                    }
                    errors.append(configIdentifier).append(": ").append(errorMsg);
                    
                    System.err.println("[ERROR] " + configIdentifier + " error: " + errorMsg);
                }
            }
            
            // Log application-level aggregate result
            if (successCount > 0) {
                System.out.println("[POLL] " + app.appName + " complete: " + 
                                 successCount + "/" + configRows.size() + " configs succeeded" +
                                 (failCount > 0 ? ", " + failCount + " failed" : "") + 
                                 ", " + totalUsersSynced + " users synced");
            } else {
                System.err.println("[ERROR] " + app.appName + " - all " + configRows.size() + " configs failed: " + errors);
            }
            
        } catch (Exception e) {
            // Log failure (stats tracked at config level)
            System.err.println("[ERROR] App " + applicationId + " polling failed: " + e.getMessage());
            e.printStackTrace();
            // Don't let exception kill the scheduled task
        }
    }
}
