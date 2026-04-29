package com.example.oktasync;

import java.sql.*;
import java.util.*;
import java.util.logging.Logger;

/**
 * MappingManager v2.4 - FIXED VERSION with Config-Aware Mapping
 * 
 * CRITICAL FIXES:
 * - Users from different config_sequences are kept SEPARATE (not merged)
 * - Uses provider_config_id for precise tracking
 * - Respects config boundaries when matching users
 * - Prevents incorrect cross-config user merging
 * 
 * MAPPING STRATEGY:
 * - Same email + SAME config_sequence = SAME mapping (merged user)
 * - Same email + DIFFERENT config_sequence = DIFFERENT mappings (separate users)
 * 
 * Example:
 *   user@example.com from Config 1 → Mapping A
 *   user@example.com from Config 2 → Mapping B (SEPARATE!)
 * 
 * This prevents the bug where users from different Okta orgs/JumpCloud tenants
 * were incorrectly being treated as the same person.
 * 
 * @author OktaSync Team
 * @version 2.4
 * @since 2025-11-13
 */
public class MappingManager {
    private static final Logger logger = Logger.getLogger(MappingManager.class.getName());
    
    /**
     * Find existing mapping ID by provider account ID
     * 
     * @param conn Database connection
     * @param providerAccountId Provider account ID
     * @return Mapping ID if found, null otherwise
     */
    public static Integer findMappingIdByProviderAccount(Connection conn, int providerAccountId) throws SQLException {
        String sql = "SELECT mapping_id FROM mapping_members WHERE provider_account_id = ?";
        PreparedStatement stmt = null;
        ResultSet rs = null;
        
        try {
            stmt = conn.prepareStatement(sql);
            stmt.setInt(1, providerAccountId);
            rs = stmt.executeQuery();
            
            if (rs.next()) {
                return rs.getInt("mapping_id");
            }
            return null;
        } finally {
            closeQuietly(rs);
            closeQuietly(stmt);
        }
    }
    
    /**
     * Find existing mapping ID by email AND config_sequence (CONFIG-AWARE!)
     * 
     * This is the CRITICAL FIX: We only match users with the SAME email
     * AND the SAME config_sequence. This prevents users from different
     * provider configurations from being incorrectly merged.
     * 
     * @param conn Database connection
     * @param email Email address to search for
     * @param applicationId Application ID
     * @param configSequence Config sequence number (1, 2, 3, etc.)
     * @return Mapping ID if found, null otherwise
     */
    public static Integer findMappingIdByEmailAndConfig(Connection conn, String email, 
                                                        int applicationId, int configSequence) 
            throws SQLException {
        if (email == null || email.trim().isEmpty()) {
            return null;
        }
        
        // Find mappings where:
        // 1. mapping_name matches email (case-insensitive)
        // 2. At least one member has this application_id
        // 3. At least one member has this config_sequence
        String sql = "SELECT DISTINCT um.id " +
                     "FROM user_mappings um " +
                     "JOIN mapping_members mm ON mm.mapping_id = um.id " +
                     "JOIN provider_accounts pa ON pa.id = mm.provider_account_id " +
                     "WHERE LOWER(um.mapping_name) = LOWER(?) " +
                     "AND pa.application_id = ? " +
                     "AND pa.config_sequence = ? " +
                     "LIMIT 1";
        
        PreparedStatement stmt = null;
        ResultSet rs = null;
        
        try {
            stmt = conn.prepareStatement(sql);
            stmt.setString(1, email.trim());
            stmt.setInt(2, applicationId);
            stmt.setInt(3, configSequence);
            rs = stmt.executeQuery();
            
            if (rs.next()) {
                int mappingId = rs.getInt("id");
                logger.fine("Found existing mapping " + mappingId + " for " + email + 
                          " (app=" + applicationId + ", config=" + configSequence + ")");
                return mappingId;
            }
            
            logger.fine("No existing mapping found for " + email + 
                       " (app=" + applicationId + ", config=" + configSequence + ")");
            return null;
        } finally {
            closeQuietly(rs);
            closeQuietly(stmt);
        }
    }
    
