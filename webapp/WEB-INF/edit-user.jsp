<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<%@ page import="com.example.oktasync.EditUserServlet.UserData" %>
<%@ page import="com.example.oktasync.EditUserServlet.ApplicationInfo" %>
<%@ page import="java.util.List" %>
<%
    UserData user = (UserData) request.getAttribute("user");
    List<ApplicationInfo> applications = (List<ApplicationInfo>) request.getAttribute("applications");
    Integer preselectedAppId = (Integer) request.getAttribute("preselectedAppId");
    
    String errorMessage = (String) session.getAttribute("errorMessage");
    if (errorMessage != null) {
        session.removeAttribute("errorMessage");
    }
%>
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Edit User - IdentitySync</title>
    <link rel="stylesheet" href="/oktasync/css/oktasync.css">
    <style>
        .edit-container {
            max-width: 800px;
            margin: 40px auto;
            padding: 30px;
            background: white;
            border-radius: 8px;
            box-shadow: 0 2px 8px rgba(0,0,0,0.1);
        }
        
        .page-header {
            margin-bottom: 30px;
            border-bottom: 2px solid #000000;
            padding-bottom: 15px;
        }
        
        .page-header h2 {
            margin: 0;
            color: #000000;
        }
        
        .page-header .user-email {
            color: #666666;
            font-size: 14px;
            margin-top: 5px;
        }
        
        .form-group {
            margin-bottom: 20px;
        }
        
        .form-group label {
            display: block;
            margin-bottom: 8px;
            font-weight: 600;
            color: #000000;
        }
        
        .form-group label.required::after {
            content: " *";
            color: #000000;
        }
        
        .form-group input[type="text"],
        .form-group input[type="email"],
        .form-group select {
            width: 100%;
            padding: 10px;
            border: 1px solid #cccccc;
            border-radius: 4px;
            font-size: 14px;
            box-sizing: border-box;
        }
        
        .form-group input:focus,
        .form-group select:focus {
            outline: none;
            border-color: #000000;
            box-shadow: 0 0 0 3px rgba(0, 0, 0, 0.1);
        }
        
        .form-group .help-text {
            font-size: 12px;
            color: #666;
            margin-top: 5px;
        }
        
        .radio-group {
            margin-top: 10px;
        }
        
        .radio-group label {
            display: block;
            margin-bottom: 10px;
            font-weight: normal;
            cursor: pointer;
        }
        
        .radio-group input[type="radio"] {
            margin-right: 8px;
        }
        
        .scope-info {
            background: #f0f0f0;
            border-left: 4px solid #000000;
            padding: 12px;
            margin-top: 10px;
            border-radius: 4px;
        }
        
        .scope-info.all-apps {
            background: #f9f9f9;
            border-left-color: #444444;
        }
        
        .button-group {
            display: flex;
            gap: 10px;
            margin-top: 30px;
            padding-top: 20px;
            border-top: 1px solid #eee;
        }
        
        .btn {
            padding: 12px 24px;
            border: 1px solid #000000;
            border-radius: 4px;
            font-size: 14px;
            font-weight: 600;
            cursor: pointer;
            transition: all 0.2s;
        }
        
        .btn-primary {
            background: #000000;
            color: #ffffff;
        }
        
        .btn-primary:hover {
            background: #333333;
        }
        
        .btn-secondary {
            background: #ffffff;
            color: #000000;
        }
        
        .btn-secondary:hover {
            background: #000000;
            color: #ffffff;
        }
        
        .alert {
            padding: 12px 16px;
            margin-bottom: 20px;
            border-radius: 4px;
            border-left: 4px solid;
        }
        
        .alert-error {
            background: #f0f0f0;
            border-left-color: #000000;
            color: #000000;
        }
        
        .alert-warning {
            background: #f9f9f9;
            border-left-color: #444444;
            color: #000000;
        }
        
        .confirmation-box {
            background: #f9f9f9;
            border: 2px dashed #000000;
            padding: 20px;
            margin-top: 20px;
            border-radius: 4px;
            display: none;
        }
        
        .confirmation-box.show {
            display: block;
        }
        
        .confirmation-box h4 {
            margin-top: 0;
            color: #000000;
        }
        
        .confirmation-box ul {
            margin: 10px 0;
            padding-left: 20px;
        }
        
        .app-count {
            display: inline-block;
            background: #000000;
            color: #ffffff;
            padding: 2px 8px;
            border-radius: 12px;
            font-size: 12px;
            font-weight: bold;
            margin-left: 5px;
        }
    </style>
