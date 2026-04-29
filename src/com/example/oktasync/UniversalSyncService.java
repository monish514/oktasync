package com.example.oktasync;


import org.json.JSONArray;
import org.json.JSONObject;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.logging.Logger;
import java.util.logging.Level;

/**
 * Universal sync service that works with any identity provider
 * Handles user and event synchronization using provider-specific implementations
 * 
 * v2.2: Migrated to in-memory event processing with incremental sync
 */
public class UniversalSyncService {
    private static final Logger LOGGER = Logger.getLogger(UniversalSyncService.class.getName());

    private Connection conn;
    private final IdentityProvider provider;
    private final String providerType;
    private final int applicationId;
    private final String applicationName;
    private final int configRowId; // v2.2: Track config ID for incremental sync
    private int configSequence = 1; // Config sequence for multi-config support (default=1)
    
    // v2.2: EventData class and BATCH_SIZE removed - events no longer stored in database


    public static class SyncSummary {
        private final boolean success;
        private final int usersSynced;
        private final int eventsSynced;
        private final long durationMillis;
        private final String triggeredBy;
        private final String errorMessage;

        public SyncSummary(boolean success, int usersSynced, int eventsSynced, long durationMillis,
                           String triggeredBy, String errorMessage) {
            this.success = success;
            this.usersSynced = usersSynced;
            this.eventsSynced = eventsSynced;
            this.durationMillis = durationMillis;
            this.triggeredBy = triggeredBy;
            this.errorMessage = errorMessage;
        }

        public boolean isSuccess() {
            return success;
        }

        public int getUsersSynced() {
            return usersSynced;
        }

        public int getEventsSynced() {
            return eventsSynced;
        }

        public long getDurationMillis() {
            return durationMillis;
        }

        public String getTriggeredBy() {
            return triggeredBy;
        }

        public String getErrorMessage() {
            return errorMessage;
        }
    }

    /**
     * v2.2: Constructor with configRowId for incremental sync tracking
     */
    public UniversalSyncService(IdentityProvider provider, String providerType, int applicationId, String applicationName, int configRowId) {
        this.provider = provider;
        this.providerType = providerType;
        this.applicationId = applicationId;
        this.applicationName = applicationName;
        this.configRowId = configRowId;
        
        // Load config_sequence from provider_configs table
        try {
            DatabaseConnection db = DatabaseConnection.getInstance();
            this.configSequence = db.getConfigSequence(configRowId);
            System.out.println("[DEBUG] UniversalSyncService initialized: app=" + applicationId + ", configRowId=" + configRowId + ", configSeq=" + this.configSequence);
        } catch (Exception e) {
            System.err.println("[WARN] Failed to load config_sequence, using default=1: " + e.getMessage());
            this.configSequence = 1;
        }
    }

    /**
     * v2.2: Backward compatibility constructor (configRowId = -1)
     */
    public UniversalSyncService(IdentityProvider provider, String providerType, int applicationId, String applicationName) {
        this(provider, providerType, applicationId, applicationName, -1);
    }

    public SyncSummary runFullSync(String triggeredBy) {
        return runFullSync(triggeredBy, false);
    }

    public SyncSummary runFullSync(String triggeredBy, boolean forceFull) {
        long startTime = System.currentTimeMillis();
        int usersSynced = 0;
        int eventsSynced = 0;
        boolean success = false;
        String errorMessage = null;

        try {
            conn = DatabaseConnection.getInstance().getConnection();

            // Step 1: Sync users
            usersSynced = syncUsers(forceFull);

            // Step 2: Sync events (v2.2: incremental sync with last_sync_time)
            eventsSynced = syncEvents();

            success = true;

            // Record sync log
            long duration = System.currentTimeMillis() - startTime;
            recordSyncLog(triggeredBy, true, usersSynced, eventsSynced, 0, null, duration);

        } catch (Exception e) {
            errorMessage = e.getMessage();
            System.err.println("[ERROR] Sync failed: " + errorMessage);
            e.printStackTrace();

            try {
                long duration = System.currentTimeMillis() - startTime;
                recordSyncLog(triggeredBy, false, usersSynced, eventsSynced, 1, errorMessage, duration);
            } catch (Exception logEx) {
                System.err.println("[ERROR] Failed to record sync log: " + logEx.getMessage());
            }
        } finally {
            // v2.2: Always close connection to prevent leaks
            if (conn != null) {
                try {
                    conn.close();
                } catch (Exception e) {
                    System.err.println("[WARN] Failed to close connection: " + e.getMessage());
                }
            }
        }

        long totalDuration = System.currentTimeMillis() - startTime;
        return new SyncSummary(success, usersSynced, eventsSynced, totalDuration, triggeredBy, errorMessage);
    }

