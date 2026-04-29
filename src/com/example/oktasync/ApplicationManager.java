package com.example.oktasync;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Helper to manage identity provider applications and their configurations.
 */
public class ApplicationManager {

    private Connection conn() {
        return DatabaseConnection.getInstance().getConnection();
    }

    public static class Application {
        public int id;
        public String appName;
        public String providerType;
        public String displayName;
        public String description;
        public boolean isActive;
    public Map<String, String> configs;
    // Per-row config records (useful when a single application has multiple config rows).
    // Values are masked for safe display (sensitive fields replaced with "***HIDDEN***").
    public List<Map<String, String>> configRows;

        @Override
        public String toString() {
            return String.format("App[%s | %s | Active:%s]",
                appName, providerType, isActive);
        }
    }

    public int addApplication(String appName, String providerType, String displayName, String description) {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            if (getApplicationByName(appName) != null) {
                System.err.println("[ERROR] Application already exists: " + appName);
                return -1;
            }

            conn = conn();
            stmt = conn.prepareStatement(
                "INSERT INTO applications (app_name, provider_type, display_name, description, is_active) VALUES (?, ?, ?, ?, TRUE)",
                Statement.RETURN_GENERATED_KEYS
            );
            stmt.setString(1, appName);
            stmt.setString(2, providerType.toLowerCase());
            stmt.setString(3, displayName);
            stmt.setString(4, description);
            int affected = stmt.executeUpdate();
            if (affected > 0) {
                rs = stmt.getGeneratedKeys();
                if (rs.next()) {
                    int appId = rs.getInt(1);
                    DatabaseConnection.getInstance().clearAppCache();
                    
                    // Auto-create default polling config for this application
                    try {
                        DatabaseConnection.saveAppPollingConfig(appId, true, 60, 500);
                        System.out.println("[INFO] Created default polling config for application " + appId + " (" + appName + ")");
                    } catch (Exception e) {
                        System.err.println("[WARN] Failed to create polling config for new application " + appId + ": " + e.getMessage());
                    }
                    
                    return appId;
                }
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to add application: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return -1;
    }

    public void updateApplication(int applicationId, String displayName, String description) {
        Connection conn = null;
        PreparedStatement stmt = null;
        try {
            conn = conn();
            stmt = conn.prepareStatement(
                "UPDATE applications SET display_name = ?, description = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?"
            );
            stmt.setString(1, displayName);
            stmt.setString(2, description);
            stmt.setInt(3, applicationId);
            stmt.executeUpdate();
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to update application: " + e.getMessage());
        } finally {
            close(null, stmt, conn);
        }
    }

    public void addConfiguration(int applicationId, String configKey, String configValue, boolean isSensitive) {
        DatabaseConnection.getInstance().saveApplicationConfig(applicationId, configKey, configValue, isSensitive);
    }

    public Application getApplication(String appName) {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = conn();
            // JOIN with providers table to get provider_type (name column aliased)
            String query = "SELECT a.*, p.name AS provider_type " +
                          "FROM applications a " +
                          "LEFT JOIN providers p ON a.provider_id = p.id " +
                          "WHERE a.app_name = ?";
            stmt = conn.prepareStatement(query);
            stmt.setString(1, appName);
            rs = stmt.executeQuery();
            if (rs.next()) {
                return buildApplication(rs);
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to get application: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return null;
    }

    // Alias for backward compatibility
    public Application getApplicationByName(String appName) {
        return getApplication(appName);
    }

    public Application getApplicationById(int id) {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = conn();
            // JOIN with providers table to get provider_type (name column aliased)
            String query = "SELECT a.*, p.name AS provider_type " +
                          "FROM applications a " +
                          "LEFT JOIN providers p ON a.provider_id = p.id " +
                          "WHERE a.id = ?";
            stmt = conn.prepareStatement(query);
            stmt.setInt(1, id);
            rs = stmt.executeQuery();
            if (rs.next()) {
                return buildApplication(rs);
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to get application by id: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return null;
    }

    public List<Application> getAllApplications() {
        List<Application> apps = new ArrayList<>();
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = conn();
            // JOIN with providers table to get provider_type (name column aliased)
            String query = "SELECT a.*, p.name AS provider_type " +
                          "FROM applications a " +
                          "LEFT JOIN providers p ON a.provider_id = p.id " +
                          "ORDER BY a.is_active DESC, a.app_name";
            stmt = conn.prepareStatement(query);
            rs = stmt.executeQuery();
            while (rs.next()) {
                apps.add(buildApplication(rs));
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to get applications: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return apps;
    }

    public List<Application> getActiveApplications() {
        List<Application> apps = new ArrayList<>();
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = conn();
            // JOIN with providers table to get provider_type (name column aliased)
            String query = "SELECT a.*, p.name AS provider_type " +
                          "FROM applications a " +
                          "LEFT JOIN providers p ON a.provider_id = p.id " +
                          "WHERE a.is_active = TRUE " +
                          "ORDER BY a.app_name";
            stmt = conn.prepareStatement(query);
            rs = stmt.executeQuery();
            while (rs.next()) {
                apps.add(buildApplication(rs));
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to get active applications: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return apps;
    }

    public Application getFirstActiveApplication() {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = conn();
            // JOIN with providers table to get provider_type (name column aliased)
            String query = "SELECT a.*, p.name AS provider_type " +
                          "FROM applications a " +
                          "LEFT JOIN providers p ON a.provider_id = p.id " +
                          "WHERE a.is_active = TRUE " +
                          "ORDER BY a.created_at ASC LIMIT 1";
            stmt = conn.prepareStatement(query);
            rs = stmt.executeQuery();
            if (rs.next()) {
                return buildApplication(rs);
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to get first active application: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return null;
    }

    public void setApplicationActive(int applicationId, boolean active) {
        Connection conn = null;
        PreparedStatement stmt = null;
        try {
            conn = conn();
            stmt = conn.prepareStatement("UPDATE applications SET is_active = ? WHERE id = ?");
            stmt.setBoolean(1, active);
            stmt.setInt(2, applicationId);
            stmt.executeUpdate();
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to update application status: " + e.getMessage());
        } finally {
            close(null, stmt, conn);
        }
    }

    public void deleteApplication(int applicationId) {
        Connection conn = null;
        PreparedStatement stmt = null;
        try {
            conn = conn();
            stmt = conn.prepareStatement("DELETE FROM applications WHERE id = ?");
            stmt.setInt(1, applicationId);
            stmt.executeUpdate();
            DatabaseConnection.getInstance().clearAppCache();
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to delete application: " + e.getMessage());
        } finally {
            close(null, stmt, conn);
        }
    }

    public Map<String, Integer> getApplicationStats(int applicationId) {
        Map<String, Integer> stats = new HashMap<>();
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = conn();
            
            // Count total provider accounts (users) for this application
            stmt = conn.prepareStatement("SELECT COUNT(*) as count FROM provider_accounts WHERE application_id = ?");
            stmt.setInt(1, applicationId);
            rs = stmt.executeQuery();
            if (rs.next()) {
                stats.put("total_users", rs.getInt("count"));
            }
            close(rs, stmt, null);
            rs = null;
            stmt = null;

            // Count active users (via canonical users table)
            stmt = conn.prepareStatement("SELECT COUNT(DISTINCT u.id) as count FROM users u " +
                                        "JOIN provider_accounts pa ON pa.user_id = u.id " +
                                        "WHERE pa.application_id = ? AND u.status = 'ACTIVE'");
            stmt.setInt(1, applicationId);
            rs = stmt.executeQuery();
            if (rs.next()) {
                stats.put("active_users", rs.getInt("count"));
            }
            close(rs, stmt, null);
            rs = null;
            stmt = null;

            // Get events synced count from sync_logs (v2.2)
            stmt = conn.prepareStatement(
                "SELECT SUM(events_synced) as count FROM sync_logs WHERE application_id = ? AND events_synced > 0"
            );
            stmt.setInt(1, applicationId);
            rs = stmt.executeQuery();
            if (rs.next()) {
                int eventCount = rs.getInt("count");
                stats.put("total_events", eventCount > 0 ? eventCount : 0);
            } else {
                stats.put("total_events", 0);
            }
            close(rs, stmt, null);
            rs = null;
            stmt = null;

            stmt = conn.prepareStatement("SELECT COUNT(*) as count FROM sync_logs WHERE application_id = ?");
            stmt.setInt(1, applicationId);
            rs = stmt.executeQuery();
            if (rs.next()) {
                stats.put("total_syncs", rs.getInt("count"));
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to get statistics: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return stats;
    }

    private Application buildApplication(ResultSet rs) throws Exception {
        Application app = new Application();
        app.id = rs.getInt("id");
        app.appName = rs.getString("app_name");
        app.providerType = rs.getString("provider_type");
        app.displayName = rs.getString("display_name");
        app.description = rs.getString("description");
        app.isActive = rs.getBoolean("is_active");
        app.configs = loadConfigs(app.id, app.providerType);
        // Also populate per-row configs (masked for display)
        app.configRows = loadConfigRows(app.id, app.providerType);
        return app;
    }

    private List<Map<String, String>> loadConfigRows(int applicationId, String providerType) {
        List<Map<String, String>> rows = new ArrayList<>();
        try {
            // Fetch raw rows from DatabaseConnection (unmasked); then mask sensitive fields for UI
            List<Map<String, String>> rawRows = DatabaseConnection.getInstance().getApplicationConfigRows(applicationId);
            for (Map<String, String> raw : rawRows) {
                Map<String, String> masked = new HashMap<>();
                for (Map.Entry<String, String> e : raw.entrySet()) {
                    String key = e.getKey();
                    String val = e.getValue();
                    if (key.contains("key") || key.contains("token") || key.contains("secret") || key.contains("password")) {
                        masked.put(key, val != null ? "***HIDDEN***" : null);
                    } else {
                        masked.put(key, val);
                    }
                }
                rows.add(masked);
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to load per-row configs: " + e.getMessage());
        }
        return rows;
    }
    private Map<String, String> loadConfigs(int applicationId, String providerType) {
        // DEPRECATED: This method is obsolete in the normalized schema
        // Config data is now loaded via DatabaseConnection.getApplicationConfigRows()
        // which reads from the provider_configs table
        // Returning empty map for backward compatibility
        return new HashMap<>();
    }

    private void close(ResultSet rs, PreparedStatement stmt) {
        try {
            if (rs != null) {
                rs.close();
            }
        } catch (Exception ignore) {}
        try {
            if (stmt != null) {
                stmt.close();
            }
        } catch (Exception ignore) {}
    }
    
    private void close(ResultSet rs, PreparedStatement stmt, Connection conn) {
        close(rs, stmt);
        try {
            if (conn != null) {
                conn.close();
            }
        } catch (Exception ignore) {}
    }
}
