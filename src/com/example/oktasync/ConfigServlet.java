package com.example.oktasync;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;
import java.util.Map;

/*
  Servlet to configure Okta credentials and polling settings
  URL: /config
 */
@WebServlet("/config")
public class ConfigServlet extends HttpServlet {
    private static final String DEFAULT_OKTA_APP_NAME = "okta_primary";
    private static final String DEFAULT_JUMPCLOUD_APP_NAME = "jumpcloud_main";
    
    
    //Handle GET request - show configuration form

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        response.setContentType("text/html; charset=UTF-8");
        PrintWriter out = response.getWriter();
        
        DatabaseConnection db = DatabaseConnection.getInstance();
        ApplicationManager manager = new ApplicationManager();
        
        // Get provider type from request, default to okta
        String selectedProvider = request.getParameter("provider");
        if (selectedProvider == null || selectedProvider.trim().isEmpty()) {
            selectedProvider = "okta";
        }
        
        // Load application based on selected provider
        ApplicationManager.Application selectedApp = null;
        if ("okta".equals(selectedProvider)) {
            selectedApp = selectOktaApplication(manager);
        } else if ("jumpcloud".equals(selectedProvider)) {
            selectedApp = selectJumpCloudApplication(manager);
        }

    String domain = "";
    boolean tokenConfigured = false;

        // Per-row config listing (masked) to show existing rows and let admin pick create/edit
    List<Map<String, String>> configRows = null;
    // Edit mode fields
    String editRowIdParam = request.getParameter("edit_row_id");
    boolean isEditing = false;
    String editRowId = null;
    String pollingInterval = "60"; // Default 60 seconds
    
    if (selectedApp != null) {
        // Load per-app polling config
        try {
            AppPollingConfig pollingConfig = DatabaseConnection.getAppPollingConfig(selectedApp.id);
            if (pollingConfig != null) {
                pollingInterval = String.valueOf(pollingConfig.getPollIntervalSeconds());
            }
        } catch (Exception e) {
            System.err.println("[WARN] Could not load polling config for app " + selectedApp.id + ": " + e.getMessage());
        }
        
        Map<String, DatabaseConnection.ConfigEntry> configs = db.getApplicationConfigEntries(selectedApp.id);
        // Load per-row masked configs for display
        try {
            configRows = selectedApp.configRows; // already masked in ApplicationManager
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to load configRows: " + e.getMessage());
            e.printStackTrace();
            configRows = null;
        }

        // If an edit_row_id was provided, note we're in edit mode
        // (We don't pre-fill sensitive fields for security - user must re-enter)
        if (editRowIdParam != null && !editRowIdParam.trim().isEmpty()) {
            try {
                int rid = Integer.parseInt(editRowIdParam);
                isEditing = true;
                editRowId = String.valueOf(rid);
                // Note: Form fields will remain empty for security - user must re-enter credentials
            } catch (Exception ignore) {}
        }
        
        if ("okta".equals(selectedProvider)) {
            domain = firstNonEmptyConfig(configs, "okta_domain", "domain");
            String existingToken = firstNonEmptyConfig(configs, "okta_token", "api_token");
            tokenConfigured = existingToken != null && !existingToken.trim().isEmpty();
        } else if ("jumpcloud".equals(selectedProvider)) {
            String existingToken = firstNonEmptyConfig(configs, "api_key");
            tokenConfigured = existingToken != null && !existingToken.trim().isEmpty();
        }
        
        if (domain == null) {
            domain = "";
        }
    }
        
        String activeAppSummary = (selectedApp != null)
            ? selectedApp.displayName + " (" + selectedApp.providerType + ")"
            : "No " + selectedProvider + " application configured yet";
        
        // Build HTML page
        out.println("<!DOCTYPE html>");
        out.println("<html>");
        out.println("<head>");
        out.println("<meta charset='UTF-8'>");
        out.println("<title>Configuration - OktaSync</title>");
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
        out.println("    <a href='/oktasync/config' class='active'>Config</a>");
        out.println("    <a href='/oktasync/manual-sync'>Manual Sync</a>");
        out.println("  </div>");
        out.println("</div>");
    
