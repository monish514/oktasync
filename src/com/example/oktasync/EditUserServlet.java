package com.example.oktasync;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.sql.*;
import java.util.*;

/**
 * Servlet for editing user data with cross-platform synchronization
 * GET:  Display edit form with current user data
 * POST: Process user updates and queue for provider sync
 * Features:
 * - Edit common fields (first_name, last_name, email, display_name)
 * - Choose update scope: single application or all applications
 * - Validation and error handling
 * - Success/error messages with session flash
 */
@WebServlet("/edit-user")
public class EditUserServlet extends HttpServlet {
    
    /**
     * GET: Show user edit form
     * 
     * Required parameters:
     * - userId: Canonical user ID to edit
     * 
     * Optional parameters:
     * - applicationId: Pre-select application for single-app updates
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        Connection conn = null;
        
        try {
            // Get user ID from request
            String userIdParam = request.getParameter("userId");
            if (userIdParam == null || userIdParam.trim().isEmpty()) {
                request.setAttribute("errorMessage", "User ID is required");
                request.getRequestDispatcher("/WEB-INF/error.jsp").forward(request, response);
                return;
            }
            
            int userId = Integer.parseInt(userIdParam);
            
            // Get optional application ID
            String appIdParam = request.getParameter("applicationId");
            Integer preselectedAppId = null;
            if (appIdParam != null && !appIdParam.trim().isEmpty()) {
                preselectedAppId = Integer.parseInt(appIdParam);
            }
            
            conn = DatabaseConnection.getInstance().getConnection();
            
            // Fetch user data
            UserData user = getUserData(conn, userId);
            if (user == null) {
                request.setAttribute("errorMessage", "User not found with ID: " + userId);
                request.getRequestDispatcher("/WEB-INF/error.jsp").forward(request, response);
                return;
            }
            
            // Fetch applications where this user exists
            List<ApplicationInfo> applications = getApplicationsForUser(conn, userId);
            
            // Set attributes for JSP
            request.setAttribute("user", user);
            request.setAttribute("applications", applications);
            request.setAttribute("preselectedAppId", preselectedAppId);
            
            // Forward to edit form
            request.getRequestDispatcher("/WEB-INF/edit-user.jsp").forward(request, response);
            
        } catch (NumberFormatException e) {
            request.setAttribute("errorMessage", "Invalid user ID format");
            request.getRequestDispatcher("/WEB-INF/error.jsp").forward(request, response);
            
        } catch (Exception e) {
            System.err.println("[ERROR] [EditUserServlet] Error loading edit form: " + e.getMessage());
            e.printStackTrace();
            request.setAttribute("errorMessage", "Error loading user data: " + e.getMessage());
            request.getRequestDispatcher("/WEB-INF/error.jsp").forward(request, response);
            
        } finally {
            if (conn != null) {
                try {
                    conn.close();
                } catch (SQLException e) {
                    e.printStackTrace();
                }
            }
        }
    }
    
    /**
     * POST: Process user update
     * 
     * Form parameters:
     * - userId: Canonical user ID
     * - first_name: Updated first name
     * - last_name: Updated last name
     * - email: Updated email
     * - display_name: Updated display name (optional)
     * - update_scope: "single_app" or "all_apps"
     * - application_id: Application ID (required if scope is single_app)
     */
    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        HttpSession session = request.getSession();
        