    private int syncUsers(boolean forceFull) throws Exception {
        String logPrefix = forceFull ? "[INFO] FORCE FULL SYNC" : "[INFO]";
        
        if (forceFull) {
            System.out.println(logPrefix + " - Fetching ALL users from " + providerType);
        }

        // Fetch users from provider
        String jsonResponse = provider.fetchUsers();
        if (jsonResponse == null || jsonResponse.trim().isEmpty()) {
            System.out.println("[INFO] No users returned from provider");
            return 0;
        }

        // Parse and save users based on provider type
        int usersSynced = 0;
        switch (providerType) {
            case "okta":
                usersSynced = syncOktaUsers(jsonResponse);
                break;
            case "jumpcloud":
                usersSynced = syncJumpCloudUsers(jsonResponse);
                break;
            case "azuread":
                usersSynced = syncAzureADUsers(jsonResponse);
                break;
            default:
                throw new IllegalArgumentException("Unknown provider type: " + providerType);
        }

        return usersSynced;
    }

    /**
     * v2.2: Sync events with incremental sync using last_sync_time
     */
    private int syncEvents() throws Exception {
        // v2.2: Get last sync time for incremental sync
        Timestamp lastSync = null;
        String since = null;
        
        if (configRowId > 0) {
            try {
                lastSync = DatabaseConnection.getLastSyncTime(configRowId);
                if (lastSync != null) {
                    since = DatabaseConnection.formatTimestampForAPI(lastSync);
                    System.out.println("[EVENTS] Fetching events since: " + since);
                }
            } catch (Exception e) {
                System.err.println("[WARN] Could not get last_sync_time: " + e.getMessage());
            }
        }

        // Fetch events from provider (with 'since' for incremental sync)
        String jsonResponse = provider.fetchEvents(since);
        if (jsonResponse == null || jsonResponse.trim().isEmpty()) {
            System.out.println("[EVENTS] No events returned from provider");
            return 0;
        }

        // Process events based on provider type
        int eventsProcessed = 0;
        
        switch (providerType) {
            case "okta":
                eventsProcessed = syncOktaEvents(jsonResponse);
                break;
            case "jumpcloud":
                eventsProcessed = syncJumpCloudEvents(jsonResponse);
                break;
            case "azuread":
                eventsProcessed = syncAzureADEvents(jsonResponse);
                break;
            default:
                System.err.println("[WARN] Unknown provider type for events: " + providerType);
                return 0;
        }
        
        // v2.2: Update last_sync_time after successful event processing
        if (configRowId > 0) {
            try {
                Timestamp newSyncTime = new Timestamp(System.currentTimeMillis());
                DatabaseConnection.updateLastSyncTime(configRowId, newSyncTime);
                System.out.println("[SYNC] Updated last_sync_time to: " + newSyncTime);
            } catch (Exception e) {
                System.err.println("[WARN] Could not update last_sync_time: " + e.getMessage());
            }
        }
        
        return eventsProcessed;
    }

