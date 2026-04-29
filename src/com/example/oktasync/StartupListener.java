package com.example.oktasync;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;

/*
 * Listens for Tomcat startup/shutdown events
 * Initializes application and background workers
 * 
 * @version 2.3 - Added ProviderSyncWorker initialization
 */
@WebListener
public class StartupListener implements ServletContextListener {
    
    // v2.3: Background worker for syncing user updates to providers
    private static ProviderSyncWorker providerSyncWorker;
    private static Thread workerThread;
    
    /*
     Called when Tomcat starts and deploys the application (Triggered automatically when we start the server)
     Called when the webapp starts
     */
    @Override
    public void contextInitialized(ServletContextEvent sce) {
        System.out.println("[INFO] OktaSync Application Starting...");
        
        try {
            // Initialize database connection (test and close immediately)
            try (java.sql.Connection testConn = DatabaseConnection.getInstance().getConnection()) {
                System.out.println("[INFO] Database initialized");
            }
            
            // Perform full refresh on startup (clear and reload all users and events)
            performStartupFullRefresh();
            
            // v2.3: Start ProviderSyncWorker background thread
            startProviderSyncWorker();
            
            // NOTE: Polling is NOT auto-started on application startup
            // Users must manually start polling from the Dashboard or Config page
            System.out.println("[INFO] Polling NOT auto-started. Use Dashboard to start polling manually.");
            
        } catch (Exception e) {
            System.err.println("[ERROR] Error during initialization: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Perform full refresh on application startup
     * This clears and reloads all users and events from all configured providers
     */
    private void performStartupFullRefresh() {
        try {
            //Creating object for app manager class to play with different applications
            ApplicationManager appManager = new ApplicationManager();
            //This will return ArrayList of all the apps that we are currently holding/supporting
            java.util.List<ApplicationManager.Application> apps = appManager.getActiveApplications();
            
            //checking if we have any apps data already configured
            if (apps.isEmpty()) {
                System.out.println("[INFO] No active applications configured, skipping startup refresh");
                return;
            }
            
            int refreshed = 0;
            int skipped = 0;
            
            //if we have applications data configured then we are taking each application data and
            for (ApplicationManager.Application app : apps) {
                try {
                    // v2.2: Get config rows with IDs for incremental sync tracking
                    DatabaseConnection dbConn = DatabaseConnection.getInstance();
                    java.util.List<java.util.Map<String, Object>> configRows = dbConn.getApplicationConfigRowsWithIds(app.id);
                    
                    if (configRows == null || configRows.isEmpty()) {
                        System.out.println("[INFO] Skipping " + app.appName + " - no providers configured yet");
                        skipped++;
                        continue;
                    }
                    
                    System.out.println("[INFO] Refreshing " + app.appName + " (" + configRows.size() + " config(s))");
                    
                    // Clear existing data for this application (once, before syncing all configs)
                    clearApplicationData(app.id);
                    
                    int appRefreshedCount = 0;
                    
                    // Refresh from each configuration
                    for (int i = 0; i < configRows.size(); i++) {
                        java.util.Map<String, Object> configRow = configRows.get(i);
                        int configRowId = (Integer) configRow.get("_row_id");
                        int configNum = (Integer) configRow.get("_config_num");
                        
                        try {
                            // Create provider from this specific config row
                            IdentityProvider provider = ProviderFactory.createProviderFromConfigRow(
                                app.providerType, configRow
                            );
                            
                            if (provider == null) {
                                throw new Exception("Failed to create provider from config row");
                            }
                            
                            // v2.2: Pass configRowId for incremental sync tracking
                            UniversalSyncService syncService = new UniversalSyncService(
                                provider,
                                app.providerType,
                                app.id,
                                app.appName + " [Config " + configNum + "]",
                                configRowId
                            );
                            
                            // Force full sync on startup (bypass incremental logic)
                            // This ensures ALL configs do a complete user fetch, regardless of existing data
                            UniversalSyncService.SyncSummary summary = syncService.runFullSync("startup_refresh_config_" + configNum, true);
                            
                            if (summary.isSuccess()) {
                                appRefreshedCount++;
                                System.out.println("[INFO] ✓ " + app.appName + " Config " + configNum + ": " + 
                                                 summary.getUsersSynced() + " users");
                            } else {
                                System.err.println("[ERROR] ✗ " + app.appName + " Config " + configNum + " failed: " + 
                                                 summary.getErrorMessage());
                            }
                        } catch (Exception e) {
                            System.err.println("[ERROR] " + app.appName + " Config " + configNum + " error: " + 
                                             e.getMessage());
                        }
                    }
                    
                    if (appRefreshedCount > 0) {
                        refreshed++;
                    }
                    
                } catch (Exception e) {
                    System.err.println("[ERROR] Failed to refresh " + app.appName + ": " + e.getMessage());
                }
            }
            
            System.out.println("[INFO] Startup refresh complete: " + refreshed + " app(s) loaded" + 
                             (skipped > 0 ? ", " + skipped + " skipped (no config)" : ""));
            
        } catch (Exception e) {
            System.err.println("[ERROR] Startup refresh failed: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Clear all users and events for a specific application
     */
    private void clearApplicationData(int applicationId) throws Exception {
        java.sql.Connection conn = null;
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            
            // Clear users from provider_accounts table (normalized schema)
            try (java.sql.PreparedStatement stmt = conn.prepareStatement(
                    "DELETE FROM provider_accounts WHERE application_id = ?")) {
                stmt.setInt(1, applicationId);
                stmt.executeUpdate();
            }
            
            // v2.2: Events are no longer stored in events table, skip deletion
        } finally {
            if (conn != null) {
                try {
                    conn.close();
                } catch (Exception e) {
                    System.err.println("[ERROR] Error closing connection: " + e.getMessage());
                }
            }
        }
    }
    
    // v2.0: startPerAppPolling() removed - polling is now controlled via Dashboard UI
    // Users manually enable/disable polling per application
    
    /**
     * v2.3: Start ProviderSyncWorker background thread
     * This worker processes queued user updates and pushes them to identity providers
     */
    private void startProviderSyncWorker() {
        try {
            System.out.println("[INFO] [v2.3] Starting ProviderSyncWorker background thread...");
            
            providerSyncWorker = new ProviderSyncWorker();
            workerThread = new Thread(providerSyncWorker, "ProviderSyncWorker");
            workerThread.setDaemon(true); // Daemon thread will terminate when JVM shuts down
            workerThread.start();
            
            System.out.println("[INFO] [v2.3] ProviderSyncWorker started successfully");
            
        } catch (Exception e) {
            System.err.println("[ERROR] [v2.3] Failed to start ProviderSyncWorker: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Called when Tomcat shuts down
     */
    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        System.out.println("[INFO] OktaSync shutting down...");
        
        try {
            // v2.3: Stop ProviderSyncWorker gracefully
            // This will process all remaining updates before shutdown
            if (providerSyncWorker != null) {
                System.out.println("[INFO] [v2.3] Stopping ProviderSyncWorker gracefully...");
                providerSyncWorker.stop(); // This now processes remaining updates
                
                // Wait for worker thread to finish (max 30 seconds for processing)
                // Increased timeout to allow time for processing pending updates
                if (workerThread != null && workerThread.isAlive()) {
                    workerThread.join(30000);
                    
                    if (workerThread.isAlive()) {
                        System.err.println("[WARN] [v2.3] ProviderSyncWorker did not stop within 30 seconds");
                        workerThread.interrupt(); // Force interrupt if still running
                    }
                }
                
                System.out.println("[INFO] [v2.3] ProviderSyncWorker stopped");
            }
            
            // Stop per-app polling manager
            PerAppPollingManager.getInstance().shutdown();
            
            // Close database connection
            DatabaseConnection.getInstance().closeConnection();
            
            System.out.println("[INFO] Shutdown complete");
            
        } catch (Exception e) {
            System.err.println("[ERROR] Error during shutdown: " + e.getMessage());
            e.printStackTrace();
        }
    }
}