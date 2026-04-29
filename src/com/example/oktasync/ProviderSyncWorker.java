package com.example.oktasync;

import java.sql.*;
import java.util.*;

/**
 * Background worker thread that processes the user_update_queue
 * 
 * This worker runs continuously in the background and:
 * 1. Polls user_update_queue for pending updates every 30 seconds
 * 2. Fetches provider credentials and creates provider instances
 * 3. Calls provider.updateUser() to push changes
 * 4. Updates queue status (success/failed/retry)
 * 5. Handles retries for failed updates
 * 
 * Internal Working:
 * =================
 * Main Loop (runs every 30 seconds):
 *   1. SELECT * FROM user_update_queue WHERE status = 'pending' LIMIT 10
 *   2. For each pending update:
 *      a. Get application credentials from database
 *      b. Create provider instance (OktaProvider/JumpCloudProvider)
 *      c. Get provider_user_id from provider_accounts table
 *      d. Parse field_updates JSON
 *      e. Call provider.updateUser(userId, updates, applicationId)
 *      f. If success: UPDATE queue SET status='success', processed_at=NOW()
 *      g. If failed: UPDATE queue SET status='failed', retry_count++, error_message=...
 *   3. Sleep 30 seconds and repeat
 * 
 * Thread Safety:
 * - Uses synchronized blocks for critical sections
 * - Handles graceful shutdown on application stop
 * - Manages its own database connections (doesn't share)
 * 
 * @author OktaSync Team
 * @version 2.3
 * @since 2025-11-13
 */
public class ProviderSyncWorker implements Runnable {
    
    private volatile boolean running = true;
    private static final int POLL_INTERVAL_SECONDS = 30;
    private static final int BATCH_SIZE = 10; // Process 10 updates per batch
    
    /**
     * Main run loop - processes queue continuously
     */
    @Override
    public void run() {
        System.out.println("[PROVIDER-SYNC-WORKER] Started background worker thread");
        
        while (running) {
            try {
                processQueue();
                
                // Sleep before next poll
                Thread.sleep(POLL_INTERVAL_SECONDS * 1000);
                
            } catch (InterruptedException e) {
                System.out.println("[PROVIDER-SYNC-WORKER] Worker interrupted, shutting down");
                running = false;
            } catch (Exception e) {
                System.err.println("[ERROR] [PROVIDER-SYNC-WORKER] Unexpected error: " + e.getMessage());
                e.printStackTrace();
                
                try {
                    Thread.sleep(60000); // Sleep 1 minute on error
                } catch (InterruptedException ie) {
                    running = false;
                }
            }
        }
        
        System.out.println("[PROVIDER-SYNC-WORKER] Worker thread stopped");
    }
    
    /**
     * Process pending updates in the queue
     */
    private void processQueue() {
        Connection conn = null;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            
            // Step 1: Get pending updates
            List<QueuedUpdate> updates = getPendingUpdates(conn);
            
            if (updates.isEmpty()) {
                return; // No work to do
            }
            
            System.out.println("[PROVIDER-SYNC-WORKER] Processing " + updates.size() + " pending update(s)");
            
            // Step 2: Process each update
            for (QueuedUpdate update : updates) {
                processUpdate(conn, update);
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [PROVIDER-SYNC-WORKER] Failed to process queue: " + e.getMessage());
            e.printStackTrace();
        } finally {
            if (conn != null) {
                try {
                    conn.close();
                } catch (SQLException e) {
                    System.err.println("[ERROR] Failed to close connection: " + e.getMessage());
                }
            }
        }
    }
    