    /**
     * v2.2: Process Okta events in-memory (no database storage)
     * Events are used to update user records directly
     */
    private int syncOktaEvents(String jsonResponse) throws Exception {
        JSONArray eventsArray = new JSONArray(jsonResponse);
        int eventsProcessed = 0;

        for (int i = 0; i < eventsArray.length(); i++) {
            JSONObject event = eventsArray.getJSONObject(i);
            String eventType = event.optString("eventType", "unknown");
            
            // Filter: Only process user-specific events
            if (!isUserSpecificEvent(eventType, "")) {
                continue;
            }
            
            eventsProcessed++;
            
            // v2.2: Process event to update user data directly
            // (Future enhancement: Add user update logic based on event type)
            
            // Log event for debugging (no database storage)
            if (i < 3) { // Only log first 3 events to avoid spam
                JSONObject actorObj = event.optJSONObject("actor");
                String actor = actorObj != null ? actorObj.optString("displayName", actorObj.optString("id", "")) : "";

                String target = "";
                if (event.has("target")) {
                    JSONArray targetArray = event.getJSONArray("target");
                    if (targetArray.length() > 0) {
                        JSONObject targetObj = targetArray.getJSONObject(0);
                        target = targetObj.optString("displayName", targetObj.optString("id", ""));
                    }
                }
                
                System.out.println("[EVENT] " + eventType + " | Actor: " + actor + " | Target: " + target);
            }
        }
        
        return eventsProcessed;
    }
    
    // v2.2: extractEventCategory() removed - no longer needed without event storage
    
    /**
     * Check if an event is user-specific (for filtering out system/device/admin events)
     * @param eventType The event type string (e.g., "user_created", "user_login")
     * @param resourceType The resource type (e.g., "user", "system", "group")
     * @return true if event is user-related, false otherwise
     */
    private boolean isUserSpecificEvent(String eventType, String resourceType) {
        if (eventType == null) return false;
        
        // Check resource type
        if ("user".equalsIgnoreCase(resourceType)) {
            return true;
        }
        
        // Check event type patterns
        String lowerEventType = eventType.toLowerCase();
        
        // User lifecycle events
        if (lowerEventType.startsWith("user_") || lowerEventType.startsWith("user.")) {
            return true;
        }
        
        // SSO and authentication events (user-related)
        if (lowerEventType.startsWith("sso_") || lowerEventType.startsWith("sso.")) {
            return true;
        }
        
        // Okta-style user events
        if (lowerEventType.contains("user.session") || 
            lowerEventType.contains("user.authentication") ||
            lowerEventType.contains("user.account") ||
            lowerEventType.contains("user.lifecycle")) {
            return true;
        }
        
        // JumpCloud password/login events
        if (lowerEventType.contains("password") || 
            lowerEventType.contains("login") || 
            lowerEventType.contains("logout")) {
            return true;
        }
        
        return false;
    }

    private int syncOktaUsers(String jsonResponse) throws Exception {
        JSONArray usersArray = new JSONArray(jsonResponse);
        int usersSynced = 0;

        for (int i = 0; i < usersArray.length(); i++) {
            JSONObject user = usersArray.getJSONObject(i);
            
            String providerId = user.getString("id");
            String email = "";
            String firstName = "";
            String lastName = "";
            String displayName = "";
            String status = user.optString("status", "ACTIVE");

            JSONObject profile = user.optJSONObject("profile");
            if (profile != null) {
                email = profile.optString("email", profile.optString("login", ""));
                firstName = profile.optString("firstName", "");
                lastName = profile.optString("lastName", "");
                displayName = (firstName + " " + lastName).trim();
                if (displayName.isEmpty()) {
                    displayName = email;
                }
            }

            if (email.isEmpty()) {
                continue;
            }

            saveUser(providerId, email, firstName, lastName, displayName, status);
            usersSynced++;
        }

        System.out.println("[INFO] [Okta] Fetched users successfully");
        return usersSynced;
    }

    private int syncJumpCloudUsers(String jsonResponse) throws Exception {
        JSONObject responseObj = new JSONObject(jsonResponse);
        JSONArray resultsArray = responseObj.optJSONArray("results");
        
        if (resultsArray == null) {
            resultsArray = new JSONArray(jsonResponse);
        }

        int usersSynced = 0;

        for (int i = 0; i < resultsArray.length(); i++) {
            JSONObject user = resultsArray.getJSONObject(i);
            
            String providerId = user.getString("_id");
            String email = user.optString("email", "");
            String firstName = user.optString("firstname", "");
            String lastName = user.optString("lastname", "");
            String displayName = (firstName + " " + lastName).trim();
            if (displayName.isEmpty()) {
                displayName = user.optString("username", email);
            }
            String status = user.optBoolean("activated", true) ? "ACTIVE" : "DEPROVISIONED";

            if (email.isEmpty()) {
                continue;
            }

            saveUser(providerId, email, firstName, lastName, displayName, status);
            usersSynced++;
        }

        System.out.println("[INFO] [JumpCloud] Fetched users successfully");
        return usersSynced;
    }

