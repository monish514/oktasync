package com.example.oktasync;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;

/**
 * Servlet to display per-configuration poll statistics.
 * Shows granular visibility into which specific provider configuration
 * is succeeding or failing, rather than just application-level stats.
 * 
 * @author OktaSync Team
 * @version 2.0
 * @since November 11, 2025
 */
@WebServlet("/config-stats")
public class ConfigStatsServlet extends HttpServlet {
    
    private static final long serialVersionUID = 1L;
    
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        String appIdParam = request.getParameter("app_id");
        
        if (appIdParam == null || appIdParam.trim().isEmpty()) {
            response.sendRedirect("/oktasync/?message=missing_app_id");
            return;
        }
        
        try {
            int applicationId = Integer.parseInt(appIdParam);
            
            // Get application details
            ApplicationManager appMgr = new ApplicationManager();
            ApplicationManager.Application app = appMgr.getApplicationById(applicationId);
            
            if (app == null) {
                response.sendRedirect("/oktasync/?message=app_not_found");
                return;
            }
            
            // Get per-config statistics
            List<ConfigPollStats> configStats = DatabaseConnection.getConfigPollStats(applicationId);
            
            // Get application-level statistics
            PollStats appStats = DatabaseConnection.getPollStats(applicationId);
            
            // Render HTML
            response.setContentType("text/html; charset=UTF-8");
            
            try (PrintWriter out = response.getWriter()) {
                renderPage(out, app, appStats, configStats);
            }
            
        } catch (NumberFormatException e) {
            System.err.println("[ERROR] Invalid application ID: " + appIdParam);
            response.sendRedirect("/oktasync/?message=invalid_app_id");
        } catch (Exception e) {
            System.err.println("[ERROR] Error displaying config stats: " + e.getMessage());
            e.printStackTrace();
            response.sendRedirect("/oktasync/?message=error");
        }
    }
    
    private void renderPage(PrintWriter out, ApplicationManager.Application app, 
                           PollStats appStats, List<ConfigPollStats> configStats) {
        out.println("<!DOCTYPE html>");
        out.println("<html>");
        out.println("<head>");
        out.println("<meta charset='UTF-8'>");
        out.println("<title>Configuration Statistics - " + escapeHtml(app.appName) + "</title>");
        out.println("<link rel='stylesheet' href='/oktasync/css/oktasync.css'>");
        out.println("</head>");
        out.println("<body>");
        
        // Header
        out.println("<div class='header'>");
        out.println("<h1>IdentitySync</h1>");
        out.println("<p class='tagline'>Multi-Provider Identity Synchronization System</p>");
        out.println("<div class='nav'>");
        out.println("<a href='/oktasync/'>Home</a>");
        out.println("<a href='/oktasync/dashboard'>Dashboard</a>");
        out.println("<a href='/oktasync/user-data'>Users</a>");
        out.println("<a href='/oktasync/config'>Config</a>");
        out.println("<a href='/oktasync/manual-sync'>Manual Sync</a>");
        out.println("</div>");
        out.println("</div>");
        
        out.println("<div class='container'>");
        out.println("<div class='section'>");
        out.println("<h1>Configuration Statistics</h1>");
        out.println("<h2>" + escapeHtml(app.displayName) + " <span class='provider-badge'>" + 
                   escapeHtml(app.providerType) + "</span></h2>");
        
        // Application-level summary
        renderAppSummary(out, appStats);
        
        // Per-config statistics table
        renderConfigTable(out, configStats);
        
        out.println("<div class='action-buttons'>");
        out.println("<a href='/oktasync/dashboard' class='btn btn-secondary'>&larr; Back to Dashboard</a>");
        out.println("<a href='/oktasync/manual-sync' class='btn btn-primary'>Sync Now</a>");
        out.println("</div>");
        
        out.println("</div>"); // section
        out.println("</div>"); // container
        
        out.println("</body>");
        out.println("</html>");
    }
    
    
    private void renderAppSummary(PrintWriter out, PollStats appStats) {
        double successRate = appStats.getTotalPolls() > 0 ? 
            (double) appStats.getSuccessfulPolls() / appStats.getTotalPolls() * 100.0 : 0.0;
        
        out.println("<div class='summary-grid'>");
        
        // Total Polls
        out.println("<div class='summary-box info'>");
        out.println("<h4>Total Polls</h4>");
        out.println("<div class='value'>" + appStats.getTotalPolls() + "</div>");
        out.println("<div class='subtext'>All configurations combined</div>");
        out.println("</div>");
        
        // Successful Polls
        out.println("<div class='summary-box success'>");
        out.println("<h4>Successful</h4>");
        out.println("<div class='value'>" + appStats.getSuccessfulPolls() + "</div>");
        out.println("<div class='subtext'>" + String.format("%.1f%% success rate", successRate) + "</div>");
        out.println("</div>");
        
        // Failed Polls
        out.println("<div class='summary-box warning'>");
        out.println("<h4>Failed</h4>");
        out.println("<div class='value'>" + appStats.getFailedPolls() + "</div>");
        out.println("<div class='subtext'>Last: " + formatTimestamp(appStats.getLastPollAt()) + "</div>");
        out.println("</div>");
        
        // Last Success
        out.println("<div class='summary-box'>");
        out.println("<h4>Last Success</h4>");
        out.println("<div class='value' style='font-size: 18px;'>" + formatTimestamp(appStats.getLastSuccessAt()) + "</div>");
        out.println("<div class='subtext'>Most recent successful poll</div>");
        out.println("</div>");
        
        out.println("</div>"); // summary-grid
    }
    
    private void renderConfigTable(PrintWriter out, List<ConfigPollStats> configStats) {
        out.println("<h3 class='section-title' style='margin-top: 40px;'>&#x1F4CB; Per-Configuration Statistics</h3>");
        
        if (configStats.isEmpty()) {
            out.println("<div class='empty-state'>");
            out.println("<h3>No configuration statistics available</h3>");
            out.println("<p>Statistics will appear after the first polling cycle.</p>");
            out.println("</div>");
            return;
        }
        
        out.println("<table>");
        out.println("<thead>");
        out.println("<tr>");
        out.println("<th>Configuration</th>");
        out.println("<th>Total Polls</th>");
        out.println("<th>Success / Failed</th>");
        out.println("<th>Success Rate</th>");
        out.println("<th>Status</th>");
        out.println("<th>Last Poll</th>");
        out.println("<th>Last Success</th>");
        out.println("<th>Last Error</th>");
        out.println("</tr>");
        out.println("</thead>");
        out.println("<tbody>");
        
        for (ConfigPollStats stat : configStats) {
            out.println("<tr>");
            
            // Configuration name
            out.println("<td><span class='config-name'>" + escapeHtml(stat.getConfigIdentifier()) + "</span></td>");
            
            // Total polls
            out.println("<td>" + stat.getTotalPolls() + "</td>");
            
            // Success / Failed
            out.println("<td>");
            out.println("<span style='color: #27ae60; font-weight: bold;'>[OK] " + stat.getSuccessfulPolls() + "</span>");
            out.println(" / ");
            out.println("<span style='color: #e74c3c; font-weight: bold;'>[FAIL] " + stat.getFailedPolls() + "</span>");
            out.println("</td>");
            
            // Success rate with progress bar
            double successRate = stat.getSuccessRate();
            String progressClass = successRate >= 80.0 ? "" : (successRate >= 50.0 ? "medium" : "low");
            out.println("<td>");
            out.println("<div>" + String.format("%.1f%%", successRate) + "</div>");
            out.println("<div class='progress-bar'>");
            out.println("<div class='progress-fill " + progressClass + "' style='width: " + successRate + "%;'></div>");
            out.println("</div>");
            out.println("</td>");
            
            // Health status badge
            String statusClass = "";
            String status = stat.getHealthStatus();
            switch (status) {
                case "Healthy":
                    statusClass = "status-healthy";
                    break;
                case "Warning":
                    statusClass = "status-warning";
                    break;
                case "Critical":
                    statusClass = "status-critical";
                    break;
                default:
                    statusClass = "status-unknown";
            }
            out.println("<td><span class='status-badge " + statusClass + "'>" + status + "</span></td>");
            
            // Last poll
            out.println("<td class='timestamp'>" + formatTimestamp(stat.getLastPollAt()) + "</td>");
            
            // Last success
            out.println("<td class='timestamp'>" + formatTimestamp(stat.getLastSuccessAt()) + "</td>");
            
            // Last error
            out.println("<td>");
            if (stat.getLastError() != null && !stat.getLastError().trim().isEmpty()) {
                String errorPreview = stat.getLastError().length() > 100 ? 
                    stat.getLastError().substring(0, 100) + "..." : stat.getLastError();
                out.println("<div class='error-box'>");
                out.println("<strong>Error:</strong>");
                out.println("<div class='error-text'>" + escapeHtml(errorPreview) + "</div>");
                out.println("</div>");
            } else {
                out.println("<span style='color: #27ae60;'>No errors</span>");
            }
            out.println("</td>");
            
            out.println("</tr>");
        }
        
        out.println("</tbody>");
        out.println("</table>");
    }
    
    private String formatTimestamp(java.sql.Timestamp timestamp) {
        if (timestamp == null) {
            return "<span style='color: #95a5a6;'>Never</span>";
        }
        return timestamp.toString().substring(0, 19); // Remove milliseconds
    }
    
    private String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                   .replace("<", "&lt;")
                   .replace(">", "&gt;")
                   .replace("\"", "&quot;")
                   .replace("'", "&#39;");
    }
}