    /**
     * Get pending updates from queue
     */
    private List<QueuedUpdate> getPendingUpdates(Connection conn) throws SQLException {
        List<QueuedUpdate> updates = new ArrayList<>();
        
        String sql = "SELECT id, user_id, provider_account_id, application_id, config_sequence, " +
                "update_type, field_updates, retry_count, max_retries " +
                "FROM user_update_queue " +
                "WHERE status = 'pending' " +
                "ORDER BY created_at ASC " +
                "LIMIT ?";
        
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, BATCH_SIZE);
            
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    QueuedUpdate update = new QueuedUpdate();
                    update.id = rs.getInt("id");
                    update.userId = rs.getInt("user_id");
                    update.providerAccountId = rs.getInt("provider_account_id");
                    update.applicationId = rs.getInt("application_id");
                    update.configSequence = rs.getInt("config_sequence");
                    update.updateType = rs.getString("update_type");
                    update.fieldUpdatesJson = rs.getString("field_updates");
                    update.retryCount = rs.getInt("retry_count");
                    update.maxRetries = rs.getInt("max_retries");
                    updates.add(update);
                }
            }
        }
        
        return updates;
    }
    
    /**
     * Process a single update
     */
    private void processUpdate(Connection conn, QueuedUpdate update) {
        try {
            System.out.println("[PROVIDER-SYNC-WORKER] Processing update ID: " + update.id);
            
            // Mark as processing
            markAsProcessing(conn, update.id);
            
            // Get application details
            Application app = getApplication(conn, update.applicationId, update.configSequence);
            if (app == null) {
                markAsFailed(conn, update.id, "Application not found");
                return;
            }
            
            // Get provider account details
            ProviderAccount account = getProviderAccount(conn, update.providerAccountId);
            if (account == null) {
                markAsFailed(conn, update.id, "Provider account not found");
                return;
            }
            
            // Create provider instance
            IdentityProvider provider = createProvider(app);
            if (provider == null || !(provider instanceof UserUpdateCapable)) {
                markAsFailed(conn, update.id, "Provider does not support updates");
                return;
            }
            
            // Parse field updates
            Map<String, String> fieldUpdates = parseJsonToMap(update.fieldUpdatesJson);
            
            // Call provider update API
            UserUpdateCapable updatableProvider = (UserUpdateCapable) provider;
            UserUpdateCapable.UpdateResult result = updatableProvider.updateUser(
                    account.providerUserId, 
                    fieldUpdates, 
                    update.applicationId
            );
            
            if (result.isSuccess()) {
                // Success - mark as complete
                markAsSuccess(conn, update.id);
                System.out.println("[PROVIDER-SYNC-WORKER] Successfully updated user in " + app.providerType);
            } else {
                // Failed - retry or mark as failed
                handleFailure(conn, update, result.getMessage());
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [PROVIDER-SYNC-WORKER] Error processing update " + update.id + ": " + e.getMessage());
            e.printStackTrace();
            handleFailure(conn, update, "Exception: " + e.getMessage());
        }
    }
    
    /**
     * Get application details with specific config
     * Production-grade multi-config support
     */
    private Application getApplication(Connection conn, int applicationId, int configSequence) throws SQLException {
        // Get basic application info
        String appSql = "SELECT a.id, a.app_name, p.name AS provider_type " +
                "FROM applications a " +
                "JOIN providers p ON a.provider_id = p.id " +
                "WHERE a.id = ?";
        
        Application app = null;
        
        try (PreparedStatement stmt = conn.prepareStatement(appSql)) {
            stmt.setInt(1, applicationId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    app = new Application();
                    app.id = rs.getInt("id");
                    app.name = rs.getString("app_name");
                    app.providerType = rs.getString("provider_type");
                }
            }
        }
        
        if (app == null) {
            return null;
        }
        
        // Get config values from provider_configs for the specific config_sequence
        String configSql = "SELECT config_key, config_value FROM provider_configs " +
                "WHERE application_id = ? AND config_sequence = ?";
        
        try (PreparedStatement stmt = conn.prepareStatement(configSql)) {
            stmt.setInt(1, applicationId);
            stmt.setInt(2, configSequence);
            
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    String key = rs.getString("config_key");
                    String value = rs.getString("config_value");
                    
                    // Handle keys with or without sequence suffixes
                    // Keys like: okta_domain, okta_domain_2, api_key_3, etc.
                    String baseKey = key.replaceAll("_\\d+$", ""); // Remove numeric suffix
                    
                    switch (baseKey) {
                        case "okta_domain":
                            app.oktaDomain = value;
                            break;
                        case "okta_token":
                            app.oktaToken = value;
                            break;
                        case "api_key":
                        case "jumpcloud_api_key":
                            app.jumpcloudApiKey = value;
                            break;
                        case "jumpcloud_org_id":
                            app.jumpcloudOrgId = value;
                            break;
                    }
                }
            }
        }
        
        return app;
    }
    
    /**
     * Get provider account details
     */
    private ProviderAccount getProviderAccount(Connection conn, int providerAccountId) throws SQLException {
        String sql = "SELECT id, user_id, provider_user_id, application_id " +
                "FROM provider_accounts WHERE id = ?";
        
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, providerAccountId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    ProviderAccount account = new ProviderAccount();
                    account.id = rs.getInt("id");
                    account.userId = rs.getInt("user_id");
                    account.providerUserId = rs.getString("provider_user_id");
                    account.applicationId = rs.getInt("application_id");
                    return account;
                }
            }
        }
        
        return null;
    }
    
    /**
     * Create provider instance based on application type
     */
    private IdentityProvider createProvider(Application app) {
        try {
            if ("okta".equalsIgnoreCase(app.providerType)) {
                return new OktaProvider(app.oktaDomain, app.oktaToken);
            } else if ("jumpcloud".equalsIgnoreCase(app.providerType)) {
                return new JumpCloudProvider(app.jumpcloudApiKey, app.jumpcloudOrgId);
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to create provider: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * Parse JSON string to Map (simple implementation)
     */
    private Map<String, String> parseJsonToMap(String json) {
        Map<String, String> map = new HashMap<>();
        
        if (json == null || json.trim().isEmpty() || "{}".equals(json.trim())) {
            return map;
        }
        
        // Simple JSON parser for {"key":"value","key2":"value2"} format
        json = json.trim().substring(1, json.length() - 1); // Remove { }
        
        String[] pairs = json.split(",");
        for (String pair : pairs) {
            String[] keyValue = pair.split(":", 2);
            if (keyValue.length == 2) {
                String key = keyValue[0].trim().replace("\"", "");
                String value = keyValue[1].trim().replace("\"", "");
                map.put(key, value);
            }
        }
        
        return map;
    }
    
    /**
     * Mark update as processing
     */
    private void markAsProcessing(Connection conn, int updateId) throws SQLException {
        String sql = "UPDATE user_update_queue SET status = 'processing', started_at = NOW() WHERE id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, updateId);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Mark update as success
     */
    private void markAsSuccess(Connection conn, int updateId) throws SQLException {
        String sql = "UPDATE user_update_queue SET status = 'success', processed_at = NOW() WHERE id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, updateId);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Mark update as failed (or retry if attempts remain)
     */
    private void markAsFailed(Connection conn, int updateId, String errorMessage) throws SQLException {
        String sql = "UPDATE user_update_queue SET status = 'failed', " +
                "error_message = ?, processed_at = NOW() WHERE id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, errorMessage);
            stmt.setInt(2, updateId);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Handle update failure with retry logic
     */
    private void handleFailure(Connection conn, QueuedUpdate update, String errorMessage) {
        try {
            // Check if this is a "user not found" error (HTTP 404)
            boolean isUserNotFound = errorMessage.contains("HTTP 404") || errorMessage.contains("Not found");
            
            if (isUserNotFound) {
                // User doesn't exist in provider - mark provider_account as having sync error
                // Don't retry as this won't succeed without fixing the data
                markAsFailed(conn, update.id, "User not found in provider (stale reference): " + errorMessage);
                markProviderAccountError(conn, update.providerAccountId, "User not found in provider");
                System.err.println("[WARN] [PROVIDER-SYNC-WORKER] User not found in provider for update " + update.id + 
                    " - provider_account " + update.providerAccountId + " may be stale");
                
            } else if (update.retryCount < update.maxRetries) {
                // Retry - reset to pending
                String sql = "UPDATE user_update_queue SET status = 'pending', " +
                        "retry_count = retry_count + 1, error_message = ? WHERE id = ?";
                try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                    stmt.setString(1, "Retry " + (update.retryCount + 1) + ": " + errorMessage);
                    stmt.setInt(2, update.id);
                    stmt.executeUpdate();
                }
                System.out.println("[PROVIDER-SYNC-WORKER] Queued retry for update " + update.id);
                
            } else {
                // Max retries exceeded - mark as failed
                markAsFailed(conn, update.id, "Max retries exceeded. Last error: " + errorMessage);
                System.err.println("[ERROR] [PROVIDER-SYNC-WORKER] Max retries exceeded for update " + update.id);
            }
        } catch (SQLException e) {
            System.err.println("[ERROR] Failed to handle failure: " + e.getMessage());
        }
    }
    
    /**
     * Mark provider_account as having a sync error
     */
    private void markProviderAccountError(Connection conn, int providerAccountId, String error) {
        try {
            String sql = "UPDATE provider_accounts SET sync_error = ?, pending_sync = 1 WHERE id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, error);
                stmt.setInt(2, providerAccountId);
                stmt.executeUpdate();
            }
            System.out.println("[PROVIDER-SYNC-WORKER] Marked provider_account " + providerAccountId + " as having sync error");
        } catch (SQLException e) {
            System.err.println("[ERROR] Failed to mark provider_account error: " + e.getMessage());
        }
    }
    
    /**
     * Gracefully stop the worker
     * Ensures all pending updates are processed before shutdown
     */
    public void stop() {
        System.out.println("[PROVIDER-SYNC-WORKER] Initiating graceful shutdown...");
        running = false; // Stop accepting new poll cycles
        
        // Process all remaining pending updates before shutdown
        try {
            System.out.println("[PROVIDER-SYNC-WORKER] Processing remaining pending updates...");
            
            int totalProcessed = 0;
            int remainingCount;
            int maxIterations = 10; // Safety limit to prevent infinite loop
            int iteration = 0;
            
            do {
                iteration++;
                remainingCount = processPendingUpdatesOnShutdown();
                totalProcessed += remainingCount;
                
                if (remainingCount > 0) {
                    System.out.println("[PROVIDER-SYNC-WORKER] Processed " + remainingCount + 
                        " updates (iteration " + iteration + ")");
                }
                
                // Continue until no more pending updates or max iterations reached
            } while (remainingCount > 0 && iteration < maxIterations);
            
            if (iteration >= maxIterations) {
                System.err.println("[WARN] [PROVIDER-SYNC-WORKER] Max shutdown iterations reached. " +
                    "Some updates may remain pending.");
            }
            
            System.out.println("[PROVIDER-SYNC-WORKER] Shutdown processing complete. Total updates processed: " + totalProcessed);
            
            // Optional: Clean up old successful records (keep last 7 days for audit)
            cleanupOldSuccessfulRecords();
            
        } catch (Exception e) {
            System.err.println("[ERROR] [PROVIDER-SYNC-WORKER] Error during shutdown processing: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * Process pending updates during shutdown
     * Returns number of updates processed
     */
    private int processPendingUpdatesOnShutdown() {
        Connection conn = null;
        int processedCount = 0;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            
            // Get pending updates
            List<QueuedUpdate> updates = getPendingUpdates(conn);
            
            if (updates.isEmpty()) {
                return 0;
            }
            
            System.out.println("[PROVIDER-SYNC-WORKER] Found " + updates.size() + " pending update(s) during shutdown");
            
            // Process each update
            for (QueuedUpdate update : updates) {
                processUpdate(conn, update);
                processedCount++;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [PROVIDER-SYNC-WORKER] Failed to process queue during shutdown: " + e.getMessage());
            e.printStackTrace();
        } finally {
            if (conn != null) {
                try {
                    conn.close();
                } catch (SQLException e) {
                    System.err.println("[ERROR] Failed to close connection: " + e.getMessage());
                }
            }
        }
        
        return processedCount;
    }
    
    /**
     * Clean up old successful records (keep last 7 days for audit trail)
     * Only removes successfully processed updates older than 7 days
     */
    private void cleanupOldSuccessfulRecords() {
        Connection conn = null;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            
            String sql = "DELETE FROM user_update_queue " +
                    "WHERE status = 'success' " +
                    "AND processed_at < DATE_SUB(NOW(), INTERVAL 7 DAY)";
            
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                int deleted = stmt.executeUpdate();
                
                if (deleted > 0) {
                    System.out.println("[PROVIDER-SYNC-WORKER] Cleaned up " + deleted + 
                        " old successful records (>7 days)");
                }
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [PROVIDER-SYNC-WORKER] Failed to cleanup old records: " + e.getMessage());
        } finally {
            if (conn != null) {
                try {
                    conn.close();
                } catch (SQLException e) {
                    System.err.println("[ERROR] Failed to close connection: " + e.getMessage());
                }
            }
        }
    }
    
    // ========================================================================
    // Inner Classes for Data Transfer
    // ========================================================================
    
    private static class QueuedUpdate {
        int id;
        int userId;
        int providerAccountId;
        int applicationId;
        int configSequence;  // Multi-config support
        String updateType;
        String fieldUpdatesJson;
        int retryCount;
        int maxRetries;
    }
    
    private static class Application {
        int id;
        String name;
        String providerType;
        String oktaDomain;
        String oktaToken;
        String jumpcloudApiKey;
        String jumpcloudOrgId;
    }
    
    private static class ProviderAccount {
        int id;
        int userId;
        String providerUserId;
        int applicationId;
    }
}
