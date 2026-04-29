<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ page import="com.example.oktasync.ApplicationManager" %>
<%@ page import="com.example.oktasync.PerAppPollingManager" %>
<%@ page import="com.example.oktasync.DatabaseConnection" %>
<%@ page import="com.example.oktasync.PollStats" %>
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <title>IdentitySync - Home</title>
    <link rel="stylesheet" href="/oktasync/css/oktasync.css">
</head>
<body>
    <!-- Header -->
    <div class="header">
        <h1>IdentitySync</h1>
        <p class="tagline">Multi-Provider Identity Synchronization System</p>
        <div class="nav">
            <a href="/oktasync/" class="active">Home</a>
            <a href="/oktasync/dashboard">Dashboard</a>
            <a href="/oktasync/user-data">Users</a>
            <a href="/oktasync/config">Config</a>
            <a href="/oktasync/manual-sync">Manual Sync</a>
        </div>
    </div>
    
    <!-- Main Container -->
    <div class="container">
        
        <!-- Message Display with Auto-Fade -->
        <div class="message-container">
            <%
                String message = request.getParameter("message");
                if (message != null) {
                    String msgText = "";
                    String msgClass = "success-msg";
                    
                    switch(message) {
                        case "polling_started":
                            msgText = "[SUCCESS] Polling service started successfully!";
                            break;
                        case "polling_stopped":
                            msgText = "[INFO] Polling service stopped.";
                            msgClass = "info-msg";
                            break;
                        case "already_running":
                            msgText = "[INFO] Polling service is already running.";
                            msgClass = "info-msg";
                            break;
                        case "already_stopped":
                            msgText = "[INFO] Polling service is already stopped.";
                            msgClass = "info-msg";
                            break;
                        case "error":
                            msgText = "[ERROR] An error occurred.";
                            msgClass = "error-msg";
                            break;
                        default:
                            msgText = "";
                    }
                    
                    if (!msgText.isEmpty()) {
                        out.println("<div id='statusMessage' class='" + msgClass + "'>" + msgText + "</div>");
                    }
                }
            %>
        </div>
        
        <!-- Navigation Cards Section -->
        <div class="section">
            <h2 class="section-title">Quick Access</h2>
            <div class="cards">
                <a href="/oktasync/dashboard" class="card">
                    <div class="card-icon">[DASH]</div>
                    <div class="card-title">Dashboard</div>
                    <div class="card-desc">View synchronized users, events, and system statistics</div>
                </a>
                
                <a href="/oktasync/config" class="card">
                    <div class="card-icon">[CFG]</div>
                    <div class="card-title">Configuration</div>
                    <div class="card-desc">Manage Okta credentials and polling settings</div>
                </a>
                
                <a href="/oktasync/manual-sync" class="card">
                    <div class="card-icon">[SYNC]</div>
                    <div class="card-title">Manual Sync</div>
                    <div class="card-desc">Trigger immediate synchronization on demand</div>
                </a>
                
                <a href="/oktasync/user-data" class="card">
                    <div class="card-icon">[USER]</div>
                    <div class="card-title">View User Data</div>
                    <div class="card-desc">Browse and filter user data by application</div>
                </a>
            </div>
        </div>
        
        <!-- Polling Control Section -->
        <div class="section control-section">
            <h2 class="section-title">Polling Service Control</h2>
            
            <%
                ApplicationManager controlAppMgr = new ApplicationManager();
                java.util.List<ApplicationManager.Application> controlApps = controlAppMgr.getActiveApplications();
                boolean anyRunning = false;
                for (ApplicationManager.Application app : controlApps) {
                    if (PerAppPollingManager.getInstance().isPollingActive(app.id)) {
                        anyRunning = true;
                        break;
                    }
                }
            %>
            
            <div class="control-buttons">
                <form method="POST" action="/oktasync/polling-control" style="margin: 0;">
                    <input type="hidden" name="action" value="start_all">
                    <button type="submit" class="btn btn-success" <%= anyRunning ? "disabled" : "" %>>
                        <%= anyRunning ? "Already Running" : "Start All Polling" %>
                    </button>
                </form>
                <form method="POST" action="/oktasync/polling-control" style="margin: 0;">
                    <input type="hidden" name="action" value="stop_all">
                    <button type="submit" class="btn btn-danger" <%= !anyRunning ? "disabled" : "" %>>
                        <%= anyRunning ? "Stop All Polling" : "Already Stopped" %>
                    </button>
                </form>
            </div>
        </div>
        
        <!-- Status Display Section -->
        <div class="section">
            <h2 class="section-title">System Status</h2>
            <div class="status-grid">
                <div class="status-card">
                    <div class="status-label">Polling Status</div>
                    <%
                        ApplicationManager statusAppMgr = new ApplicationManager();
                        java.util.List<ApplicationManager.Application> statusApps = statusAppMgr.getActiveApplications();
                        int runningCount = 0;
                        int totalPolls = 0;
                        int successfulPolls = 0;
                        
                        for (ApplicationManager.Application app : statusApps) {
                            if (PerAppPollingManager.getInstance().isPollingActive(app.id)) {
                                runningCount++;
                            }
                            try {
                                PollStats stats = DatabaseConnection.getPollStats(app.id);
                                if (stats != null) {
                                    totalPolls += stats.getTotalPolls();
                                    successfulPolls += stats.getSuccessfulPolls();
                                }
                            } catch (Exception e) {
                                // Ignore stats errors
                            }
                        }
                        
                        if (runningCount > 0) {
                            out.println("<div class='status-value'><span class='badge-running'>RUNNING (" + runningCount + " apps)</span></div>");
                        } else {
                            out.println("<div class='status-value'><span class='badge-stopped'>STOPPED</span></div>");
                        }
                    %>
                </div>
                
                <div class="status-card">
                    <div class="status-label">Total Polls</div>
                    <div class="status-value"><%= totalPolls %></div>
                </div>
                
                <div class="status-card">
                    <div class="status-label">Successful Polls</div>
                    <div class="status-value"><%= successfulPolls %></div>
                </div>
            </div>
        </div>
        
    </div>
    
    <!-- Footer -->
    <div class="footer">
        OktaSync v2.2 | Automated Background Synchronization | &copy; 2025
    </div>
    
    <!-- Auto-fade message script -->
    <script>
        // Auto-fade message after 3 seconds
        window.addEventListener('DOMContentLoaded', function() {
            var messageElement = document.getElementById('statusMessage');
            if (messageElement) {
                // Start fade after 3 seconds
                setTimeout(function() {
                    messageElement.classList.add('fade-out');
                    
                    // Remove from DOM after animation completes (0.5s)
                    setTimeout(function() {
                        messageElement.remove();
                    }, 500);
                }, 3000);
            }
        });

        // Periodically refresh the page to capture latest polling stats
        setInterval(function() {
            if (!document.hidden) {
                window.location.reload();
            }
        }, 15000);
    </script>
</body>
</html>