        try {
            // Parse form data
            int userId = Integer.parseInt(request.getParameter("userId"));
            String firstName = request.getParameter("first_name");
            String lastName = request.getParameter("last_name");
            String email = request.getParameter("email");
            String displayName = request.getParameter("display_name");
            String updateScope = request.getParameter("update_scope");
            String appIdParam = request.getParameter("application_id");
            
            // Build updates map (only include fields that were provided)
            Map<String, String> updates = new HashMap<>();
            if (firstName != null && !firstName.trim().isEmpty()) {
                updates.put("first_name", firstName.trim());
            }
            if (lastName != null && !lastName.trim().isEmpty()) {
                updates.put("last_name", lastName.trim());
            }
            if (email != null && !email.trim().isEmpty()) {
                updates.put("email", email.trim());
            }
            if (displayName != null && !displayName.trim().isEmpty()) {
                updates.put("display_name", displayName.trim());
            }
            
            // Validate update scope
            if (updateScope == null || (!updateScope.equals("single_app") && !updateScope.equals("all_apps"))) {
                session.setAttribute("errorMessage", "Invalid update scope");
                response.sendRedirect("edit-user?userId=" + userId);
                return;
            }
            
            // Parse application ID if needed
            Integer applicationId = null;
            if ("single_app".equals(updateScope)) {
                if (appIdParam == null || appIdParam.trim().isEmpty()) {
                    session.setAttribute("errorMessage", "Application ID is required for single application updates");
                    response.sendRedirect("edit-user?userId=" + userId);
                    return;
                }
                applicationId = Integer.parseInt(appIdParam);
            }
            
            // Get current user (for audit trail)
            // In production, this should come from authentication/session
            String updatedBy = (String) session.getAttribute("username");
            if (updatedBy == null) {
                updatedBy = "admin"; // Default for now
            }
            
            // Call UserUpdateService
            System.out.println("[EditUserServlet] Processing update for user " + userId);
            System.out.println("[EditUserServlet] Scope: " + updateScope + ", App: " + applicationId);
            System.out.println("[EditUserServlet] Updates: " + updates);
            
            UserUpdateService service = new UserUpdateService();
            UserUpdateService.UpdateResult result = service.updateUser(
                userId,
                updates,
                updateScope,
                applicationId,
                updatedBy
            );
            
            // Set session message based on result
            if (result.isSuccess()) {
                session.setAttribute("successMessage", result.getMessage());
                System.out.println("[EditUserServlet] Update successful: " + result.getMessage());
            } else {
                session.setAttribute("errorMessage", result.getMessage());
                System.err.println("[EditUserServlet] Update failed: " + result.getMessage());
            }
            
            // Redirect back to user details page - use email parameter
            // If email was updated, use the new email; otherwise fetch the current email
            String redirectEmail = email;
            if (redirectEmail == null || redirectEmail.trim().isEmpty()) {
                // Fetch current email from database
                Connection conn = null;
                try {
                    conn = DatabaseConnection.getInstance().getConnection();
                    String sql = "SELECT email FROM users WHERE id = ?";
                    try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                        stmt.setInt(1, userId);
                        try (ResultSet rs = stmt.executeQuery()) {
                            if (rs.next()) {
                                redirectEmail = rs.getString("email");
                            }
                        }
                    }
                } catch (SQLException e) {
                    System.err.println("[EditUserServlet] Error fetching email for redirect: " + e.getMessage());
                } finally {
                    if (conn != null) {
                        try { conn.close(); } catch (SQLException e) {}
                    }
                }
            }
            response.sendRedirect("user-details?email=" + java.net.URLEncoder.encode(redirectEmail, "UTF-8"));
            
        } catch (NumberFormatException e) {
            session.setAttribute("errorMessage", "Invalid input format");
            response.sendRedirect(request.getHeader("Referer"));
            
        } catch (Exception e) {
            System.err.println("[ERROR] [EditUserServlet] Error processing update: " + e.getMessage());
            e.printStackTrace();
            session.setAttribute("errorMessage", "Error updating user: " + e.getMessage());
            response.sendRedirect(request.getHeader("Referer"));
        }
    }
    
    /**
     * Fetch user data from database
     */
    private UserData getUserData(Connection conn, int userId) throws SQLException {
        String sql = "SELECT id, email, first_name, last_name, display_name, created_at, updated_at " +
                     "FROM users WHERE id = ?";
        
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    UserData user = new UserData();
                    user.id = rs.getInt("id");
                    user.email = rs.getString("email");
                    user.firstName = rs.getString("first_name");
                    user.lastName = rs.getString("last_name");
                    user.displayName = rs.getString("display_name");
                    user.createdAt = rs.getTimestamp("created_at");
                    user.updatedAt = rs.getTimestamp("updated_at");
                    return user;
                }
            }
        }
        
        return null;
    }
    
    /**
     * Get list of applications where user has accounts
     */
    private List<ApplicationInfo> getApplicationsForUser(Connection conn, int userId) throws SQLException {
        List<ApplicationInfo> applications = new ArrayList<>();
        
        String sql = "SELECT DISTINCT a.id, a.app_name, p.name AS provider_type " +
                     "FROM applications a " +
                     "INNER JOIN providers p ON a.provider_id = p.id " +
                     "INNER JOIN provider_accounts pa ON a.id = pa.application_id " +
                     "WHERE pa.user_id = ? " +
                     "ORDER BY a.app_name";
        
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    ApplicationInfo app = new ApplicationInfo();
                    app.id = rs.getInt("id");
                    app.name = rs.getString("app_name");
                    app.providerType = rs.getString("provider_type");
                    applications.add(app);
                }
            }
        }
        
        return applications;
    }
    
    /**
     * Inner class for user data
     */
    public static class UserData {
        public int id;
        public String email;
        public String firstName;
        public String lastName;
        public String displayName;
        public Timestamp createdAt;
        public Timestamp updatedAt;
        
        // Getters for JSP EL access
        public int getId() { return id; }
        public String getEmail() { return email; }
        public String getFirstName() { return firstName; }
        public String getLastName() { return lastName; }
        public String getDisplayName() { return displayName; }
        public Timestamp getCreatedAt() { return createdAt; }
        public Timestamp getUpdatedAt() { return updatedAt; }
    }
    
    /**
     * Inner class for application info
     */
    public static class ApplicationInfo {
        public int id;
        public String name;
        public String providerType;
        
        // Getters for JSP EL access
        public int getId() { return id; }
        public String getName() { return name; }
        public String getProviderType() { return providerType; }
    }
}