        out.println("<div class='container'>");
        
        out.println("<div class='section'>");
        out.println("<h2 class='section-title'>Configuration</h2>");
        out.println("<p><strong>Active Application:</strong> " + escapeHtml(activeAppSummary) + "</p>");
        
        // Show success/error message if present
        String message = request.getParameter("message");
        if ("success".equals(message)) {
            out.println("<div class='success-box'>[SUCCESS] Configuration saved successfully!</div>");
        } else if ("error".equals(message)) {
            out.println("<div class='error-msg'>[ERROR] Error saving configuration</div>");
        }
        
    // Configuration form
    out.println("<form method='POST' action='/oktasync/config'>");
        
        // Provider selection
        out.println("<div class='form-group'>");
        out.println("<label>Select Provider:</label>");
        out.println("<div style='margin-top: 10px;'>");
        out.println("<label style='display: inline-block; margin-right: 20px; font-weight: normal;'>");
        out.println("<input type='radio' name='provider' value='okta' " + ("okta".equals(selectedProvider) ? "checked" : "") + " onchange='this.form.submit()'> Okta");
        out.println("</label>");
        out.println("<label style='display: inline-block; font-weight: normal;'>");
        out.println("<input type='radio' name='provider' value='jumpcloud' " + ("jumpcloud".equals(selectedProvider) ? "checked" : "") + " onchange='this.form.submit()'> JumpCloud");
        out.println("</label>");
        out.println("</div>");
        out.println("</div>");
        out.println("<input type='hidden' name='selected_provider' value='" + selectedProvider + "'>");
        if (isEditing && editRowId != null) {
            out.println("<input type='hidden' name='edit_row_id' value='" + escapeHtml(editRowId) + "'>");
            out.println("<div class='help-text'>You are editing configuration row id: " + escapeHtml(editRowId) + ". Saving will update this row.</div>");
        }
        
        // Provider-specific fields
        if ("okta".equals(selectedProvider)) {
            out.println("<div class='form-group'>");
            out.println("<label>Okta Domain:</label>");
            out.println("<input type='text' name='okta_domain' value='" + escapeHtml(domain) + "' placeholder='dev-12345.okta.com' required>");
            out.println("<div class='help-text'>Example: dev-12345.okta.com (without https://)</div>");
            out.println("</div>");
            
            out.println("<div class='form-group'>");
            out.println("<label>API Token:</label>");
            out.println("<input type='password' name='api_token' value='' placeholder='Enter a new token to update'>");
            if (tokenConfigured) {
                out.println("<div class='help-text'>Token already stored. Leave blank to keep existing token.</div>");
            } else {
                out.println("<div class='help-text'>Get from Okta Admin Console > Security > API > Tokens</div>");
            }
            out.println("</div>");
        } else if ("jumpcloud".equals(selectedProvider)) {
            out.println("<div class='form-group'>");
            out.println("<label>JumpCloud API Key:</label>");
            out.println("<input type='password' name='api_key' value='' placeholder='Enter your JumpCloud API key'>");
            if (tokenConfigured) {
                out.println("<div class='help-text'>API Key already stored. Leave blank to keep existing key.</div>");
            } else {
                out.println("<div class='help-text'>Get from JumpCloud Admin Console > Settings > API Settings</div>");
            }
            out.println("</div>");
        }

        out.println("<div class='form-group'>");
        out.println("<label>Polling Interval (seconds):</label>");
        out.println("<input type='number' name='polling_interval' value='" + pollingInterval + "' min='10' max='3600' required>");
        out.println("<div class='help-text'>How often to sync data (10-3600 seconds, default 60)</div>");
        out.println("</div>");
        
    out.println("<button type='submit' class='btn'>Save Configuration</button>");
        out.println("</form>");
        