    private int syncAzureADUsers(String jsonResponse) {
        System.out.println("[INFO] [AzureAD] User parser not yet implemented");
        return 0;
    }

    /**
     * v2.2: Process JumpCloud events in-memory (no database storage)
     * Events are used to update user records directly
     */
    private int syncJumpCloudEvents(String jsonResponse) throws Exception {
        // JumpCloud events API returns an object with results array
        JSONArray eventsArray;
        
        try {
            if (jsonResponse.trim().startsWith("[")) {
                // Direct array response
                eventsArray = new JSONArray(jsonResponse);
            } else {
                // Object response with results/data array
                JSONObject responseObj = new JSONObject(jsonResponse);
                if (responseObj.has("results")) {
                    eventsArray = responseObj.getJSONArray("results");
                } else if (responseObj.has("data")) {
                    eventsArray = responseObj.getJSONArray("data");
                } else {
                    System.err.println("[ERROR] [JumpCloud] Unexpected events response format: " + jsonResponse.substring(0, Math.min(200, jsonResponse.length())));
                    return 0;
                }
            }
        } catch (Exception e) {
            System.err.println("[ERROR] [JumpCloud] Failed to parse events response: " + e.getMessage());
            return 0;
        }

        int eventsProcessed = 0;

        for (int i = 0; i < eventsArray.length(); i++) {
            JSONObject event = eventsArray.getJSONObject(i);
            
            // Extract event type and resource type for filtering
            String eventType = event.optString("event_type", event.optString("eventType", "unknown"));
            String resourceType = event.optString("resourceType", event.optString("resource_type", ""));
            
            // Filter: Only process user-specific events
            if (!isUserSpecificEvent(eventType, resourceType)) {
                continue;
            }
            
            eventsProcessed++;
            
            // v2.2: Process event to update user data directly
            // (Future enhancement: Add user update logic based on event type)

            // Log event for debugging (no database storage)
            if (i < 3) { // Only log first 3 events to avoid spam
                String actor = event.optString("initiated_by", "");
                JSONObject initiatedBy = event.optJSONObject("initiated_by");
                if (initiatedBy != null) {
                    actor = initiatedBy.optString("email", initiatedBy.optString("id", ""));
                }

                String target = "";
                if (event.has("resource")) {
                    JSONObject resource = event.getJSONObject("resource");
                    target = resource.optString("email", resource.optString("id", ""));
                }
                
                System.out.println("[EVENT] " + eventType + " | Actor: " + actor + " | Target: " + target);
            }
        }
        
        return eventsProcessed;
    }

    private int syncAzureADEvents(String jsonResponse) {
        System.out.println("[INFO] [AzureAD] Event parser not yet implemented");
        return 0;
    }

    // v2.2: Event storage methods removed - events now processed in-memory only
    // Removed: getLastEventTimestamp() - replaced by DatabaseConnection.getLastSyncTime()
    // Removed: saveEvent() - events no longer stored in database
    // Removed: batchSaveEvents() - events no longer stored in database

