<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ page import="java.util.List" %>
<%@ page import="com.example.oktasync.ApplicationManager" %>
<%@ page import="com.example.oktasync.UserDataServlet.User" %>
<%@ page import="java.text.SimpleDateFormat" %>
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <title>View User Data - IdentitySync</title>
    <link rel="stylesheet" href="/oktasync/css/oktasync.css">
</head>
<body>
    <!-- Header -->
    <div class="header">
        <h1>IdentitySync</h1>
        <p class="tagline">Multi-Provider Identity Synchronization System</p>
        <div class="nav">
            <a href="/oktasync/">Home</a>
            <a href="/oktasync/dashboard">Dashboard</a>
            <a href="/oktasync/user-data" class="active">Users</a>
            <a href="/oktasync/config">Config</a>
            <a href="/oktasync/manual-sync">Manual Sync</a>
        </div>
    </div>
    
    <div class="container">
        
        <!-- Error Message -->
        <% if (request.getAttribute("error") != null) { %>
            <div class="error-msg">
                <%= request.getAttribute("error") %>
            </div>
        <% } %>
        
        <!-- Application Selection -->
        <div class="section">
            <h2 class="section-title">Select Application</h2>
            
            <form method="GET" action="/oktasync/user-data">
                <div class="form-group">
                    <label for="application_id">Choose Application:</label>
                    <select name="application_id" id="application_id" onchange="this.form.submit()">
                        <option value="">-- Select an application --</option>
                        <%
                            @SuppressWarnings("unchecked")
                            List<ApplicationManager.Application> applications = 
                                (List<ApplicationManager.Application>) request.getAttribute("applications");
                            
                            if (applications != null) {
                                String selectedAppId = request.getParameter("application_id");
                                for (ApplicationManager.Application app : applications) {
                                    String selected = (selectedAppId != null && 
                                                     selectedAppId.equals(String.valueOf(app.id))) ? "selected" : "";
                                    out.println("<option value='" + app.id + "' " + selected + ">" + 
                                              app.displayName + " (" + app.providerType.toUpperCase() + ")" + 
                                              (app.isActive ? "" : " [INACTIVE]") + "</option>");
                                }
                            }
                        %>
                    </select>
                </div>
            </form>
        </div>
        
        <%
            ApplicationManager.Application selectedApp = 
                (ApplicationManager.Application) request.getAttribute("selectedApp");
            
            if (selectedApp != null) {
        %>
        
        <!-- Application Info -->
        <div class="section">
            <div class="stats-grid">
                <div class="stat-card">
                    <div class="stat-label">Application</div>
                    <div class="stat-value" style="font-size: 20px;"><%= selectedApp.displayName %></div>
                </div>
                <div class="stat-card">
                    <div class="stat-label">Provider Type</div>
                    <div class="stat-value" style="font-size: 20px;">
                        <span class="provider-badge provider-<%= selectedApp.providerType.toLowerCase() %>">
                            <%= selectedApp.providerType.toUpperCase() %>
                        </span>
                    </div>
                </div>
                <div class="stat-card">
                    <div class="stat-label">Total Users</div>
                    <div class="stat-value"><%= request.getAttribute("userCount") != null ? request.getAttribute("userCount") : 0 %></div>
                </div>
                <div class="stat-card">
                    <div class="stat-label">Status</div>
                    <div class="stat-value" style="font-size: 20px;">
                        <span class="badge <%= selectedApp.isActive ? "badge-active" : "badge-inactive" %>">
                            <%= selectedApp.isActive ? "ACTIVE" : "INACTIVE" %>
                        </span>
                    </div>
                </div>
            </div>
        </div>
        
        <!-- Users Table -->
        <div class="section">
            <h2 class="section-title">Users</h2>
            
            <%
                @SuppressWarnings("unchecked")
                List<User> users = (List<User>) request.getAttribute("users");
                
                if (users != null && !users.isEmpty()) {
                    SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            %>
            
            <table>
                <thead>
                    <tr>
                        <th>Display Name</th>
                        <th>Email</th>
                        <th>First Name</th>
                        <th>Last Name</th>
                        <th>Status</th>
                        <th>Provider ID</th>
                        <th>Last Synced</th>
                        <th>Actions</th>
                    </tr>
                </thead>
                <tbody>
                    <%
                        for (User user : users) {
                            String statusClass = "badge-inactive";
                            if ("ACTIVE".equalsIgnoreCase(user.status)) {
                                statusClass = "badge-active";
                            } else if ("SUSPENDED".equalsIgnoreCase(user.status)) {
                                statusClass = "badge-suspended";
                            }
                    %>
                    <tr>
                        <td><strong><%= user.displayName %></strong></td>
                        <td><span class='email-link' onclick='showUserDetails("<%= user.email %>")'><%= user.email %></span></td>
                        <td><%= user.firstName != null ? user.firstName : "" %></td>
                        <td><%= user.lastName != null ? user.lastName : "" %></td>
                        <td><span class="badge <%= statusClass %>"><%= user.status %></span></td>
                        <td style="font-family: monospace; font-size: 12px;"><%= user.providerUserId %></td>
                        <td><%= user.syncedAt != null ? dateFormat.format(user.syncedAt) : "Never" %></td>
                        <td>
                            <a href="/oktasync/edit-user?userId=<%= user.userId %>&applicationId=<%= selectedApp.id %>" 
                               class="btn-edit" 
                               title="Edit user">
                                Edit
                            </a>
                        </td>
                    </tr>
                    <% } %>
                </tbody>
            </table>
            
            <% } else { %>
                <div class="no-data">
                    No users found for this application. Users will appear here after synchronization.
                </div>
            <% } %>
        </div>
        
        <% } else if (request.getParameter("application_id") == null) { %>
        
        <!-- Initial State -->
        <div class="section">
            <div class="info-msg">
                👆 Please select an application from the dropdown above to view its user data.
            </div>
        </div>
        
        <% } %>
        
    </div>
    
    <!-- User Details Modal -->
    <div id="userModal" class="modal">
        <div class="modal-content">
            <div class="modal-header">
                <h2 id="modalUserEmail"></h2>
                <span class="close">&times;</span>
            </div>
            <div id="modalBody" class="modal-body">
                <div class="loading">Loading user details...</div>
            </div>
        </div>
    </div>
    
    <script>
        function showUserDetails(email) {
            const modal = document.getElementById('userModal');
            const modalBody = document.getElementById('modalBody');
            const modalUserEmail = document.getElementById('modalUserEmail');
            
            modalUserEmail.textContent = email;
            modalBody.innerHTML = '<div class="loading">Loading user details...</div>';
            modal.style.display = 'block';
            
            fetch('/oktasync/user-details?email=' + encodeURIComponent(email) + '&format=json')
                .then(response => response.json())
                .then(data => {
                    if (!data.applications || data.applications.length === 0) {
                        modalBody.innerHTML = '<div class="no-data">No user data found for this email.</div>';
                        return;
                    }
                    
                    let html = '';
                    data.applications.forEach((user, index) => {
                        html += '<div class="app-card">';
                        html += '  <div class="app-card-header" onclick="toggleAppDetails(' + index + ')">';
                        html += '    <h3>' + escapeHtml(user.applicationName) + ' (' + escapeHtml(user.provider) + ')</h3>';
                        html += '    <span class="toggle-icon" id="toggle-' + index + '">▼</span>';
                        html += '  </div>';
                        html += '  <div class="app-card-body" id="app-body-' + index + '">';
                        html += '    <div class="detail-row"><span class="detail-label">Display Name:</span><span class="detail-value">' + escapeHtml(user.displayName) + '</span></div>';
                        html += '    <div class="detail-row"><span class="detail-label">Email:</span><span class="detail-value">' + escapeHtml(user.email) + '</span></div>';
                        html += '    <div class="detail-row"><span class="detail-label">First Name:</span><span class="detail-value">' + escapeHtml(user.firstName) + '</span></div>';
                        html += '    <div class="detail-row"><span class="detail-label">Last Name:</span><span class="detail-value">' + escapeHtml(user.lastName) + '</span></div>';
                        html += '    <div class="detail-row"><span class="detail-label">Status:</span><span class="detail-value">' + escapeHtml(user.status) + '</span></div>';
                        html += '    <div class="detail-row"><span class="detail-label">Provider User ID:</span><span class="detail-value">' + escapeHtml(user.providerUserId) + '</span></div>';
                        html += '    <div class="detail-row"><span class="detail-label">Last Synced:</span><span class="detail-value">' + escapeHtml(user.syncedAt) + '</span></div>';
                        html += '  </div>';
                        html += '</div>';
                    });
                    
                    modalBody.innerHTML = html;
                })
                .catch(error => {
                    console.error('Error fetching user details:', error);
                    modalBody.innerHTML = '<div class="error-msg">Error loading user details. Please try again.</div>';
                });
        }
        
        function toggleAppDetails(index) {
            const body = document.getElementById('app-body-' + index);
            const toggle = document.getElementById('toggle-' + index);
            
            if (body.classList.contains('expanded')) {
                body.classList.remove('expanded');
                toggle.classList.remove('expanded');
            } else {
                body.classList.add('expanded');
                toggle.classList.add('expanded');
            }
        }
        
        function closeModal() {
            document.getElementById('userModal').style.display = 'none';
        }
        
        function escapeHtml(text) {
            if (!text) return '';
            const div = document.createElement('div');
            div.textContent = text;
            return div.innerHTML;
        }
        
        // Close modal when clicking the X
        document.querySelector('.close').onclick = closeModal;
        
        // Close modal when clicking outside of it
        window.onclick = function(event) {
            const modal = document.getElementById('userModal');
            if (event.target == modal) {
                closeModal();
            }
        }
    </script>
    
    <!-- Footer -->
        </script>
    
</body>
</html>
    
</body>
</html>
