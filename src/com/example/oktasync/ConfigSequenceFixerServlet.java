package com.example.oktasync;

import java.io.*;
import java.sql.*;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import jakarta.servlet.annotation.WebServlet;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Utility servlet to fix config_sequence mismatches in provider_accounts
 * 
 * This servlet:
 * 1. Scans all provider_accounts
 * 2. Tests each provider_user_id against all available configs for that application
 * 3. Updates config_sequence to the correct one where the user actually exists
 * 
 * Usage: GET /fix-config-sequences
 * Parameters:
 *   - dryRun=true (default) - Only report issues, don't fix
 *   - dryRun=false - Actually fix the issues
 *   - applicationId=X - Only check specific application (optional)
 */
@WebServlet("/fix-config-sequences")
public class ConfigSequenceFixerServlet extends HttpServlet {
    
    private static final int TIMEOUT = 10000; // 10 seconds
    
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        
        response.setContentType("text/html; charset=UTF-8");
        PrintWriter out = response.getWriter();
        
        boolean dryRun = !"false".equalsIgnoreCase(request.getParameter("dryRun"));
        String appIdParam = request.getParameter("applicationId");
        Integer applicationIdFilter = null;
        
        if (appIdParam != null && !appIdParam.trim().isEmpty()) {
            try {
                applicationIdFilter = Integer.parseInt(appIdParam);
            } catch (NumberFormatException e) {
                // Ignore invalid input
            }
        }
        
        out.println("<!DOCTYPE html>");
        out.println("<html><head><title>Config Sequence Fixer</title>");
        out.println("<style>");
        out.println("body { font-family: Arial, sans-serif; margin: 20px; background: #f5f5f5; }");
        out.println(".container { max-width: 1200px; margin: 0 auto; background: white; padding: 20px; border-radius: 8px; }");
        out.println("h1 { color: #333; border-bottom: 2px solid #007bff; padding-bottom: 10px; }");
        out.println(".info { background: #e7f3ff; border-left: 4px solid #2196F3; padding: 10px; margin: 10px 0; }");
        out.println(".warning { background: #fff3cd; border-left: 4px solid #ffc107; padding: 10px; margin: 10px 0; }");
        out.println(".error { background: #f8d7da; border-left: 4px solid #dc3545; padding: 10px; margin: 10px 0; }");
        out.println(".success { background: #d4edda; border-left: 4px solid #28a745; padding: 10px; margin: 10px 0; }");
        out.println("table { width: 100%; border-collapse: collapse; margin: 20px 0; }");
        out.println("th, td { border: 1px solid #ddd; padding: 8px; text-align: left; }");
        out.println("th { background-color: #007bff; color: white; }");
        out.println("tr:nth-child(even) { background-color: #f2f2f2; }");
        out.println(".stats { display: flex; gap: 20px; margin: 20px 0; }");
        out.println(".stat-box { flex: 1; padding: 15px; border-radius: 5px; text-align: center; }");
        out.println(".stat-box h3 { margin: 0; font-size: 2em; }");
        out.println(".stat-box p { margin: 5px 0 0 0; color: #666; }");
        out.println("</style>");
        out.println("</head><body>");
        out.println("<div class='container'>");
        out.println("<h1>🔧 Provider Account Config Sequence Fixer</h1>");
        
        if (dryRun) {
            out.println("<div class='warning'><strong>DRY RUN MODE:</strong> No changes will be made. Add ?dryRun=false to actually fix issues.</div>");
        } else {
            out.println("<div class='info'><strong>FIX MODE:</strong> Issues will be corrected automatically.</div>");
        }
        
        Connection conn = null;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            
            // Statistics
            int totalAccounts = 0;
            int accountsChecked = 0;
            int issuesFound = 0;
            int issuesFixed = 0;
            int accountsSkipped = 0;
            
            out.println("<h2>Scanning Provider Accounts</h2>");
            
            // Get all provider accounts to check
            String sql = "SELECT pa.id, pa.user_id, pa.application_id, pa.config_sequence, " +
                    "pa.provider_user_id, pa.provider_email, " +
                    "a.app_name, p.name as provider_type " +
                    "FROM provider_accounts pa " +
                    "JOIN applications a ON pa.application_id = a.id " +
                    "JOIN providers p ON a.provider_id = p.id";
            
            if (applicationIdFilter != null) {
                sql += " WHERE pa.application_id = ?";
            }
            
            sql += " ORDER BY pa.application_id, pa.user_id";
            
