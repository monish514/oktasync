package com.example.oktasync;

import java.sql.*;
import java.util.*;

/**
 * Service class to handle user data updates with cross-platform synchronization
 * 
 * This service provides the core business logic for editing user data:
 * 1. Validates proposed changes
 * 2. Updates canonical user record in database
 * 3. Queues updates for provider synchronization
 * 4. Tracks audit trail
 * 
 * Internal Flow:
 * ============
 * User Edit Request (EditUserServlet)
 *   ↓
 * UserUpdateService.updateUser()
 *   ├─ Validate changes (check required fields, format)
 *   ├─ Update canonical user in 'users' table
 *   ├─ Update provider_accounts table
 *   ├─ Queue updates in 'user_update_queue' table
 *   └─ Log audit trail in 'user_update_audit' table
 *   ↓
 * ProviderSyncWorker (background thread)
 *   ├─ Poll user_update_queue for pending updates
 *   ├─ For each queued update:
 *   │   ├─ Get provider instance (Okta/JumpCloud)
 *   │   ├─ Call provider.updateUser()
 *   │   ├─ Update queue status (success/failed)
 *   │   └─ Handle retries if failed
 *   └─ Cleanup processed queue entries
 * 
 * @author OktaSync Team
 * @version 2.3
 * @since 2025-11-13
 */
public class UserUpdateService {
    