        out.println("</div>"); // Close section

        // Show existing per-row configs (if any)
        if (configRows != null && !configRows.isEmpty()) {
            out.println("<div class='section' style='margin-top: 30px;'>");
            out.println("<h3 class='section-title'>Existing Configurations</h3>");
            out.println("<div class='config-list'>");
            int configNumber = 1;
            for (Map<String, String> row : configRows) {
                String rowId = row.get("id");
                out.println("<div class='config-item'>");
                out.println("<div class='config-header'>");
                out.println("<strong class='config-name'>Configuration #" + configNumber++ + "</strong>");
                out.println("<div class='config-actions'>");
                // Edit link - make it more prominent
                String editUrl = "/oktasync/config?provider=" + selectedProvider + "&edit_row_id=" + (rowId == null ? "" : rowId);
                out.println("<a href='" + editUrl + "' class='btn btn-edit'>Edit</a>");
                // Delete form - ensure it's clickable
                out.println("<form method='POST' action='/oktasync/config' style='display:inline-block; margin:0;' onsubmit='return confirm(\"Are you sure you want to delete this configuration?\");'>");
                out.println("<input type='hidden' name='delete_row_id' value='" + (rowId == null ? "" : rowId) + "'>");
                out.println("<input type='hidden' name='provider' value='" + selectedProvider + "'>");
                out.println("<button type='submit' class='btn btn-delete'>Delete</button>");
                out.println("</form>");
                out.println("</div>");
                out.println("</div>");
                out.println("<div class='config-details'>");
                for (Map.Entry<String, String> e : row.entrySet()) {
                    // Hide internal fields (id, config_row_id)
                    String key = e.getKey();
                    if ("id".equals(key) || "config_row_id".equals(key)) continue;
                    out.println("<div class='config-field'><span class='field-label'>" + escapeHtml(key) + ":</span> <span class='field-value'>" + escapeHtml(e.getValue() == null ? "" : e.getValue()) + "</span></div>");
                }
                out.println("</div>");
                out.println("</div>");
            }
            out.println("</div>");
            out.println("<p class='help-text' style='margin-top: 15px;'>If a configuration with the same domain already exists, it will be updated. Otherwise, a new configuration will be created.</p>");
            out.println("</div>");
        }
        
        out.println("</div>");
        