    /**
     * Create a new user mapping group
     * 
     * @param conn Database connection
     * @param canonicalUserId Optional canonical user ID from users table
     * @param mappingName Human-readable name for this mapping (typically email)
     * @return New mapping ID
     */
    public static int createMapping(Connection conn, Integer canonicalUserId, String mappingName) 
            throws SQLException {
        String sql = "INSERT INTO user_mappings (canonical_user_id, mapping_name, created_at, updated_at) " +
                     "VALUES (?, ?, NOW(), NOW())";
        PreparedStatement stmt = null;
        ResultSet keys = null;
        
        try {
            stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            
            if (canonicalUserId == null) {
                stmt.setNull(1, Types.INTEGER);
            } else {
                stmt.setInt(1, canonicalUserId);
            }
            
            stmt.setString(2, mappingName);
            stmt.executeUpdate();
            
            keys = stmt.getGeneratedKeys();
            if (keys.next()) {
                int mappingId = keys.getInt(1);
                logger.info("Created new user mapping: id=" + mappingId + ", name=" + mappingName);
                
                // Audit trail
                logMappingAction(conn, mappingId, "created", mappingName, "system");
                
                return mappingId;
            } else {
                throw new SQLException("Failed to create user mapping, no ID obtained");
            }
        } finally {
            closeQuietly(keys);
            closeQuietly(stmt);
        }
    }
    
    /**
     * Add a provider account to a mapping group
     * 
     * @param conn Database connection
     * @param mappingId User mapping ID
     * @param providerAccountId Provider account ID
     * @param applicationId Application ID
     * @param providerId Provider ID
     * @param providerUserId Provider-specific user ID
     * @param providerEmail Provider email
     */
    public static void addMappingMember(Connection conn, int mappingId, int providerAccountId, 
                                        int applicationId, int providerId, String providerUserId, 
                                        String providerEmail) throws SQLException {
        String sql = "INSERT INTO mapping_members (mapping_id, provider_account_id, application_id, " +
                     "provider_id, provider_user_id, provider_email, created_at) " +
                     "VALUES (?, ?, ?, ?, ?, ?, NOW()) " +
                     "ON DUPLICATE KEY UPDATE " +
                     "provider_email = VALUES(provider_email), " +
                     "provider_user_id = VALUES(provider_user_id)";
        PreparedStatement stmt = null;
        
        try {
            stmt = conn.prepareStatement(sql);
            stmt.setInt(1, mappingId);
            stmt.setInt(2, providerAccountId);
            stmt.setInt(3, applicationId);
            stmt.setInt(4, providerId);
            stmt.setString(5, providerUserId);
            stmt.setString(6, providerEmail);
            
            int rows = stmt.executeUpdate();
            if (rows > 0) {
                logger.fine("Added provider account " + providerAccountId + " to mapping " + mappingId);
                
                // Audit trail
                String details = "provider_account_id=" + providerAccountId + 
                               ", application_id=" + applicationId +
                               ", email=" + providerEmail;
                logMappingAction(conn, mappingId, "member_added", details, "system");
            }
        } finally {
            closeQuietly(stmt);
        }
    }
    
