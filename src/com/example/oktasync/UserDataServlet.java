package com.example.oktasync;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

@WebServlet("/user-data")
public class UserDataServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        
        try {
            ApplicationManager appManager = new ApplicationManager();
            
            // Get list of applications for selection
            List<ApplicationManager.Application> applications = appManager.getActiveApplications();
            request.setAttribute("applications", applications);
            
            // Get selected application ID
            String appIdParam = request.getParameter("application_id");
            if (appIdParam != null && !appIdParam.isEmpty()) {
                int applicationId = Integer.parseInt(appIdParam);
                
                // Get application details
                ApplicationManager.Application selectedApp = appManager.getApplicationById(applicationId);
                request.setAttribute("selectedApp", selectedApp);
                
                // Get users for selected application
                List<User> users = getUsersByApplication(applicationId);
                request.setAttribute("users", users);
                request.setAttribute("userCount", users.size());
            }
            
            request.getRequestDispatcher("/WEB-INF/user-data.jsp").forward(request, response);
            
        } catch (Exception e) {
            e.printStackTrace();
            request.setAttribute("error", "Error loading user data: " + e.getMessage());
            request.getRequestDispatcher("/WEB-INF/user-data.jsp").forward(request, response);
        }
    }
    
    private List<User> getUsersByApplication(int applicationId) throws Exception {
        List<User> users = new ArrayList<>();
        
        // Query provider_accounts from normalized schema with JOIN to users table
        String sql = "SELECT pa.id, pa.user_id, pa.provider_user_id, pa.provider_email as email, " +
                     "u.first_name, u.last_name, u.display_name, u.status, " +
                     "pa.created_at, pa.updated_at, pa.synced_at " +
                     "FROM provider_accounts pa " +
                     "JOIN users u ON u.id = pa.user_id " +
                     "WHERE pa.application_id = ? ORDER BY u.display_name";
        
        DatabaseConnection dbConn = DatabaseConnection.getInstance();
        try (Connection conn = dbConn.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setInt(1, applicationId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    User user = new User();
                    user.id = rs.getInt("id");
                    user.userId = rs.getInt("user_id"); // v2.3: Canonical user ID for editing
                    user.providerUserId = rs.getString("provider_user_id");
                    user.email = rs.getString("email");
                    user.firstName = rs.getString("first_name");
                    user.lastName = rs.getString("last_name");
                    user.displayName = rs.getString("display_name");
                    user.status = rs.getString("status");
                    user.createdAt = rs.getTimestamp("created_at");
                    user.updatedAt = rs.getTimestamp("updated_at");
                    user.syncedAt = rs.getTimestamp("synced_at");
                    users.add(user);
                }
            }
        }
        
        return users;
    }
    
    // Inner class for User data
    public static class User {
        public int id;                      // provider_accounts.id (for backward compatibility)
        public int userId;                  // users.id (canonical user ID for v2.3 editing)
        public String providerUserId;
        public String email;
        public String firstName;
        public String lastName;
        public String displayName;
        public String status;
        public java.sql.Timestamp createdAt;
        public java.sql.Timestamp updatedAt;
        public java.sql.Timestamp syncedAt;
    }
}
