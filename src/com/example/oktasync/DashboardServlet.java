package com.example.oktasync;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * Servlet to display dashboard with users and events
 * URL: /dashboard
 */
@WebServlet("/dashboard")
public class DashboardServlet extends HttpServlet {
    
    /**
     * Handle GET request - show dashboard
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        response.setContentType("text/html; charset=UTF-8");
        PrintWriter out = response.getWriter();
        
        // Get statistics
        int totalUsers = getTotalUsers();
        int totalEvents = getTotalEvents();
        int activeUsers = getActiveUsers();
        
        // Get per-app polling stats
        ApplicationManager appManager = new ApplicationManager();
        java.util.List<ApplicationManager.Application> apps = appManager.getAllApplications();
        int totalPolls = 0;
        int successfulPolls = 0;
        int failedPolls = 0;
        int runningApps = 0;
        
        for (ApplicationManager.Application app : apps) {
            if (!app.isActive) continue;
            try {
                PollStats stats = DatabaseConnection.getPollStats(app.id);
                if (stats != null) {
                    totalPolls += stats.getTotalPolls();
                    successfulPolls += stats.getSuccessfulPolls();
                    failedPolls += stats.getFailedPolls();
                }
                if (PerAppPollingManager.getInstance().isPollingActive(app.id)) {
                    runningApps++;
                }
            } catch (Exception e) {
                System.err.println("[WARN] Error loading stats for app " + app.id + ": " + e.getMessage());
            }
        }
        boolean isRunning = runningApps > 0;
        
        // Build HTML page
        out.println("<!DOCTYPE html>");
        out.println("<html>");
        out.println("<head>");
        out.println("<meta charset='UTF-8'>");
        out.println("<title>Dashboard - OktaSync</title>");
        out.println("<link rel='stylesheet' href='/oktasync/css/oktasync.css'>");
        out.println("<style>");
        out.println("/* Page-specific styles for modal */");
        out.println(".modal { display: none; position: fixed; z-index: 1000; left: 0; top: 0; width: 100%; height: 100%; background-color: rgba(0,0,0,0.5); }");
        out.println(".modal-content { background-color: white; margin: 5% auto; padding: 20px; border-radius: 12px; width: 80%; max-width: 900px; max-height: 80%; overflow-y: auto; box-shadow: 0 8px 24px rgba(0,0,0,0.2); }");
        out.println(".modal-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 20px; padding-bottom: 10px; border-bottom: 2px solid #ecf0f1; }");
        out.println(".modal-header h2 { margin: 0; color: #2c3e50; }");
        out.println(".close { color: #95a5a6; font-size: 28px; font-weight: bold; cursor: pointer; transition: color 0.2s; }");
        out.println(".close:hover, .close:focus { color: #2c3e50; }");
        out.println(".app-card { background: #f8f9fa; padding: 15px; margin-bottom: 15px; border-radius: 8px; border-left: 4px solid #667eea; }");
        out.println(".app-card-header { display: flex; justify-content: space-between; align-items: center; cursor: pointer; }");
        out.println(".app-card-header h3 { margin: 0; color: #2c3e50; font-size: 16px; }");
        out.println(".app-card-body { display: none; margin-top: 15px; padding-top: 15px; border-top: 1px solid #ecf0f1; }");
        out.println(".app-card-body.expanded { display: block; }");
        out.println(".detail-row { display: grid; grid-template-columns: 150px 1fr; gap: 10px; padding: 8px 0; }");
        out.println(".detail-label { font-weight: 600; color: #7f8c8d; }");
        out.println(".detail-value { color: #2c3e50; }");
        out.println(".toggle-icon { transition: transform 0.3s; }");
        out.println(".toggle-icon.expanded { transform: rotate(180deg); }");
        out.println(".loading { text-align: center; padding: 40px; color: #7f8c8d; }");
        out.println(".email-link { color: #667eea; cursor: pointer; text-decoration: underline; }");
        out.println(".email-link:hover { color: #764ba2; }");
        out.println("</style>");
        out.println("</head>");
        out.println("<body>");
        
        // Header with unified style
        out.println("<div class='header'>");
        out.println("<h1>OktaSync</h1>");
        out.println("<p class='tagline'>Automated Okta Data Synchronization System</p>");
        out.println("<div class='nav'>");
        out.println("<a href='/oktasync/'>Home</a>");
        out.println("<a href='/oktasync/dashboard' class='active'>Dashboard</a>");
        out.println("<a href='/oktasync/user-data'>Users</a>");
        out.println("<a href='/oktasync/config'>Config</a>");
        out.println("<a href='/oktasync/manual-sync'>Manual Sync</a>");
        out.println("</div>");
        out.println("</div>");
        