    /**
     * Update a user's data with optional multi-platform sync
     * 
     * @param userId Canonical user ID from 'users' table
     * @param updates Map of field names to new values
     * @param updateScope "single_app" or "all_apps"
     * @param applicationId Application ID (required if scope is single_app)
     * @param updatedBy Username/email of person making the update
     * @return UpdateResult with success/failure details
     */
    public UpdateResult updateUser(int userId, Map<String, String> updates, 
                                    String updateScope, Integer applicationId, 
                                    String updatedBy) {
        Connection conn = null;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            conn.setAutoCommit(false); // Start transaction
            
            System.out.println("[USER-UPDATE] Starting update for user ID: " + userId);
            System.out.println("[USER-UPDATE] Scope: " + updateScope + ", Application: " + applicationId);
            System.out.println("[USER-UPDATE] Updates: " + updates);
            
            // Step 1: Validate the user exists
            if (!userExists(conn, userId)) {
                return new UpdateResult(false, "User not found with ID: " + userId);
            }
            
            // Step 2: Validate the updates
            ValidationResult validation = validateUpdates(updates);
            if (!validation.isValid()) {
                return new UpdateResult(false, "Validation failed: " + validation.getErrorMessage());
            }
            
            // Step 3: Get original values for audit trail
            Map<String, String> originalValues = getUserValues(conn, userId);
            
            // Step 4: Update canonical user in 'users' table
            boolean canonicalUpdated = updateCanonicalUser(conn, userId, updates, updatedBy);
            if (!canonicalUpdated) {
                conn.rollback();
                return new UpdateResult(false, "Failed to update canonical user record");
            }
            
            // Step 5: Queue updates for provider synchronization
            boolean queued = queueProviderUpdates(conn, userId, updates, updateScope, 
                                                   applicationId, updatedBy, originalValues);
            if (!queued) {
                conn.rollback();
                return new UpdateResult(false, "Failed to queue provider updates");
            }
            
            // Step 6: Log audit trail
            logAuditTrail(conn, userId, applicationId, updates, originalValues, updateScope, updatedBy);
            
            // Step 7: Commit transaction
            conn.commit();
            
            System.out.println("[USER-UPDATE] Successfully updated user ID: " + userId);
            
            String message = String.format("User updated successfully. Changes will be synced to %s.",
                    updateScope.equals("single_app") ? "selected application" : "all applications");
            
            return new UpdateResult(true, message, userId, updates);
            
        } catch (Exception e) {
            System.err.println("[ERROR] [USER-UPDATE] Failed to update user: " + e.getMessage());
            e.printStackTrace();
            
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    System.err.println("[ERROR] Rollback failed: " + rollbackEx.getMessage());
                }
            }
            
            return new UpdateResult(false, "Update failed: " + e.getMessage());
            
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(true);
                    conn.close();
                } catch (SQLException e) {
                    System.err.println("[ERROR] Failed to close connection: " + e.getMessage());
                }
            }
        }
    }
    
    /**
     * Check if user exists in database
     */
    private boolean userExists(Connection conn, int userId) throws SQLException {
        String sql = "SELECT id FROM users WHERE id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }
    
    /**
     * Get current user values for audit trail
     */
    private Map<String, String> getUserValues(Connection conn, int userId) throws SQLException {
        Map<String, String> values = new HashMap<>();
        
        String sql = "SELECT email, first_name, last_name, display_name FROM users WHERE id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    values.put("email", rs.getString("email"));
                    values.put("first_name", rs.getString("first_name"));
                    values.put("last_name", rs.getString("last_name"));
                    values.put("display_name", rs.getString("display_name"));
                }
            }
        }
        
        return values;
    }
    
    /**
     * Validate proposed updates
     */
    private ValidationResult validateUpdates(Map<String, String> updates) {
        List<String> errors = new ArrayList<>();
        
        if (updates == null || updates.isEmpty()) {
            errors.add("No updates provided");
            return new ValidationResult(false, errors);
        }
        
        // Validate email if present
        if (updates.containsKey("email")) {
            String email = updates.get("email");
            if (email == null || email.trim().isEmpty()) {
                errors.add("Email cannot be empty");
            } else if (!email.matches("^[A-Za-z0-9+_.-]+@(.+)$")) {
                errors.add("Invalid email format");
            }
        }
        
        // Validate first name if present
        if (updates.containsKey("first_name")) {
            String firstName = updates.get("first_name");
            if (firstName == null || firstName.trim().isEmpty()) {
                errors.add("First name cannot be empty");
            } else if (firstName.length() > 100) {
                errors.add("First name too long (max 100 characters)");
            }
        }
        
        // Validate last name if present
        if (updates.containsKey("last_name")) {
            String lastName = updates.get("last_name");
            if (lastName == null || lastName.trim().isEmpty()) {
                errors.add("Last name cannot be empty");
            } else if (lastName.length() > 100) {
                errors.add("Last name too long (max 100 characters)");
            }
        }
        
        // Validate display name if present
        if (updates.containsKey("display_name")) {
            String displayName = updates.get("display_name");
            if (displayName != null && displayName.length() > 200) {
                errors.add("Display name too long (max 200 characters)");
            }
        }
        
        return new ValidationResult(errors.isEmpty(), errors);
    }
    
    /**
     * Update the canonical user record in 'users' table
     */
    private boolean updateCanonicalUser(Connection conn, int userId, 
                                         Map<String, String> updates, 
                                         String updatedBy) throws SQLException {
        StringBuilder sql = new StringBuilder("UPDATE users SET ");
        List<String> setClauses = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        
        // Build dynamic UPDATE statement based on provided fields
        if (updates.containsKey("email")) {
            setClauses.add("email = ?");
            values.add(updates.get("email"));
        }
        if (updates.containsKey("first_name")) {
            setClauses.add("first_name = ?");
            values.add(updates.get("first_name"));
        }
        if (updates.containsKey("last_name")) {
            setClauses.add("last_name = ?");
            values.add(updates.get("last_name"));
        }
        if (updates.containsKey("display_name")) {
            setClauses.add("display_name = ?");
            values.add(updates.get("display_name"));
        }
        
        if (setClauses.isEmpty()) {
            return true; // No fields to update
        }
        
        // Add updated_at timestamp
        setClauses.add("updated_at = NOW()");
        
        sql.append(String.join(", ", setClauses));
        sql.append(" WHERE id = ?");
        values.add(userId);
        
        try (PreparedStatement stmt = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < values.size(); i++) {
                stmt.setObject(i + 1, values.get(i));
            }
            
            int rowsUpdated = stmt.executeUpdate();
            System.out.println("[USER-UPDATE] Updated " + rowsUpdated + " canonical user record(s)");
            
            return rowsUpdated > 0;
        }
    }
    
    /**
     * Queue updates to be pushed to identity providers
     * 
     * This method inserts records into user_update_queue table.
     * ProviderSyncWorker will poll this table and push changes to providers.
     */
    private boolean queueProviderUpdates(Connection conn, int userId, 
                                          Map<String, String> updates,
                                          String updateScope, Integer applicationId,
                                          String updatedBy, Map<String, String> originalValues) throws SQLException {
        
        // Build JSON for field_updates
        String updatesJson = mapToJson(updates);
        String originalJson = mapToJson(originalValues);
        
        if ("single_app".equals(updateScope)) {
            // Queue update for single application
            return queueSingleAppUpdate(conn, userId, applicationId, updates, 
                                         updatesJson, originalJson, updatedBy);
        } else if ("all_apps".equals(updateScope)) {
            // Queue updates for all applications where user exists
            return queueAllAppsUpdate(conn, userId, updatesJson, originalJson, updatedBy);
        }
        
        return false;
    }
    
    /**
     * Queue update for a single application
     */
    private boolean queueSingleAppUpdate(Connection conn, int userId, int applicationId,
                                          Map<String, String> updates, String updatesJson,
                                          String originalJson, String updatedBy) throws SQLException {
        
        // Get provider_account_id and config_sequence for this user + application
        String sql = "SELECT id, config_sequence FROM provider_accounts WHERE user_id = ? AND application_id = ? LIMIT 1";
        
        Integer providerAccountId = null;
        Integer configSequence = null;
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            stmt.setInt(2, applicationId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    providerAccountId = rs.getInt("id");
                    configSequence = rs.getInt("config_sequence");
                }
            }
        }
        
        if (providerAccountId == null) {
            System.err.println("[WARN] No provider account found for user " + userId + " in app " + applicationId);
            return false;
        }
        
        // Insert into queue
        String insertSql = "INSERT INTO user_update_queue " +
                "(user_id, provider_account_id, application_id, config_sequence, update_type, field_updates, " +
                "original_values, status, created_by) " +
                "VALUES (?, ?, ?, ?, 'single_app', ?, ?, 'pending', ?)";
        
        try (PreparedStatement stmt = conn.prepareStatement(insertSql)) {
            stmt.setInt(1, userId);
            stmt.setInt(2, providerAccountId);
            stmt.setInt(3, applicationId);
            stmt.setInt(4, configSequence != null ? configSequence : 1);
            stmt.setString(5, updatesJson);
            stmt.setString(6, originalJson);
            stmt.setString(7, updatedBy);
            
            int inserted = stmt.executeUpdate();
            System.out.println("[USER-UPDATE] Queued update for application " + applicationId + " (config " + configSequence + ")");
            
            return inserted > 0;
        }
    }
    
    /**
     * Queue updates for all applications where user has accounts
     */
    private boolean queueAllAppsUpdate(Connection conn, int userId, String updatesJson,
                                        String originalJson, String updatedBy) throws SQLException {
        
        // Get all provider accounts for this user with config_sequence
        String sql = "SELECT id, application_id, config_sequence FROM provider_accounts WHERE user_id = ?";
        List<Map<String, Integer>> accounts = new ArrayList<>();
        
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    Map<String, Integer> account = new HashMap<>();
                    account.put("id", rs.getInt("id"));
                    account.put("application_id", rs.getInt("application_id"));
                    account.put("config_sequence", rs.getInt("config_sequence"));
                    accounts.add(account);
                }
            }
        }
        
        if (accounts.isEmpty()) {
            System.err.println("[WARN] No provider accounts found for user " + userId);
            return false;
        }
        
        // Insert queue entry for each application
        String insertSql = "INSERT INTO user_update_queue " +
                "(user_id, provider_account_id, application_id, config_sequence, update_type, field_updates, " +
                "original_values, status, created_by) " +
                "VALUES (?, ?, ?, ?, 'all_apps', ?, ?, 'pending', ?)";
        
        try (PreparedStatement stmt = conn.prepareStatement(insertSql)) {
            for (Map<String, Integer> account : accounts) {
                stmt.setInt(1, userId);
                stmt.setInt(2, account.get("id"));
                stmt.setInt(3, account.get("application_id"));
                stmt.setInt(4, account.get("config_sequence") != null ? account.get("config_sequence") : 1);
                stmt.setString(5, updatesJson);
                stmt.setString(6, originalJson);
                stmt.setString(7, updatedBy);
                stmt.addBatch();
            }
            
            int[] results = stmt.executeBatch();
            System.out.println("[USER-UPDATE] Queued updates for " + results.length + " applications");
            
            return results.length > 0;
        }
    }
    
    /**
     * Log update to audit trail
     */
    private void logAuditTrail(Connection conn, int userId, Integer applicationId,
                                Map<String, String> updates, Map<String, String> originalValues,
                                String scope, String updatedBy) throws SQLException {
        
        String sql = "INSERT INTO user_update_audit " +
                "(user_id, update_id, field_name, old_value, new_value, " +
                "update_type, applications_affected, updated_by, status) " +
                "VALUES (?, NULL, ?, ?, ?, ?, ?, ?, 'success')";
        
        // Build applications affected string
        String appsAffected;
        if (scope.equals("all_apps")) {
            appsAffected = "All applications";
        } else if (applicationId != null) {
            appsAffected = "Application ID: " + applicationId;
        } else {
            appsAffected = "Unknown";
        }
        
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (Map.Entry<String, String> entry : updates.entrySet()) {
                String fieldName = entry.getKey();
                String newValue = entry.getValue();
                String oldValue = originalValues.get(fieldName);
                
                stmt.setInt(1, userId);
                stmt.setString(2, fieldName);
                stmt.setString(3, oldValue);
                stmt.setString(4, newValue);
                stmt.setString(5, scope);
                stmt.setString(6, appsAffected);
                stmt.setString(7, updatedBy);
                stmt.addBatch();
            }
            
            stmt.executeBatch();
            System.out.println("[USER-UPDATE] Logged audit trail for " + updates.size() + " field(s)");
        }
    }
    
    /**
     * Helper: Convert map to JSON string (simple implementation)
     */
    private String mapToJson(Map<String, String> map) {
        if (map == null || map.isEmpty()) {
            return "{}";
        }
        
        StringBuilder json = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (!first) json.append(",");
            json.append("\"").append(entry.getKey()).append("\":");
            json.append("\"").append(escapeJson(entry.getValue())).append("\"");
            first = false;
        }
        json.append("}");
        
        return json.toString();
    }
    
    /**
     * Helper: Escape JSON special characters
     */
    private String escapeJson(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
                    .replace("\t", "\\t");
    }
    
    /**
     * Inner class for validation results
     */
    public static class ValidationResult {
        private boolean valid;
        private List<String> errors;
        
        public ValidationResult(boolean valid, List<String> errors) {
            this.valid = valid;
            this.errors = errors != null ? errors : new ArrayList<>();
        }
        
        public boolean isValid() { return valid; }
        public List<String> getErrors() { return errors; }
        public String getErrorMessage() { return String.join("; ", errors); }
    }
    
    /**
     * Inner class for update results
     */
    public static class UpdateResult {
        private boolean success;
        private String message;
        private Integer userId;
        private Map<String, String> updatedFields;
        
        public UpdateResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
        
        public UpdateResult(boolean success, String message, Integer userId, Map<String, String> updatedFields) {
            this.success = success;
            this.message = message;
            this.userId = userId;
            this.updatedFields = updatedFields;
        }
        
        public boolean isSuccess() { return success; }
        public String getMessage() { return message; }
        public Integer getUserId() { return userId; }
        public Map<String, String> getUpdatedFields() { return updatedFields; }
    }
}