    /**
     * Ensure a provider account is mapped correctly (CONFIG-AWARE!)
     * 
     * This is the MAIN ENTRY POINT for mapping logic.
     * 
     * CRITICAL CHANGE: Now respects config_sequence to prevent incorrect merging
     * 
     * @param conn Database connection (should be in a transaction)
     * @param providerAccountId Provider account ID
     * @param applicationId Application ID
     * @param providerId Provider ID
     * @param configSequence Config sequence number (IMPORTANT!)
     * @param providerUserId Provider-specific user ID
     * @param providerEmail Provider email (used for mapping)
     * @param canonicalUserId Optional canonical user ID
     * @return Mapping ID
     */
    public static int ensureMapping(Connection conn, int providerAccountId, int applicationId, 
                                    int providerId, int configSequence, String providerUserId, 
                                    String providerEmail, Integer canonicalUserId) 
            throws SQLException {
        
        logger.fine("ensureMapping: account=" + providerAccountId + 
                   ", app=" + applicationId + 
                   ", config=" + configSequence + 
                   ", email=" + providerEmail);
        
        // 1. Check if provider account already has a mapping
        Integer existingMappingId = findMappingIdByProviderAccount(conn, providerAccountId);
        if (existingMappingId != null) {
            logger.fine("Provider account " + providerAccountId + 
                       " already in mapping " + existingMappingId);
            return existingMappingId;
        }
        
        // 2. Try to find mapping by email AND config_sequence (CONFIG-AWARE!)
        Integer mappingId = null;
        if (providerEmail != null && !providerEmail.trim().isEmpty()) {
            mappingId = findMappingIdByEmailAndConfig(conn, providerEmail, applicationId, configSequence);
        }
        
        // 3. If no mapping found, create new one
        if (mappingId == null) {
            String mappingName = (providerEmail != null && !providerEmail.trim().isEmpty()) 
                ? providerEmail 
                : "pa-" + providerAccountId;
            
            // Don't append [app=X,cfg=Y] suffix - causes duplicate mappings every sync!
            // Config info is already tracked in provider_accounts.config_sequence
            
            mappingId = createMapping(conn, canonicalUserId, mappingName);
            
            logger.info("Created NEW mapping " + mappingId + " for " + mappingName + 
                       " (app=" + applicationId + ", cfg=" + configSequence + ")");
        } else {
            logger.info("Using EXISTING mapping " + mappingId + " for config " + configSequence);
        }
        
        // 4. Add provider account to mapping
        addMappingMember(conn, mappingId, providerAccountId, applicationId, providerId, 
                        providerUserId, providerEmail);
        
        // 5. Update mapping's canonical_user_id if needed
        if (canonicalUserId != null) {
            updateMappingCanonicalUser(conn, mappingId, canonicalUserId);
        }
        
        return mappingId;
    }
    
    /**
     * Update the canonical user ID for a mapping (if not already set)
     * 
     * @param conn Database connection
     * @param mappingId Mapping ID
     * @param canonicalUserId Canonical user ID
     */
    public static void updateMappingCanonicalUser(Connection conn, int mappingId, int canonicalUserId) 
            throws SQLException {
        String sql = "UPDATE user_mappings SET canonical_user_id = ?, updated_at = NOW() " +
                     "WHERE id = ? AND canonical_user_id IS NULL";
        PreparedStatement stmt = null;
        
        try {
            stmt = conn.prepareStatement(sql);
            stmt.setInt(1, canonicalUserId);
            stmt.setInt(2, mappingId);
            
            int rows = stmt.executeUpdate();
            if (rows > 0) {
                logger.fine("Updated mapping " + mappingId + " with canonical user " + canonicalUserId);
            }
        } finally {
            closeQuietly(stmt);
        }
    }
    
    /**
     * Get all provider accounts for a given mapping
     * 
     * @param conn Database connection
     * @param mappingId Mapping ID
     * @return List of provider account IDs
     */
    public static List<Integer> getProviderAccountsForMapping(Connection conn, int mappingId) 
            throws SQLException {
        String sql = "SELECT provider_account_id FROM mapping_members WHERE mapping_id = ?";
        PreparedStatement stmt = null;
        ResultSet rs = null;
        List<Integer> accountIds = new ArrayList<>();
        
        try {
            stmt = conn.prepareStatement(sql);
            stmt.setInt(1, mappingId);
            rs = stmt.executeQuery();
            
            while (rs.next()) {
                accountIds.add(rs.getInt("provider_account_id"));
            }
            
            return accountIds;
        } finally {
            closeQuietly(rs);
            closeQuietly(stmt);
        }
    }
    