        out.println("</body>");
        out.println("</html>");
    }
    
    /**
     * Handle POST request - save configuration
     */
    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        try {
            // Check if this is just a provider switch (form submission on radio button change)
            String selectedProvider = request.getParameter("selected_provider");
            String provider = request.getParameter("provider");
            String deleteRowIdParam = request.getParameter("delete_row_id");
            
            // Use provider if selectedProvider is null (delete form doesn't have selected_provider)
            if (selectedProvider == null && provider != null) {
                selectedProvider = provider;
            }
            
            // Handle delete action FIRST (before provider switch check)
            if (deleteRowIdParam != null && !deleteRowIdParam.trim().isEmpty()) {
                try {
                    int configNumber = Integer.parseInt(deleteRowIdParam);
                    
                    // Get application ID based on provider
                    ApplicationManager manager = new ApplicationManager();
                    ApplicationManager.Application app = null;
                    if ("okta".equals(selectedProvider)) {
                        app = selectOktaApplication(manager);
                    } else if ("jumpcloud".equals(selectedProvider)) {
                        app = selectJumpCloudApplication(manager);
                    }
                    
                    if (app == null) {
                        System.err.println("[ERROR] No application found for provider: " + selectedProvider);
                        response.sendRedirect("/oktasync/config?message=error&provider=" + (provider != null ? provider : ""));
                        return;
                    }
                    
                    // Delete all rows with this config number
                    boolean deleted = DatabaseConnection.getInstance().deleteApplicationConfigByNumber(app.id, configNumber);
                    DatabaseConnection.getInstance().clearAppCache();
                    response.sendRedirect("/oktasync/config?message=" + (deleted ? "success" : "error") + "&provider=" + (provider != null ? provider : ""));
                    return;
                } catch (Exception e) {
                    System.err.println("[ERROR] Failed to delete config row: " + e.getMessage());
                    e.printStackTrace();
                    response.sendRedirect("/oktasync/config?message=error&provider=" + (provider != null ? provider : ""));
                    return;
                }
            }
            
            // If only provider radio was changed, redirect to reload form
            if (provider != null && !provider.equals(selectedProvider)) {
                response.sendRedirect("/oktasync/config?provider=" + provider);
                return;
            }

            // Get form data
            String oktaDomain = request.getParameter("okta_domain");
            String apiToken = request.getParameter("api_token");
            String apiKey = request.getParameter("api_key");
            String pollingInterval = request.getParameter("polling_interval");
            String createNew = request.getParameter("create_new");
            boolean createNewRow = "true".equalsIgnoreCase(createNew) || "on".equalsIgnoreCase(createNew);
            String editRowIdParamPost = request.getParameter("edit_row_id");
            
            // Validate polling interval
            int intervalValue;
            try {
                intervalValue = Integer.parseInt(pollingInterval);
            } catch (NumberFormatException e) {
                response.sendRedirect("/oktasync/config?message=error&provider=" + selectedProvider);
                return;
            }
            if (intervalValue < 10 || intervalValue > 3600) {
                response.sendRedirect("/oktasync/config?message=error&provider=" + selectedProvider);
                return;
            }

            DatabaseConnection db = DatabaseConnection.getInstance();
            ApplicationManager manager = new ApplicationManager();
            int appId = -1;
            
            if ("okta".equals(selectedProvider)) {
                // Validate Okta inputs
                if (oktaDomain == null || oktaDomain.trim().isEmpty()) {
                    response.sendRedirect("/oktasync/config?message=error&provider=okta");
                    return;
                }
                
                ApplicationManager.Application oktaApp = ensureOktaApplication(manager);
                if (oktaApp == null) {
                    System.err.println("[ERROR] Unable to create or load Okta application configuration");
                    response.sendRedirect("/oktasync/config?message=error&provider=okta");
                    return;
                }
                appId = oktaApp.id;

                Map<String, DatabaseConnection.ConfigEntry> existingConfigs = db.getApplicationConfigEntries(oktaApp.id);
                boolean tokenAlreadyStored = false;
                String existingToken = firstNonEmptyConfig(existingConfigs, "okta_token", "api_token");
                if (existingToken != null && !existingToken.trim().isEmpty()) {
                    tokenAlreadyStored = true;
                }

                boolean updateToken = apiToken != null && !apiToken.trim().isEmpty();
                if (!updateToken && !tokenAlreadyStored) {
                    System.err.println("[ERROR] API token is required for initial configuration");
                    response.sendRedirect("/oktasync/config?message=error&provider=okta");
                    return;
                }

                // If editing an existing row, update that row by config number
                if (editRowIdParamPost != null && !editRowIdParamPost.trim().isEmpty()) {
                    try {
                        int configNumber = Integer.parseInt(editRowIdParamPost);
                        
                        // Update domain
                        db.upsertConfigByNumber(oktaApp.id, configNumber, "okta_domain", oktaDomain.trim());
                        
                        // Update token if provided
                        if (apiToken != null && !apiToken.trim().isEmpty()) {
                            db.upsertConfigByNumber(oktaApp.id, configNumber, "okta_token", apiToken.trim());
                        }
                        
                        db.clearAppCache();
                        response.sendRedirect("/oktasync/config?message=success&provider=okta");
                        return;
                    } catch (Exception e) {
                        System.err.println("[ERROR] Failed to update config row: " + e.getMessage());
                        e.printStackTrace();
                        response.sendRedirect("/oktasync/config?message=error&provider=okta");
                        return;
                    }
                }

                // Check if this domain already exists in the database
                int existingConfigNumber = db.findConfigNumberByDomain(oktaApp.id, "okta_domain", oktaDomain.trim());
                
                if (existingConfigNumber > 0) {
                    // Domain exists - update the existing configuration
                    System.out.println("[INFO] Domain already exists, updating config number: " + existingConfigNumber);
                    db.upsertConfigByNumber(oktaApp.id, existingConfigNumber, "okta_domain", oktaDomain.trim());
                    if (updateToken) {
                        db.upsertConfigByNumber(oktaApp.id, existingConfigNumber, "okta_token", apiToken.trim());
                    }
                } else {
                    // Domain doesn't exist - create new configuration
                    System.out.println("[INFO] Creating new configuration for domain: " + oktaDomain.trim());
                    db.saveApplicationConfig(oktaApp.id, "okta_domain", oktaDomain.trim(), false);
                    if (updateToken) {
                        db.saveApplicationConfig(oktaApp.id, "okta_token", apiToken.trim(), true);
                    }
                }
                
            } else if ("jumpcloud".equals(selectedProvider)) {
                // Handle JumpCloud configuration
                ApplicationManager.Application jcApp = ensureJumpCloudApplication(manager);
                if (jcApp == null) {
                    System.err.println("[ERROR] Unable to create or load JumpCloud application configuration");
                    response.sendRedirect("/oktasync/config?message=error&provider=jumpcloud");
                    return;
                }
                appId = jcApp.id;

                Map<String, DatabaseConnection.ConfigEntry> existingConfigs = db.getApplicationConfigEntries(jcApp.id);
                boolean keyAlreadyStored = false;
                String existingKey = firstNonEmptyConfig(existingConfigs, "api_key");
                if (existingKey != null && !existingKey.trim().isEmpty()) {
                    keyAlreadyStored = true;
                }

                boolean updateKey = apiKey != null && !apiKey.trim().isEmpty();
                if (!updateKey && !keyAlreadyStored) {
                    System.err.println("[ERROR] API key is required for initial configuration");
                    response.sendRedirect("/oktasync/config?message=error&provider=jumpcloud");
                    return;
                }

                if (editRowIdParamPost != null && !editRowIdParamPost.trim().isEmpty()) {
                    try {
                        int editId = Integer.parseInt(editRowIdParamPost);
                        java.util.Map<String,String> values = new java.util.HashMap<>();
                        if (apiKey != null && !apiKey.trim().isEmpty()) {
                            values.put("api_key", apiKey.trim());
                        }
                        boolean ok = db.updateApplicationConfigRow(editId, values);
                        db.clearAppCache();
                        response.sendRedirect("/oktasync/config?message=" + (ok ? "success" : "error") + "&provider=jumpcloud");
                        return;
                    } catch (Exception e) {
                        System.err.println("[ERROR] Failed to update config row: " + e.getMessage());
                        response.sendRedirect("/oktasync/config?message=error&provider=jumpcloud");
                        return;
                    }
                }

                if (createNewRow) {
                    java.util.Map<String,String> values = new java.util.HashMap<>();
                    if (apiKey != null && !apiKey.trim().isEmpty()) {
                        values.put("api_key", apiKey.trim());
                    }
                    int newRow = db.createApplicationConfigRow(jcApp.id, values);
                    if (newRow <= 0) {
                        response.sendRedirect("/oktasync/config?message=error&provider=jumpcloud");
                        return;
                    }
                } else {
                    if (updateKey) {
                        db.saveApplicationConfig(jcApp.id, "api_key", apiKey.trim(), true);
                    }
                }
            }
            
            // Save per-app polling configuration
            if (appId > 0) {
                try {
                    // Ensure polling config exists (create if missing with default values)
                    AppPollingConfig existingConfig = DatabaseConnection.getAppPollingConfig(appId);
                    if (existingConfig == null) {
                        System.out.println("[INFO] Creating initial polling config for app " + appId);
                        DatabaseConnection.saveAppPollingConfig(appId, true, intervalValue, 500);
                    } else {
                        // Update existing config
                        DatabaseConnection.saveAppPollingConfig(appId, true, intervalValue, 500);
                    }
                    System.out.println("[INFO] Updated polling config for app " + appId + ": " + intervalValue + " seconds");
                    
                    // Restart polling for this app with new interval
                    PerAppPollingManager pollingMgr = PerAppPollingManager.getInstance();
                    pollingMgr.stopPollingForApp(appId);
                    Thread.sleep(500); // Brief pause
                    pollingMgr.startPollingForApp(appId);
                    System.out.println("[INFO] Restarted polling for app " + appId);
                } catch (Exception e) {
                    System.err.println("[ERROR] Failed to update polling config: " + e.getMessage());
                    e.printStackTrace();
                }
            }
            
            db.clearAppCache();
            
            // Redirect back with success message
            response.sendRedirect("/oktasync/config?message=success&provider=" + selectedProvider);
            
        } catch (Exception e) {
            System.err.println("[ERROR] Error saving config: " + e.getMessage());
            e.printStackTrace();
            response.sendRedirect("/oktasync/config?message=error");
        }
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

    private ApplicationManager.Application selectOktaApplication(ApplicationManager manager) {
        ApplicationManager.Application named = manager.getApplicationByName(DEFAULT_OKTA_APP_NAME);
        if (named != null && "okta".equalsIgnoreCase(named.providerType)) {
            return named;
        }
        List<ApplicationManager.Application> all = manager.getAllApplications();
        for (ApplicationManager.Application app : all) {
            if ("okta".equalsIgnoreCase(app.providerType)) {
                return app;
            }
        }
        return null;
    }

    private ApplicationManager.Application ensureOktaApplication(ApplicationManager manager) {
        ApplicationManager.Application app = selectOktaApplication(manager);
        if (app != null) {
            if (!app.isActive) {
                manager.setApplicationActive(app.id, true);
            }
            return manager.getApplicationById(app.id);
        }

        int newId = manager.addApplication(DEFAULT_OKTA_APP_NAME, "okta", "Okta Primary", "Primary Okta application");
        if (newId <= 0) {
            return null;
        }
        manager.setApplicationActive(newId, true);
        return manager.getApplicationById(newId);
    }

    private ApplicationManager.Application selectJumpCloudApplication(ApplicationManager manager) {
        ApplicationManager.Application named = manager.getApplicationByName(DEFAULT_JUMPCLOUD_APP_NAME);
        if (named != null && "jumpcloud".equalsIgnoreCase(named.providerType)) {
            return named;
        }
        List<ApplicationManager.Application> all = manager.getAllApplications();
        for (ApplicationManager.Application app : all) {
            if ("jumpcloud".equalsIgnoreCase(app.providerType)) {
                return app;
            }
        }
        return null;
    }

    private ApplicationManager.Application ensureJumpCloudApplication(ApplicationManager manager) {
        ApplicationManager.Application app = selectJumpCloudApplication(manager);
        if (app != null) {
            if (!app.isActive) {
                manager.setApplicationActive(app.id, true);
            }
            return manager.getApplicationById(app.id);
        }

        int newId = manager.addApplication(DEFAULT_JUMPCLOUD_APP_NAME, "jumpcloud", "JumpCloud Directory", "Primary JumpCloud tenant");
        if (newId <= 0) {
            return null;
        }
        manager.setApplicationActive(newId, true);
        return manager.getApplicationById(newId);
    }

    private String firstNonEmptyConfig(Map<String, DatabaseConnection.ConfigEntry> configs, String... keys) {
        if (configs == null || configs.isEmpty() || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key == null) {
                continue;
            }
            DatabaseConnection.ConfigEntry entry = configs.get(key);
            if (entry != null && entry.getValue() != null && !entry.getValue().trim().isEmpty()) {
                return entry.getValue();
            }
        }
        return null;
    }
}