        out.println("<div class='container'>");
        
        // Statistics cards
        out.println("<div class='stats'>");
        
        out.println("<div class='stat-card'>");
        out.println("<h3>Total Users</h3>");
        out.println("<div class='number'>" + totalUsers + "</div>");
        out.println("</div>");
        
        out.println("<div class='stat-card'>");
        out.println("<h3>Active Users</h3>");
        out.println("<div class='number'>" + activeUsers + "</div>");
        out.println("</div>");
        
        out.println("<div class='stat-card'>");
        out.println("<h3>Total Events</h3>");
        out.println("<div class='number'>" + totalEvents + "</div>");
        out.println("</div>");
        
        out.println("<div class='stat-card'>");
        out.println("<h3>Polling Status</h3>");
        if (isRunning) {
            out.println("<div class='number'><span class='badge-running'>RUNNING</span></div>");
        } else {
            out.println("<div class='number'><span class='badge-stopped'>STOPPED</span></div>");
        }
        out.println("</div>");
        
        out.println("<div class='stat-card'>");
        out.println("<h3>Total Polls</h3>");
        out.println("<div class='number'>" + totalPolls + "</div>");
        out.println("</div>");
        
        out.println("<div class='stat-card'>");
        out.println("<h3>Successful Polls</h3>");
        out.println("<div class='number'>" + successfulPolls + "</div>");
        out.println("</div>");
        
        out.println("<div class='stat-card'>");
        out.println("<h3>Failed Polls</h3>");
        out.println("<div class='number'>" + failedPolls + "</div>");
        out.println("</div>");
        
        out.println("</div>");
        
        // Per-Application Polling Status
        out.println("<div class='section'>");
        out.println("<h2 class='section-title'>Application Polling Status</h2>");
        out.println("<table>");
        out.println("<tr><th>Application</th><th>Provider</th><th>Polling</th><th>Interval</th><th>Total Polls</th><th>Success</th><th>Failed</th><th>Last Poll</th><th>Actions</th></tr>");
        
        for (ApplicationManager.Application app : apps) {
            if (!app.isActive) continue;
            try {
                PollStats stats = DatabaseConnection.getPollStats(app.id);
                AppPollingConfig config = DatabaseConnection.getAppPollingConfig(app.id);
                boolean isActive = PerAppPollingManager.getInstance().isPollingActive(app.id);
                
                String statusBadge = isActive ? "<span class='badge badge-running'>RUNNING</span>" : "<span class='badge badge-stopped'>STOPPED</span>";
                String interval = (config != null) ? config.getPollIntervalSeconds() + "s" : "-";
                String lastPoll = (stats != null && stats.getLastPollAt() != null) ? stats.getLastPollAt().toString() : "Never";
                
                out.println("<tr>");
                out.println("<td>" + escapeHtml(app.displayName) + "</td>");
                out.println("<td>" + escapeHtml(app.providerType.toUpperCase()) + "</td>");
                out.println("<td>" + statusBadge + "</td>");
                out.println("<td>" + interval + "</td>");
                out.println("<td>" + (stats != null ? stats.getTotalPolls() : 0) + "</td>");
                out.println("<td>" + (stats != null ? stats.getSuccessfulPolls() : 0) + "</td>");
                out.println("<td>" + (stats != null ? stats.getFailedPolls() : 0) + "</td>");
                out.println("<td>" + escapeHtml(lastPoll) + "</td>");
                out.println("<td><a href='/oktasync/config-stats?app_id=" + app.id + "' class='btn-link'>View Details &rarr;</a></td>");
                out.println("</tr>");
            } catch (Exception e) {
                out.println("<tr><td colspan='8'>Error loading app " + app.id + ": " + escapeHtml(e.getMessage()) + "</td></tr>");
            }
        }
        
        out.println("</table>");
        out.println("</div>");
        
        // All Users section
        out.println("<div class='section'>");
        out.println("<h2 class='section-title'>All Users</h2>");
        
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            // Query recent users from normalized schema (provider_accounts)
            String sql = "SELECT pa.id, a.app_name as application_name, pa.provider_email as email, " +
                         "u.first_name, u.last_name, u.display_name, u.status, " +
                         "pa.synced_at, pa.updated_at, pa.created_at, p.display_name as provider " +
                         "FROM provider_accounts pa " +
                         "JOIN users u ON u.id = pa.user_id " +
                         "JOIN applications a ON a.id = pa.application_id " +
                         "JOIN providers p ON p.id = pa.provider_id " +
                         "WHERE pa.synced_at IS NOT NULL " +
                         "ORDER BY pa.synced_at DESC " +
                         "LIMIT 100";
            stmt = conn.prepareStatement(sql);
            rs = stmt.executeQuery();
            