            List<ProviderAccountInfo> accounts = new ArrayList<>();
            
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                if (applicationIdFilter != null) {
                    stmt.setInt(1, applicationIdFilter);
                }
                
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        ProviderAccountInfo account = new ProviderAccountInfo();
                        account.id = rs.getInt("id");
                        account.userId = rs.getInt("user_id");
                        account.applicationId = rs.getInt("application_id");
                        account.configSequence = rs.getInt("config_sequence");
                        account.providerUserId = rs.getString("provider_user_id");
                        account.providerEmail = rs.getString("provider_email");
                        account.appName = rs.getString("app_name");
                        account.providerType = rs.getString("provider_type");
                        accounts.add(account);
                        totalAccounts++;
                    }
                }
            }
            
            out.println("<div class='info'>Found " + totalAccounts + " provider account(s) to check.</div>");
            
            // Results table
            out.println("<table>");
            out.println("<tr>");
            out.println("<th>Account ID</th>");
            out.println("<th>User ID</th>");
            out.println("<th>Application</th>");
            out.println("<th>Provider</th>");
            out.println("<th>Current Config</th>");
            out.println("<th>Provider User ID</th>");
            out.println("<th>Status</th>");
            out.println("<th>Action</th>");
            out.println("</tr>");
            
            // Check each account
            for (ProviderAccountInfo account : accounts) {
                out.print("<tr>");
                out.print("<td>" + account.id + "</td>");
                out.print("<td>" + account.userId + "</td>");
                out.print("<td>" + account.appName + "</td>");
                out.print("<td>" + account.providerType + "</td>");
                out.print("<td>" + account.configSequence + "</td>");
                out.print("<td>" + account.providerUserId + "</td>");
                
                // Get all configs for this application
                List<ConfigInfo> configs = getApplicationConfigs(conn, account.applicationId);
                
                if (configs.isEmpty()) {
                    out.print("<td style='color: orange;'>No configs found</td>");
                    out.print("<td>Skipped</td>");
                    accountsSkipped++;
                } else {
                    // Test which config the user actually exists in
                    Integer correctConfigSequence = findCorrectConfig(account, configs);
                    
                    accountsChecked++;
                    
                    if (correctConfigSequence == null) {
                        out.print("<td style='color: red;'>User not found in any config</td>");
                        out.print("<td>Error - user may be deleted</td>");
                        issuesFound++;
                    } else if (correctConfigSequence.equals(account.configSequence)) {
                        out.print("<td style='color: green;'>✓ Correct</td>");
                        out.print("<td>No action needed</td>");
                    } else {
                        out.print("<td style='color: orange;'>⚠ Wrong config (should be " + correctConfigSequence + ")</td>");
                        
                        if (dryRun) {
                            out.print("<td>Would fix: " + account.configSequence + " → " + correctConfigSequence + "</td>");
                        } else {
                            // Actually fix it
                            boolean fixed = updateConfigSequence(conn, account.id, correctConfigSequence);
                            if (fixed) {
                                out.print("<td style='color: green;'>✓ Fixed: " + account.configSequence + " → " + correctConfigSequence + "</td>");
                                issuesFixed++;
                            } else {
                                out.print("<td style='color: red;'>✗ Failed to fix</td>");
                            }
                        }
                        
                        issuesFound++;
                    }
                }
                
                out.println("</tr>");
                out.flush(); // Show progress in real-time
            }
            
            out.println("</table>");
            
            // Summary statistics
            out.println("<h2>Summary</h2>");
            out.println("<div class='stats'>");
            out.println("<div class='stat-box' style='background: #e7f3ff;'>");
            out.println("<h3>" + totalAccounts + "</h3>");
            out.println("<p>Total Accounts</p>");
            out.println("</div>");
            out.println("<div class='stat-box' style='background: #d4edda;'>");
            out.println("<h3>" + accountsChecked + "</h3>");
            out.println("<p>Checked</p>");
            out.println("</div>");
            out.println("<div class='stat-box' style='background: #fff3cd;'>");
            out.println("<h3>" + issuesFound + "</h3>");
            out.println("<p>Issues Found</p>");
            out.println("</div>");
            
            if (!dryRun) {
                out.println("<div class='stat-box' style='background: #d1ecf1;'>");
                out.println("<h3>" + issuesFixed + "</h3>");
                out.println("<p>Issues Fixed</p>");
                out.println("</div>");
            }
            
            out.println("</div>");
            
            if (dryRun && issuesFound > 0) {
                out.println("<div class='warning'>");
                out.println("<strong>Ready to fix?</strong> ");
                out.println("<a href='?dryRun=false' style='color: #007bff; text-decoration: underline;'>");
                out.println("Click here to apply fixes</a>");
                out.println("</div>");
            }
            
            if (!dryRun && issuesFixed > 0) {
                out.println("<div class='success'>");
                out.println("<strong>Success!</strong> Fixed " + issuesFixed + " provider account(s). ");
                out.println("Users should now sync correctly.");
                out.println("</div>");
            }
            
        } catch (Exception e) {
            out.println("<div class='error'>");
            out.println("<strong>Error:</strong> " + e.getMessage());
            out.println("</div>");
            e.printStackTrace(out);
        } finally {
            if (conn != null) {
                try {
                    conn.close();
                } catch (SQLException e) {
                    // Ignore
                }
            }
        }
        
        out.println("<p><a href='/'>&larr; Back to Dashboard</a></p>");
        out.println("</div></body></html>");
    }
    
    /**
     * Get all configs for an application
     */
    private List<ConfigInfo> getApplicationConfigs(Connection conn, int applicationId) throws SQLException {
        List<ConfigInfo> configs = new ArrayList<>();
        
        // Get distinct config_sequences and their provider type
        String sql = "SELECT DISTINCT pc.config_sequence, p.name as provider_type " +
                "FROM provider_configs pc " +
                "JOIN applications a ON pc.application_id = a.id " +
                "JOIN providers p ON a.provider_id = p.id " +
                "WHERE pc.application_id = ? " +
                "ORDER BY pc.config_sequence";
        
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    ConfigInfo config = new ConfigInfo();
                    config.applicationId = applicationId;
                    config.configSequence = rs.getInt("config_sequence");
                    config.providerType = rs.getString("provider_type");
                    
                    // Load config values
                    config.configValues = loadConfigValues(conn, applicationId, config.configSequence);
                    
                    configs.add(config);
                }
            }
        }
        
        return configs;
    }
    
    /**
     * Load config key-value pairs
     */
    private Map<String, String> loadConfigValues(Connection conn, int applicationId, int configSequence) throws SQLException {
        Map<String, String> values = new HashMap<>();
        
        String sql = "SELECT config_key, config_value FROM provider_configs " +
                "WHERE application_id = ? AND config_sequence = ?";
        
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setInt(2, configSequence);
            
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    String key = rs.getString("config_key");
                    String value = rs.getString("config_value");
                    
                    // Normalize key (remove sequence suffix)
                    String baseKey = key.replaceAll("_\\d+$", "");
                    values.put(baseKey, value);
                }
            }
        }
        
        return values;
    }
    
    /**
     * Find which config the user actually exists in
     */
    private Integer findCorrectConfig(ProviderAccountInfo account, List<ConfigInfo> configs) {
        for (ConfigInfo config : configs) {
            try {
                boolean exists = testUserExistsInConfig(account, config);
                if (exists) {
                    return config.configSequence;
                }
            } catch (Exception e) {
                System.err.println("[CONFIG-FIXER] Error testing config " + config.configSequence + 
                        " for account " + account.id + ": " + e.getMessage());
            }
        }
        return null; // User not found in any config
    }
    
    /**
     * Test if user exists in a specific config
     */
    private boolean testUserExistsInConfig(ProviderAccountInfo account, ConfigInfo config) throws Exception {
        if ("okta".equalsIgnoreCase(config.providerType)) {
            return testOktaUser(account.providerUserId, config);
        } else if ("jumpcloud".equalsIgnoreCase(config.providerType)) {
            return testJumpCloudUser(account.providerUserId, config);
        }
        return false;
    }
    
    /**
     * Test if user exists in Okta
     */
    private boolean testOktaUser(String userId, ConfigInfo config) throws Exception {
        String domain = config.configValues.get("okta_domain");
        String token = config.configValues.get("okta_token");
        
        if (domain == null || token == null) {
            return false;
        }
        
        String urlString = "https://" + domain + "/api/v1/users/" + userId;
        URL url = new URL(urlString);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        
        try {
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "SSWS " + token);
            conn.setRequestProperty("Accept", "application/json");
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            
            int responseCode = conn.getResponseCode();
            return responseCode == 200;
            
        } finally {
            conn.disconnect();
        }
    }
    
    /**
     * Test if user exists in JumpCloud
     */
    private boolean testJumpCloudUser(String userId, ConfigInfo config) throws Exception {
        String apiKey = config.configValues.get("jumpcloud_api_key");
        
        if (apiKey == null) {
            return false;
        }
        
        String urlString = "https://console.jumpcloud.com/api/systemusers/" + userId;
        URL url = new URL(urlString);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        
        try {
            conn.setRequestMethod("GET");
            conn.setRequestProperty("x-api-key", apiKey);
            conn.setRequestProperty("Accept", "application/json");
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            
            int responseCode = conn.getResponseCode();
            return responseCode == 200;
            
        } finally {
            conn.disconnect();
        }
    }
    
    /**
     * Update config_sequence for a provider_account
     */
    private boolean updateConfigSequence(Connection conn, int providerAccountId, int newConfigSequence) {
        try {
            String sql = "UPDATE provider_accounts SET config_sequence = ?, sync_error = NULL, pending_sync = 0 " +
                    "WHERE id = ?";
            
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setInt(1, newConfigSequence);
                stmt.setInt(2, providerAccountId);
                
                int updated = stmt.executeUpdate();
                return updated > 0;
            }
            
        } catch (SQLException e) {
            System.err.println("[CONFIG-FIXER] Failed to update provider_account " + providerAccountId + ": " + e.getMessage());
            return false;
        }
    }
    
    // ========================================================================
    // Data Classes
    // ========================================================================
    
    private static class ProviderAccountInfo {
        int id;
        int userId;
        int applicationId;
        int configSequence;
        String providerUserId;
        String providerEmail;
        String appName;
        String providerType;
    }
    
    private static class ConfigInfo {
        int applicationId;
        int configSequence;
        String providerType;
        Map<String, String> configValues;
    }
}
