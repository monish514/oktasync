package com.example.oktasync;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;

/**
 * Servlet to manually trigger synchronization
 * URL: /manual-sync
 */
@WebServlet("/manual-sync")
public class ManualSyncServlet extends HttpServlet {
    
    /**
     * Handle GET request - show manual sync page
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        response.setContentType("text/html; charset=UTF-8");
        PrintWriter out = response.getWriter();
        
        // Build HTML page
        out.println("<!DOCTYPE html>");
        out.println("<html>");
        out.println("<head>");
        out.println("<meta charset='UTF-8'>");
        out.println("<title>Manual Sync - OktaSync</title>");
        out.println("<link rel='stylesheet' href='/oktasync/css/oktasync.css'>");
        out.println("</head>");
        out.println("<body>");
        
        // Header
        out.println("<div class='header'>");
        out.println("  <h1>OktaSync</h1>");
        out.println("  <p class='tagline'>Automated Okta Data Synchronization System</p>");
        out.println("  <div class='nav'>");
        out.println("    <a href='/oktasync/'>Home</a>");
        out.println("    <a href='/oktasync/dashboard'>Dashboard</a>");
        out.println("    <a href='/oktasync/user-data'>Users</a>");
        out.println("    <a href='/oktasync/config'>Config</a>");
        out.println("    <a href='/oktasync/manual-sync' class='active'>Manual Sync</a>");
        out.println("  </div>");
        out.println("</div>");
        
        out.println("<div class='container'>");
        
        out.println("<div class='section'>");
        out.println("<h2 class='section-title'>Manual Synchronization</h2>");
        
        out.println("<div class='info-box'>");
        out.println("Click the button below to trigger an immediate sync from Okta. This will fetch the latest users and events.");
        out.println("</div>");
        
        out.println("<div class='warning-box'>");
        out.println("<strong>Note:</strong> Make sure you have configured your Okta credentials in the Configuration page before syncing.");
        out.println("</div>");
        
        // Show success/error message if present
        String message = request.getParameter("message");
        if ("success".equals(message)) {
            out.println("<div class='success-box'>");
            out.println("<strong>[SUCCESS]</strong> Sync completed successfully! Check the dashboard to view the synced data.");
            out.println("</div>");
        } else if ("error".equals(message)) {
            out.println("<div class='warning-box'>");
            out.println("<strong>[ERROR]</strong> Sync failed! Please check your Okta configuration and try again.");
            out.println("</div>");
        }
        
        // Sync button form
        out.println("<div style='text-align: center; margin-top: 30px;'>");
        out.println("<form method='POST' action='/oktasync/manual-sync' style='display: inline-block;'>");
        out.println("<button type='submit' class='btn'>Start Sync Now</button>");
        out.println("</form>");
        out.println("</div>");
        
        out.println("</div>"); // Close section
        
        out.println("</div>"); // Close container
        
        out.println("</body>");
        out.println("</html>");
    }
    
    /**
     * Handle POST request - trigger manual sync for all active applications
     */
    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        try {
            System.out.println("[INFO] Manual sync triggered by user");
            
            ApplicationManager appManager = new ApplicationManager();
            java.util.List<ApplicationManager.Application> apps = appManager.getActiveApplications();
            
            if (apps.isEmpty()) {
                System.out.println("[WARN] No active applications configured");
                response.sendRedirect("/oktasync/manual-sync?message=error");
                return;
            }
            
            int successCount = 0;
            int failCount = 0;
            
            for (ApplicationManager.Application app : apps) {
                try {
                    System.out.println("[INFO] Manual sync for: " + app.appName);
                    
                    // v2.2: Get config rows with IDs for incremental sync tracking
                    DatabaseConnection dbConn = DatabaseConnection.getInstance();
                    java.util.List<java.util.Map<String, Object>> configRows = dbConn.getApplicationConfigRowsWithIds(app.id);
                    
                    if (configRows == null || configRows.isEmpty()) {
                        System.out.println("[INFO] Skipping " + app.appName + " - no providers configured");
                        continue; // Skip without counting as failure
                    }
                    
                    System.out.println("[INFO] Manual sync for " + app.appName + " - syncing " + configRows.size() + " configuration(s)");
                    
                    int appSuccessCount = 0;
                    int appFailCount = 0;
                    
                    // Sync each configuration
                    for (int i = 0; i < configRows.size(); i++) {
                        java.util.Map<String, Object> configRow = configRows.get(i);
                        int configRowId = (Integer) configRow.get("_row_id");
                        int configNum = (Integer) configRow.get("_config_num");
                        
                        try {
                            System.out.println("[INFO] Syncing config " + configNum + "/" + configRows.size() + " for " + app.appName);
                            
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
                            
                            // FORCE FULL SYNC - Fetch all users, not just changed users
                            UniversalSyncService.SyncSummary summary = syncService.runFullSync("manual_sync_config_" + configNum, true);
                            
                            if (summary.isSuccess()) {
                                appSuccessCount++;
                                System.out.println("[INFO] ✓ " + app.appName + " (Config " + configNum + "): " + 
                                                 summary.getUsersSynced() + " users, " + 
                                                 summary.getEventsSynced() + " events synced");
                            } else {
                                appFailCount++;
                                System.err.println("[ERROR] ✗ " + app.appName + " (Config " + configNum + ") sync failed: " + 
                                                 summary.getErrorMessage());
                            }
                        } catch (Exception e) {
                            appFailCount++;
                            System.err.println("[ERROR] Manual sync failed for " + app.appName + " (Config " + configNum + "): " + 
                                             e.getMessage());
                        }
                    }
                    
                    // Count overall app success/failure
                    if (appSuccessCount > 0) {
                        successCount++;
                        System.out.println("[INFO] " + app.appName + ": " + appSuccessCount + "/" + configRows.size() + " configs synced successfully" +
                                         (appFailCount > 0 ? " (" + appFailCount + " failed)" : ""));
                    } else {
                        failCount++;
                        System.err.println("[ERROR] " + app.appName + ": ALL " + configRows.size() + " configs failed");
                    }
                    
                } catch (Exception e) {
                    failCount++;
                    System.err.println("[ERROR] Manual sync failed for " + app.appName + ": " + e.getMessage());
                }
            }
            
            System.out.println("[INFO] Manual sync complete: " + successCount + " applications successful, " + failCount + " failed");
            
            // Redirect back with appropriate message
            if (successCount > 0) {
                response.sendRedirect("/oktasync/manual-sync?message=success");
            } else {
                response.sendRedirect("/oktasync/manual-sync?message=error");
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] Manual sync failed: " + e.getMessage());
            e.printStackTrace();
            
            // Redirect back with error message
            response.sendRedirect("/oktasync/manual-sync?message=error");
        }
    }
}