    private void recordSyncLog(String triggeredBy, boolean success, int usersSynced, int eventsSynced,
                               int errorCount, String errorMessage, long durationMs) {
        String sql = "INSERT INTO sync_logs (application_id, sync_type, status, users_synced, events_synced, errors_count, error_message, duration_ms, triggered_by, started_at, completed_at) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)";

        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setString(2, "full");
            stmt.setString(3, success ? "success" : "failed");
            stmt.setInt(4, usersSynced);
            stmt.setInt(5, eventsSynced);
            stmt.setInt(6, errorCount);
            stmt.setString(7, errorMessage);
            stmt.setLong(8, durationMs);
            stmt.setString(9, triggeredBy);
            stmt.executeUpdate();
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to record sync log: " + e.getMessage());
        }
    }

    private Timestamp getLastSuccessfulSyncTime() throws Exception {
        String sql = "SELECT completed_at FROM sync_logs WHERE application_id = ? AND status = 'success' ORDER BY completed_at DESC LIMIT 1";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getTimestamp("completed_at");
                }
            }
        }
        return null;
    }

    private void saveUser(String providerId, String email, String firstName, String lastName,
                          String displayName, String status) throws Exception {
        String nameToPersist = displayName;
        if (nameToPersist == null || nameToPersist.trim().isEmpty()) {
            nameToPersist = (firstName + " " + lastName).trim();
        }

        // Normalize email to lowercase for consistent mapping
        String normalizedEmail = email != null ? email.trim().toLowerCase() : null;
        if (normalizedEmail == null || normalizedEmail.isEmpty()) {
            System.err.println("[WARN] Skipping user with no email: " + providerId);
            return;
        }

        // Step 1: Ensure canonical user exists
        DatabaseConnection db = DatabaseConnection.getInstance();
        Integer userId = db.ensureCanonicalUser(normalizedEmail, firstName, lastName, nameToPersist, providerId);
        if (userId == null) {
            System.err.println("[ERROR] Failed to create/get canonical user for: " + normalizedEmail);
            return;
        }

        // Step 2: Get provider ID
        Integer providerIdInt = db.getProviderId(providerType);
        if (providerIdInt == null) {
            System.err.println("[ERROR] Unknown provider type: " + providerType);
            return;
        }

        // Step 3: Upsert provider account (with raw JSON profile)
        JSONObject rawProfile = new JSONObject();
        rawProfile.put("provider_user_id", providerId);
        rawProfile.put("email", email);
        rawProfile.put("first_name", firstName);
        rawProfile.put("last_name", lastName);
        rawProfile.put("display_name", nameToPersist);
        rawProfile.put("status", status);

        // Get provider_config_id for this config_sequence
        Integer providerConfigId = db.getProviderConfigId(applicationId, this.configSequence);
        
        // DEBUG: Log what we're using for config tracking
        LOGGER.info("[saveUser] app=" + applicationId + ", configSeq=" + this.configSequence + 
                   ", providerConfigId=" + providerConfigId + ", email=" + normalizedEmail + 
                   ", providerId=" + providerId);
        
        if (providerConfigId == null) {
            String errorMsg = "[saveUser] CRITICAL: getProviderConfigId returned NULL for app=" + 
                            applicationId + ", configSeq=" + this.configSequence;
            LOGGER.severe(errorMsg);
            throw new RuntimeException(errorMsg);
        }
        
        Integer accountId = db.upsertProviderAccount(
            userId, providerIdInt, applicationId,
            providerId, normalizedEmail, providerId,
            rawProfile.toString(), this.configSequence, providerConfigId
        );

        if (accountId == null) {
            // CRITICAL: Provider account creation failed!
            System.err.println("[ERROR] Failed to create provider_account for user: " + normalizedEmail);
            System.err.println("[ERROR] This creates an orphaned user (id=" + userId + ") in users table!");
            throw new RuntimeException("Failed to create provider_account for user " + normalizedEmail + 
                                     ". Orphaned user created with id=" + userId);
        }

        // Step 4: Ensure user mapping exists (for deduplication) - CONFIG-AWARE!
        MappingManager.ensureMapping(conn, accountId, applicationId, providerIdInt, 
                                    this.configSequence, providerId, normalizedEmail, userId);
    }

    private void deleteUser(String providerId) throws Exception {
        // Get provider ID
        DatabaseConnection db = DatabaseConnection.getInstance();
        Integer providerIdInt = db.getProviderId(providerType);
        if (providerIdInt == null) {
            System.err.println("[ERROR] Unknown provider type: " + providerType);
            return;
        }
        
        String sql = "DELETE FROM provider_accounts WHERE application_id = ? AND provider_id = ? AND provider_user_id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setInt(2, providerIdInt);
            stmt.setString(3, providerId);
            int deleted = stmt.executeUpdate();
            if (deleted > 0) {
                System.out.println("[INFO] Deleted provider account: " + providerId);
            }
        }
    }

    private void appendMessage(StringBuilder builder, String message) {
        if (message == null || message.trim().isEmpty()) {
            return;
        }
        if (builder.length() > 0) {
            builder.append(" | ");
        }
        builder.append(message);
    }

    // v2.2: parseTimestamp() and currentTimestamp() removed - no longer needed without event storage
}