</head>
<body>
    <div class="edit-container">
        <div class="page-header">
            <h2>Edit User</h2>
            <div class="user-email">User ID: <%= user.getId() %> | Email: <%= user.getEmail() %></div>
        </div>
        
        <% if (errorMessage != null) { %>
            <div class="alert alert-error">
                <strong>Error:</strong> <%= errorMessage %>
            </div>
        <% } %>
        
        <% if (applications.isEmpty()) { %>
            <div class="alert alert-warning">
                <strong>Warning:</strong> This user has no provider accounts. Updates will only affect the canonical user record.
            </div>
        <% } %>
        
        <form method="POST" action="edit-user" id="editUserForm" onsubmit="return confirmSubmit(event)">
            <input type="hidden" name="userId" value="<%= user.getId() %>">
            
            <!-- User Fields -->
            <div class="form-group">
                <label for="first_name" class="required">First Name</label>
                <input type="text" 
                       id="first_name" 
                       name="first_name" 
                       value="<%= user.getFirstName() != null ? user.getFirstName() : "" %>" 
                       required
                       maxlength="100">
                <div class="help-text">Maximum 100 characters</div>
            </div>
            
            <div class="form-group">
                <label for="last_name" class="required">Last Name</label>
                <input type="text" 
                       id="last_name" 
                       name="last_name" 
                       value="<%= user.getLastName() != null ? user.getLastName() : "" %>" 
                       required
                       maxlength="100">
                <div class="help-text">Maximum 100 characters</div>
            </div>
            
            <div class="form-group">
                <label for="email" class="required">Email</label>
                <input type="email" 
                       id="email" 
                       name="email" 
                       value="<%= user.getEmail() != null ? user.getEmail() : "" %>" 
                       required>
                <div class="help-text">Valid email address required</div>
            </div>
            
            <div class="form-group">
                <label for="display_name">Display Name</label>
                <input type="text" 
                       id="display_name" 
                       name="display_name" 
                       value="<%= user.getDisplayName() != null ? user.getDisplayName() : "" %>"
                       maxlength="200">
                <div class="help-text">Optional, maximum 200 characters</div>
            </div>
            
            <% if (!applications.isEmpty()) { %>
            <!-- Update Scope Selection -->
            <div class="form-group">
                <label>Apply changes to:</label>
                <div class="radio-group">
                    <label>
                        <input type="radio" 
                               name="update_scope" 
                               value="all_apps" 
                               checked 
                               onclick="updateScopeInfo()">
                        All applications 
                        <span class="app-count"><%= applications.size() %></span>
                    </label>
                    <label>
                        <input type="radio" 
                               name="update_scope" 
                               value="single_app" 
                               onclick="updateScopeInfo()">
                        Selected application only
                    </label>
                </div>
                
                <div id="scope-info-all" class="scope-info all-apps">
                    <strong>⚠️ Important:</strong> Changes will be synchronized to ALL <%= applications.size() %> application(s):
                    <ul>
                        <% for (ApplicationInfo app : applications) { %>
                            <li><%= app.getName() %> (<%= app.getProviderType() %>)</li>
                        <% } %>
                    </ul>
                </div>
                
                <div id="scope-info-single" class="scope-info" style="display:none;">
                    <strong>ℹ️ Note:</strong> Changes will only affect the selected application below.
                </div>
            </div>
            
            <!-- Application Selection (shown only for single_app) -->
            <div class="form-group" id="app-select-group" style="display:none;">
                <label for="application_id">Select Application:</label>
                <select id="application_id" name="application_id">
                    <option value="">-- Select Application --</option>
                    <% for (ApplicationInfo app : applications) { %>
                        <option value="<%= app.getId() %>" 
                                <%= (preselectedAppId != null && preselectedAppId == app.getId()) ? "selected" : "" %>>
                            <%= app.getName() %> (<%= app.getProviderType() %>)
                        </option>
                    <% } %>
                </select>
            </div>
            <% } else { %>
                <input type="hidden" name="update_scope" value="all_apps">
            <% } %>
            
            <!-- Confirmation Box -->
            <div id="confirmationBox" class="confirmation-box">
                <h4>⚠️ Confirm Your Changes</h4>
                <p>You are about to update:</p>
                <ul id="changesList"></ul>
                <p id="scopeMessage"></p>
            </div>
            
            <!-- Buttons -->
            <div class="button-group">
                <button type="submit" class="btn btn-primary" id="submitBtn">
                    💾 Save Changes
                </button>
                <button type="button" class="btn btn-secondary" onclick="window.history.back()">
                    ❌ Cancel
                </button>
            </div>
        </form>
    </div>
    
    <script>
        // Track original values for change detection
        const originalValues = {
            first_name: '<%= user.getFirstName() != null ? user.getFirstName() : "" %>',
            last_name: '<%= user.getLastName() != null ? user.getLastName() : "" %>',
            email: '<%= user.getEmail() != null ? user.getEmail() : "" %>',
            display_name: '<%= user.getDisplayName() != null ? user.getDisplayName() : "" %>'
        };
        
        // Update scope info display
        function updateScopeInfo() {
            const scope = document.querySelector('input[name="update_scope"]:checked').value;
            const appSelectGroup = document.getElementById('app-select-group');
            const scopeInfoAll = document.getElementById('scope-info-all');
            const scopeInfoSingle = document.getElementById('scope-info-single');
            
            if (scope === 'single_app') {
                appSelectGroup.style.display = 'block';
                scopeInfoAll.style.display = 'none';
                scopeInfoSingle.style.display = 'block';
                document.getElementById('application_id').required = true;
            } else {
                appSelectGroup.style.display = 'none';
                scopeInfoAll.style.display = 'block';
                scopeInfoSingle.style.display = 'none';
                document.getElementById('application_id').required = false;
            }
        }
        
        // Confirm before submit
        function confirmSubmit(event) {
            // Detect changes
            const changes = [];
            const formData = new FormData(document.getElementById('editUserForm'));
            
            for (let [key, value] of formData.entries()) {
                if (originalValues.hasOwnProperty(key) && originalValues[key] !== value) {
                    const fieldName = key.replace('_', ' ').replace(/\b\w/g, l => l.toUpperCase());
                    changes.push('<li><strong>' + fieldName + ':</strong> "' + originalValues[key] + '" → "' + value + '"</li>');
                }
            }
            
            if (changes.length === 0) {
                alert('No changes detected. Please modify at least one field.');
                event.preventDefault();
                return false;
            }
            
            // Show confirmation
            const scope = document.querySelector('input[name="update_scope"]:checked').value;
            const appCount = <%= applications.size() %>;
            
            let scopeMsg = '';
            if (scope === 'all_apps') {
                scopeMsg = '<strong>These changes will be synchronized to ALL ' + appCount + ' application(s).</strong>';
            } else {
                const appSelect = document.getElementById('application_id');
                const appName = appSelect.options[appSelect.selectedIndex].text;
                scopeMsg = '<strong>These changes will be applied to: ' + appName + ' only.</strong>';
            }
            
            const changesList = document.getElementById('changesList');
            const scopeMessage = document.getElementById('scopeMessage');
            
            changesList.innerHTML = changes.join('');
            scopeMessage.innerHTML = scopeMsg;
            
            const confirmBox = document.getElementById('confirmationBox');
            confirmBox.classList.add('show');
            
            // Scroll to confirmation
            confirmBox.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
            
            // Ask for final confirmation
            const scopeText = (scope === 'all_apps' ? 'All applications' : 'Selected application');
            const confirmed = confirm(
                'Are you sure you want to save these changes?\n\n' +
                'Changes: ' + changes.length + ' field(s)\n' +
                'Scope: ' + scopeText + '\n\n' +
                'Click OK to proceed.'
            );
            
            if (!confirmed) {
                event.preventDefault();
                confirmBox.classList.remove('show');
                return false;
            }
            
            return true;
        }
        
        // Initialize
        updateScopeInfo();
    </script>
</body>
</html>
