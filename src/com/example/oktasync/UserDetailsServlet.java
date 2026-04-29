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
import java.util.*;

/**
 * Servlet to get user details across all applications
 * Returns JSON with user information for a specific email
 */
@WebServlet("/user-details")
public class UserDetailsServlet extends HttpServlet {
    
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        String email = request.getParameter("email");
        String format = request.getParameter("format"); // Support both JSON and HTML
        
        if (email == null || email.trim().isEmpty()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"Email parameter is required\"}");
            return;
        }
        
        try {
            List<UserDetails> userDetails = getUserDetailsByEmail(email.trim());
            
            // Return JSON if format=json is specified, otherwise return HTML
            if ("json".equalsIgnoreCase(format)) {
                renderJSON(response, email, userDetails);
            } else {
                renderHTML(response, email, userDetails);
            }
            
        } catch (Exception e) {
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            PrintWriter out = response.getWriter();
            out.println("{\"error\": " + jsonString(e.getMessage()) + "}");
            System.err.println("[ERROR] Error fetching user details: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    private void renderHTML(HttpServletResponse response, String email, List<UserDetails> userDetails) throws IOException {
        response.setContentType("text/html; charset=UTF-8");
        PrintWriter out = response.getWriter();
        
        out.println("<!DOCTYPE html>");
        out.println("<html>");
        out.println("<head>");
        out.println("    <meta charset='UTF-8'>");
        out.println("    <meta name='viewport' content='width=device-width, initial-scale=1.0'>");
        out.println("    <title>User Details - " + escapeHtml(email) + "</title>");
        out.println("    <link rel='stylesheet' href='/oktasync/css/oktasync.css'>");
        out.println("</head>");
        out.println("<body>");
        out.println("    <div class='header'>");
        out.println("        <h1>User Details</h1>");
        out.println("        <p class='tagline'>" + escapeHtml(email) + "</p>");
        out.println("    </div>");
        out.println("    <div class='container'>");
        out.println("        <a href='/oktasync/dashboard' class='btn back-link'>Back to Dashboard</a>");
        
        if (userDetails.isEmpty()) {
            out.println("        <div class='no-data'>");
            out.println("            <h2>No Applications Found</h2>");
            out.println("            <p>This user is not currently synced to any applications.</p>");
            out.println("        </div>");
        } else {
            out.println("        <div class='applications-grid'>");
            for (UserDetails user : userDetails) {
                out.println("            <div class='app-card'>");
                out.println("                <div class='app-card-header'>");
                out.println("                    <h2>" + escapeHtml(user.applicationName) + "</h2>");
                out.println("                    <div class='provider'>Provider: " + escapeHtml(user.providerType) + "</div>");
                out.println("                </div>");
                out.println("                <div class='app-card-body'>");
                
                out.println("                    <div class='detail-row'>");
                out.println("                        <div class='detail-label'>Display Name</div>");
                out.println("                        <div class='detail-value'>" + escapeHtml(user.displayName) + "</div>");
                out.println("                    </div>");
                
                out.println("                    <div class='detail-row'>");
                out.println("                        <div class='detail-label'>First Name</div>");
                out.println("                        <div class='detail-value'>" + escapeHtml(user.firstName) + "</div>");
                out.println("                    </div>");
                
                out.println("                    <div class='detail-row'>");
                out.println("                        <div class='detail-label'>Last Name</div>");
                out.println("                        <div class='detail-value'>" + escapeHtml(user.lastName) + "</div>");
                out.println("                    </div>");
                
                out.println("                    <div class='detail-row'>");
                out.println("                        <div class='detail-label'>Provider User ID</div>");
                out.println("                        <div class='detail-value'>" + escapeHtml(user.providerUserId) + "</div>");
                out.println("                    </div>");
                
                out.println("                    <div class='detail-row'>");
                out.println("                        <div class='detail-label'>Email</div>");
                out.println("                        <div class='detail-value'>" + escapeHtml(user.email) + "</div>");
                out.println("                    </div>");
                
                out.println("                    <div class='detail-row'>");
                out.println("                        <div class='detail-label'>Status</div>");
                out.println("                        <div class='detail-value'>");
                String statusClass = "ACTIVE".equalsIgnoreCase(user.status) ? "status-active" : "status-inactive";
                out.println("                            <span class='status-badge " + statusClass + "'>" + escapeHtml(user.status) + "</span>");
                out.println("                        </div>");
                out.println("                    </div>");
                
                out.println("                    <div class='detail-row'>");
                out.println("                        <div class='detail-label'>Last Synced</div>");
                out.println("                        <div class='detail-value'>" + escapeHtml(user.syncedAt != null ? user.syncedAt : "Never") + "</div>");
                out.println("                    </div>");
                
                out.println("                </div>");
                out.println("            </div>");
            }
            out.println("        </div>");
        }
        
        out.println("    </div>");
        out.println("</body>");
        out.println("</html>");
    }
    
    private void renderJSON(HttpServletResponse response, String email, List<UserDetails> userDetails) throws IOException {
        response.setContentType("application/json; charset=UTF-8");
        PrintWriter out = response.getWriter();
        
        // Build JSON response
        out.println("{");
        out.println("  \"email\": " + jsonString(email) + ",");
        out.println("  \"applications\": [");
        
        for (int i = 0; i < userDetails.size(); i++) {
            UserDetails user = userDetails.get(i);
            out.println("    {");
            out.println("      \"applicationId\": " + user.applicationId + ",");
            out.println("      \"applicationName\": " + jsonString(user.applicationName) + ",");
            out.println("      \"provider\": " + jsonString(user.providerType) + ",");
            out.println("      \"providerUserId\": " + jsonString(user.providerUserId) + ",");
            out.println("      \"displayName\": " + jsonString(user.displayName) + ",");
            out.println("      \"email\": " + jsonString(user.email) + ",");
            out.println("      \"firstName\": " + jsonString(user.firstName) + ",");
            out.println("      \"lastName\": " + jsonString(user.lastName) + ",");
            out.println("      \"status\": " + jsonString(user.status) + ",");
            out.println("      \"syncedAt\": " + jsonString(user.syncedAt) + "");
            out.print("    }");
            if (i < userDetails.size() - 1) {
                out.println(",");
            } else {
                out.println();
            }
        }
        
        out.println("  ]");
        out.println("}");
    }
    
    private String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("\"", "&quot;")
                    .replace("'", "&#x27;");
    }
    
    private List<UserDetails> getUserDetailsByEmail(String email) throws Exception {
        List<UserDetails> results = new ArrayList<>();
        Connection conn = null;
        
        try {
            conn = DatabaseConnection.getInstance().getConnection();
            
            // Query from normalized provider_accounts table
            String sql = "SELECT pa.provider_user_id, pa.provider_email as email, " +
                         "u.first_name, u.last_name, u.display_name, u.status, " +
                         "pa.synced_at, a.id as application_id, " +
                         "p.display_name as provider, a.display_name as application_name " +
                         "FROM provider_accounts pa " +
                         "JOIN users u ON u.id = pa.user_id " +
                         "JOIN providers p ON p.id = pa.provider_id " +
                         "JOIN applications a ON a.id = pa.application_id " +
                         "WHERE u.email = ?";
            
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, email);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        UserDetails user = new UserDetails();
                        user.applicationId = rs.getInt("application_id");
                        user.providerUserId = rs.getString("provider_user_id");
                        user.email = rs.getString("email");
                        user.firstName = rs.getString("first_name");
                        user.lastName = rs.getString("last_name");
                        user.displayName = rs.getString("display_name");
                        user.status = rs.getString("status");
                        java.sql.Timestamp syncedAt = rs.getTimestamp("synced_at");
                        user.syncedAt = syncedAt != null ? syncedAt.toString() : null;
                        user.providerType = rs.getString("provider");
                        user.applicationName = rs.getString("application_name");
                        results.add(user);
                    }
                }
            }
            
        } finally {
            if (conn != null) {
                try {
                    conn.close();
                } catch (Exception e) {}
            }
        }
        
        return results;
    }
    
    private String jsonString(String value) {
        if (value == null) {
            return "null";
        }
        // Escape JSON special characters
        String escaped = value.replace("\\", "\\\\")
                              .replace("\"", "\\\"")
                              .replace("\n", "\\n")
                              .replace("\r", "\\r")
                              .replace("\t", "\\t")
                              .replace("\b", "\\b")
                              .replace("\f", "\\f");
        
        // Also handle control characters and special chars that might break JSON
        StringBuilder sb = new StringBuilder();
        for (char c : escaped.toCharArray()) {
            if (c < 32) {
                // Control characters - use unicode escape
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return "\"" + sb.toString() + "\"";
    }
    
    /**
     * Inner class to hold user details
     */
    private static class UserDetails {
        int applicationId;
        String applicationName;
        String providerType;
        String providerUserId;
        String displayName;
        String email;
        String firstName;
        String lastName;
        String status;
        String syncedAt;
    }
}