            if (!rs.isBeforeFirst()) {
                out.println("<div class='no-data'>No users synced yet. Check your configuration.</div>");
            } else {
                out.println("<table>");
                out.println("<tr><th>Email</th><th>Name</th><th>Status</th><th>Application</th><th>Last Synced</th></tr>");
                
                while (rs.next()) {
                    String email = rs.getString("email");
                    String firstName = rs.getString("first_name");
                    String lastName = rs.getString("last_name");
                    String status = rs.getString("status");
                    String applicationName = rs.getString("application_name");
                    String syncedAt = rs.getString("synced_at");
                    if (syncedAt == null || syncedAt.trim().isEmpty()) {
                        syncedAt = rs.getString("updated_at");
                    }
                    if (syncedAt == null || syncedAt.trim().isEmpty()) {
                        syncedAt = rs.getString("created_at");
                    }
                    
                    String statusClass = status.equals("ACTIVE") ? "badge-active" : "badge-suspended";
                    
                    out.println("<tr>");
                    out.println("<td><span class='email-link' onclick='showUserDetails(\"" + escapeHtml(email) + "\")'>" + escapeHtml(email) + "</span></td>");
                    out.println("<td>" + escapeHtml(firstName) + " " + escapeHtml(lastName) + "</td>");
                    out.println("<td><span class='badge " + statusClass + "'>" + escapeHtml(status) + "</span></td>");
                    out.println("<td>" + escapeHtml(applicationName != null ? applicationName : "-") + "</td>");
                    out.println("<td>" + escapeHtml(syncedAt != null ? syncedAt : "-") + "</td>");
                    out.println("</tr>");
                }
                
                out.println("</table>");
            }
            
        } catch (Exception e) {
            out.println("<div class='no-data'>Error loading users: " + escapeHtml(e.getMessage()) + "</div>");
            System.err.println("[ERROR] Error loading users: " + e.getMessage());
            e.printStackTrace();
        } finally {
            try {
                if (rs != null) rs.close();
                if (stmt != null) stmt.close();
                if (conn != null) conn.close();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        
        out.println("</div>");
        
        // Modal for user details
        out.println("<div id='userModal' class='modal'>");
        out.println("<div class='modal-content'>");
        out.println("<div class='modal-header'>");
        out.println("<h2>User Details: <span id='modalEmail'></span></h2>");
        out.println("<span class='close' onclick='closeModal()'>&times;</span>");
        out.println("</div>");
        out.println("<div id='modalBody'>");
        out.println("<div class='loading'>Loading...</div>");
        out.println("</div>");
        out.println("</div>");
        out.println("</div>");
        
        out.println("</div>");
        out.println("<script>");
        
        // JavaScript functions
        out.println("function showUserDetails(email) {");
        out.println("  document.getElementById('modalEmail').textContent = email;");
        out.println("  document.getElementById('userModal').style.display = 'block';");
        out.println("  document.getElementById('modalBody').innerHTML = '<div class=\"loading\">Loading...</div>';");
        out.println("  ");
        out.println("  fetch('/oktasync/user-details?email=' + encodeURIComponent(email) + '&format=json')");
        out.println("    .then(response => response.json())");
        out.println("    .then(data => {");
        out.println("      if (data.error) {");
        out.println("        document.getElementById('modalBody').innerHTML = '<div class=\"no-data\">Error: ' + data.error + '</div>';");
        out.println("        return;");
        out.println("      }");
        out.println("      if (!data.applications || data.applications.length === 0) {");
        out.println("        document.getElementById('modalBody').innerHTML = '<div class=\"no-data\">No data found for this user</div>';");
        out.println("        return;");
        out.println("      }");
        out.println("      ");
        out.println("      let html = '';");
        out.println("      data.applications.forEach((app, index) => {");
        out.println("        html += '<div class=\"app-card\">';");
        out.println("        html += '<div class=\"app-card-header\" onclick=\"toggleAppDetails(' + index + ')\">';");
        out.println("        html += '<h3>' + (app.applicationName || 'Unknown') + ' (' + (app.provider || 'Unknown').toUpperCase() + ')</h3>';");
        out.println("        html += '<span class=\"toggle-icon\" id=\"icon-' + index + '\">[v]</span>';");
        out.println("        html += '</div>';");
        out.println("        html += '<div class=\"app-card-body\" id=\"app-' + index + '\">';");
        out.println("        html += '<div class=\"detail-row\"><div class=\"detail-label\">Provider User ID:</div><div class=\"detail-value\">' + (app.providerUserId || '-') + '</div></div>';");
        out.println("        html += '<div class=\"detail-row\"><div class=\"detail-label\">Display Name:</div><div class=\"detail-value\">' + (app.displayName || '-') + '</div></div>';");
        out.println("        html += '<div class=\"detail-row\"><div class=\"detail-label\">Email:</div><div class=\"detail-value\">' + (app.email || '-') + '</div></div>';");
        out.println("        html += '<div class=\"detail-row\"><div class=\"detail-label\">First Name:</div><div class=\"detail-value\">' + (app.firstName || '-') + '</div></div>';");
        out.println("        html += '<div class=\"detail-row\"><div class=\"detail-label\">Last Name:</div><div class=\"detail-value\">' + (app.lastName || '-') + '</div></div>';");
        out.println("        html += '<div class=\"detail-row\"><div class=\"detail-label\">Status:</div><div class=\"detail-value\"><span class=\"badge ' + (app.status === 'ACTIVE' ? 'badge-active' : 'badge-suspended') + '\">' + (app.status || '-') + '</span></div></div>';");
        out.println("        html += '<div class=\"detail-row\"><div class=\"detail-label\">Last Synced:</div><div class=\"detail-value\">' + (app.syncedAt || '-') + '</div></div>';");
        out.println("        html += '</div>';");
        out.println("        html += '</div>';");
        out.println("      });");
        out.println("      ");
        out.println("      document.getElementById('modalBody').innerHTML = html;");
        out.println("    })");
        out.println("    .catch(error => {");
        out.println("      document.getElementById('modalBody').innerHTML = '<div class=\"no-data\">Error loading user details: ' + error.message + '</div>';");
        out.println("    });");
        out.println("}");
        out.println("");
        out.println("function closeModal() {");
        out.println("  document.getElementById('userModal').style.display = 'none';");
        out.println("}");
        out.println("");
        out.println("function toggleAppDetails(index) {");
        out.println("  const body = document.getElementById('app-' + index);");
        out.println("  const icon = document.getElementById('icon-' + index);");
        out.println("  body.classList.toggle('expanded');");
        out.println("  icon.classList.toggle('expanded');");
        out.println("}");
        out.println("");
        out.println("window.onclick = function(event) {");
        out.println("  const modal = document.getElementById('userModal');");
        out.println("  if (event.target == modal) {");
        out.println("    closeModal();");
        out.println("  }");
        out.println("}");
        out.println("");
        out.println("setInterval(function(){ if (document.visibilityState !== 'hidden') { window.location.reload(); } }, 15000);");
        out.println("</script>");
        
        out.println("</body>");
        out.println("</html>");
    }
    
    /**
     * Get total number of users
     */
    private int getTotalUsers() {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            // Count from all provider-specific tables
            // Query total users from normalized schema
            String sql = "SELECT COUNT(DISTINCT user_id) as total FROM provider_accounts WHERE user_id IS NOT NULL";
            stmt = conn.prepareStatement(sql);
            rs = stmt.executeQuery();
            if (rs.next()) {
                return rs.getInt("total");
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error counting users: " + e.getMessage());
        } finally {
            try {
                if (rs != null) rs.close();
                if (stmt != null) stmt.close();
                if (conn != null) conn.close();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        return 0;
    }
    
    /**
     * Get number of active users
     */
    private int getActiveUsers() {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            // Count active users from all provider-specific tables
            // Query active users from normalized schema
            String sql = "SELECT COUNT(DISTINCT u.id) as total FROM users u " +
                         "JOIN provider_accounts pa ON pa.user_id = u.id " +
                         "WHERE u.status = 'ACTIVE'";
            stmt = conn.prepareStatement(sql);
            rs = stmt.executeQuery();
            if (rs.next()) {
                return rs.getInt("total");
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error counting active users: " + e.getMessage());
        } finally {
            try {
                if (rs != null) rs.close();
                if (stmt != null) stmt.close();
                if (conn != null) conn.close();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        return 0;
    }
    
    /**
     * Get total number of events synced (from sync_logs)
     * v2.2: Events are no longer stored in events table, use sync_logs instead
     */
    private int getTotalEvents() {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            String sql = "SELECT SUM(events_synced) as total FROM sync_logs WHERE events_synced > 0";
            stmt = conn.prepareStatement(sql);
            rs = stmt.executeQuery();
            if (rs.next()) {
                int total = rs.getInt("total");
                return total > 0 ? total : 0;
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error counting events from sync_logs: " + e.getMessage());
        } finally {
            try {
                if (rs != null) rs.close();
                if (stmt != null) stmt.close();
                if (conn != null) conn.close();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        return 0;
    }
    
    /**
     * Escape HTML special characters to prevent XSS
     */
    private String escapeHtml(String input) {
        if (input == null) return "";
        return input.replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("\"", "&quot;")
                    .replace("'", "&#x27;");
    }
}