    /**
     * Get mapping summary for dashboard display
     * 
     * @param conn Database connection
     * @return List of mapping info maps
     */
    public static List<Map<String, Object>> getMappingSummary(Connection conn) throws SQLException {
        String sql = "SELECT * FROM v_mapping_validation ORDER BY mapping_id";
        
        PreparedStatement stmt = null;
        ResultSet rs = null;
        List<Map<String, Object>> mappings = new ArrayList<>();
        
        try {
            stmt = conn.prepareStatement(sql);
            rs = stmt.executeQuery();
            
            while (rs.next()) {
                Map<String, Object> mapping = new HashMap<>();
                mapping.put("mapping_id", rs.getInt("mapping_id"));
                mapping.put("mapping_name", rs.getString("mapping_name"));
                mapping.put("user_id", rs.getObject("canonical_user_id"));
                mapping.put("email", rs.getString("canonical_email"));
                mapping.put("display_name", rs.getString("canonical_display_name"));
                mapping.put("account_count", rs.getInt("account_count"));
                mapping.put("application_count", rs.getInt("application_count"));
                mapping.put("provider_count", rs.getInt("provider_count"));
                mapping.put("applications", rs.getString("applications"));
                mapping.put("providers", rs.getString("providers"));
                mapping.put("emails", rs.getString("emails"));
                mappings.add(mapping);
            }
            
            return mappings;
        } finally {
            closeQuietly(rs);
            closeQuietly(stmt);
        }
    }
    
    /**
     * Remove orphan mappings (mappings with no members)
     * 
     * @param conn Database connection
     * @return Number of orphan mappings deleted
     */
    public static int cleanupOrphanMappings(Connection conn) throws SQLException {
        String sql = "DELETE FROM user_mappings " +
                     "WHERE id NOT IN (SELECT DISTINCT mapping_id FROM mapping_members)";
        PreparedStatement stmt = null;
        
        try {
            stmt = conn.prepareStatement(sql);
            int deleted = stmt.executeUpdate();
            
            if (deleted > 0) {
                logger.info("Cleaned up " + deleted + " orphan mapping(s)");
            }
            
            return deleted;
        } finally {
            closeQuietly(stmt);
        }
    }
    
    /**
     * Get duplicate accounts (same email, same config, multiple account records)
     * 
     * @param conn Database connection
     * @return List of duplicate sets
     */
    public static List<Map<String, Object>> findDuplicateAccounts(Connection conn) throws SQLException {
        String sql = "SELECT * FROM v_duplicate_accounts";
        
        PreparedStatement stmt = null;
        ResultSet rs = null;
        List<Map<String, Object>> duplicates = new ArrayList<>();
        
        try {
            stmt = conn.prepareStatement(sql);
            rs = stmt.executeQuery();
            
            while (rs.next()) {
                Map<String, Object> dup = new HashMap<>();
                dup.put("application_id", rs.getInt("application_id"));
                dup.put("provider_id", rs.getInt("provider_id"));
                dup.put("provider_email", rs.getString("provider_email"));
                dup.put("config_sequence", rs.getInt("config_sequence"));
                dup.put("duplicate_count", rs.getInt("duplicate_count"));
                dup.put("account_ids", rs.getString("account_ids"));
                dup.put("provider_user_ids", rs.getString("provider_user_ids"));
                duplicates.add(dup);
            }
            
            return duplicates;
        } finally {
            closeQuietly(rs);
            closeQuietly(stmt);
        }
    }
    
    /**
     * Log mapping action to audit table
     * 
     * @param conn Database connection
     * @param mappingId Mapping ID
     * @param action Action type
     * @param details Details in JSON or plain text
     * @param performedBy Who performed the action
     */
    private static void logMappingAction(Connection conn, int mappingId, String action, 
                                        String details, String performedBy) {
        String sql = "INSERT INTO mapping_audit (mapping_id, action, details, performed_by) " +
                     "VALUES (?, ?, ?, ?)";
        
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, mappingId);
            stmt.setString(2, action);
            
            // Convert details to valid JSON if it's not already
            String jsonDetails = details;
            if (details != null && !details.trim().startsWith("{")) {
                // Wrap plain text in JSON object
                jsonDetails = "{\"message\": \"" + details.replace("\"", "\\\"") + "\"}";
            }
            stmt.setString(3, jsonDetails);
            stmt.setString(4, performedBy);
            stmt.executeUpdate();
        } catch (SQLException e) {
            // Don't fail the operation if audit logging fails
            logger.warning("Failed to log mapping action: " + e.getMessage());
        }
    }
    
    // Helper methods
    
    private static void closeQuietly(AutoCloseable resource) {
        if (resource != null) {
            try {
                resource.close();
            } catch (Exception e) {
                logger.warning("Error closing resource: " + e.getMessage());
            }
        }
    }
}
