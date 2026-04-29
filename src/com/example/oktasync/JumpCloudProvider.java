package com.example.oktasync;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

/**
 * JumpCloud implementation of IdentityProvider interface
 * Handles all JumpCloud-specific API calls including bi-directional user updates
 * 
 * @version 2.3 - Added UserUpdateCapable implementation
 */
public class JumpCloudProvider implements IdentityProvider, UserUpdateCapable {
    
    private String apiKey;
    private static final int TIMEOUT = 30000; // 30 seconds
    private static final String BASE_URL = "https://console.jumpcloud.com/api";
    
    /**
     * Constructor with credentials
     */
    public JumpCloudProvider(String apiKey, String orgId) {
        this.apiKey = apiKey;
        // orgId not stored - not needed for basic API calls
    }
    
    @Override
    public String getProviderName() {
        return "JumpCloud";
    }
    
    @Override
    public String fetchUsers() {
        HttpURLConnection conn = null;
        BufferedReader in = null;
        
        try {
            // JumpCloud v1 API returns paginated results
            String urlString = BASE_URL + "/systemusers?limit=100";
            URL url = new URL(urlString);
            
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("x-api-key", apiKey);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            
            int responseCode = conn.getResponseCode();
            if (responseCode == 200) {
                in = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)
                );
                StringBuilder response = new StringBuilder();
                String line;
                
                while ((line = in.readLine()) != null) {
                    response.append(line);
                }
                
                String jsonResponse = response.toString();
                System.out.println("[INFO] [JumpCloud] Fetched users successfully");
                
                // JumpCloud v1 API returns array directly (not wrapped in results)
                return jsonResponse;
                
            } else {
                System.err.println("[ERROR] [JumpCloud] API error: " + responseCode);
                logErrorResponse(conn);
                return null;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [JumpCloud] Error fetching users: " + e.getMessage());
            e.printStackTrace();
            return null;
        } finally {
            closeResources(in, conn);
        }
    }
    
    @Override
    public String fetchUserById(String userId) {
        HttpURLConnection conn = null;
        BufferedReader in = null;
        
        try {
            String urlString = BASE_URL + "/systemusers/" + userId;
            URL url = new URL(urlString);
            
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("x-api-key", apiKey);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            
            int responseCode = conn.getResponseCode();
            if (responseCode == 200) {
                in = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)
                );
                StringBuilder response = new StringBuilder();
                String line;
                
                while ((line = in.readLine()) != null) {
                    response.append(line);
                }
                
                System.out.println("[INFO] [JumpCloud] Fetched user " + userId + " successfully");
                return response.toString();
                
            } else if (responseCode == 404) {
                System.out.println("[WARN] [JumpCloud] User " + userId + " not found (may have been deleted)");
                return null;
            } else {
                System.err.println("[ERROR] [JumpCloud] API error fetching user " + userId + ": " + responseCode);
                logErrorResponse(conn);
                return null;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [JumpCloud] Error fetching user " + userId + ": " + e.getMessage());
            return null;
        } finally {
            closeResources(in, conn);
        }
    }
    
    @Override
    public String fetchEvents(String since) {
        HttpURLConnection conn = null;
        BufferedReader in = null;
        
        try {
            // JumpCloud Directory Insights API v1 requires POST
            String urlString = "https://api.jumpcloud.com/insights/directory/v1/events";
            URL url = new URL(urlString);
            
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("x-api-key", apiKey);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            
            // Determine start_time: use provided timestamp or default to 24 hours ago
            String startTime;
            if (since != null && !since.isEmpty()) {
                startTime = since;
            } else {
                // Default to 24 hours ago in ISO 8601 format
                java.time.Instant yesterday = java.time.Instant.now().minus(24, java.time.temporal.ChronoUnit.HOURS);
                startTime = yesterday.toString();
            }
            
            // Build request body with search criteria - filter for user-specific events only
            StringBuilder requestBody = new StringBuilder();
            requestBody.append("{");
            requestBody.append("\"service\":[\"directory\"],");  // Only directory service for user events
            requestBody.append("\"start_time\":\"").append(startTime).append("\",");
            requestBody.append("\"sort\":\"DESC\",");
            requestBody.append("\"limit\":100,");
            // Filter query: only user-related events (user_*, sso_*, or resourceType=user)
            requestBody.append("\"q\":\"eventType:(user_* OR sso_*) OR resourceType:user\"");
            requestBody.append("}");
            
            // Write request body
            byte[] postData = requestBody.toString().getBytes(StandardCharsets.UTF_8);
            conn.getOutputStream().write(postData);
            
            int responseCode = conn.getResponseCode();
            if (responseCode == 200) {
                in = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)
                );
                StringBuilder response = new StringBuilder();
                String line;
                
                while ((line = in.readLine()) != null) {
                    response.append(line);
                }
                
                System.out.println("[INFO] [JumpCloud] Fetched events successfully");
                return response.toString();
                
            } else {
                System.err.println("[ERROR] [JumpCloud] API error: " + responseCode);
                logErrorResponse(conn);
                return null;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [JumpCloud] Error fetching events: " + e.getMessage());
            e.printStackTrace();
            return null;
        } finally {
            closeResources(in, conn);
        }
    }
    
    @Override
    public boolean validateConfiguration() {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            System.err.println("[ERROR] [JumpCloud] API key is not configured");
            return false;
        }
        
        return true;
    }
    
    @Override
    public String[] getRequiredConfigKeys() {
        return new String[]{"api_key"};
    }
    
    /**
     * Log error response from API
     */
    private void logErrorResponse(HttpURLConnection conn) {
        try {
            BufferedReader errorReader = new BufferedReader(
                new InputStreamReader(conn.getErrorStream(), StandardCharsets.UTF_8)
            );
            StringBuilder errorResponse = new StringBuilder();
            String errorLine;
            while ((errorLine = errorReader.readLine()) != null) {
                errorResponse.append(errorLine);
            }
            System.err.println("[ERROR] [JumpCloud] Error details: " + errorResponse.toString());
            errorReader.close();
        } catch (Exception e) {
            // Ignore error reading error stream
        }
    }
    
    /**
     * Close resources safely
     */
    private void closeResources(BufferedReader in, HttpURLConnection conn) {
        try {
            if (in != null) in.close();
            if (conn != null) conn.disconnect();
        } catch (Exception e) {
            // Ignore cleanup errors
        }
    }
    
    // ========================================================================
    // UserUpdateCapable Interface Implementation
    // ========================================================================
    
    /**
     * Update a user in JumpCloud using the System Users API
     * 
     * JumpCloud API: PUT /api/systemusers/{userId}
     * Documentation: https://docs.jumpcloud.com/api/1.0/index.html#operation/systemusers_put
     * 
     * Internal Working:
     * 1. Build JSON payload with user updates
     * 2. Send PUT request to JumpCloud API
     * 3. Parse response and verify changes
     * 4. Return UpdateResult with success/failure details
     * 
     * @param providerUserId JumpCloud user ID (e.g., "507f1f77bcf86cd799439011")
     * @param updates Map of fields to update (firstname, lastname, email, etc.)
     * @param applicationId Application ID for logging
     * @return UpdateResult indicating success or failure
     */
    @Override
    public UpdateResult updateUser(String providerUserId, Map<String, String> updates, int applicationId) throws Exception {
        HttpURLConnection conn = null;
        BufferedReader in = null;
        
        try {
            System.out.println("[JUMPCLOUD-UPDATE] Starting update for user: " + providerUserId);
            
            // Step 1: Build URL for JumpCloud System Users API
            String urlString = BASE_URL + "/systemusers/" + providerUserId;
            URL url = new URL(urlString);
            
            // Step 2: Build JSON payload with updates
            JSONObject payload = new JSONObject();
            
            // Map our generic field names to JumpCloud's field names
            if (updates.containsKey("first_name")) {
                payload.put("firstname", updates.get("first_name"));
            }
            if (updates.containsKey("last_name")) {
                payload.put("lastname", updates.get("last_name"));
            }
            if (updates.containsKey("email")) {
                payload.put("email", updates.get("email"));
            }
            if (updates.containsKey("display_name")) {
                payload.put("displayname", updates.get("display_name"));
            }
            if (updates.containsKey("username")) {
                payload.put("username", updates.get("username"));
            }
            
            System.out.println("[JUMPCLOUD-UPDATE] Payload: " + payload.toString());
            
            // Step 3: Configure HTTP connection for PUT request
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("PUT");
            conn.setRequestProperty("x-api-key", apiKey);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            conn.setDoOutput(true);
            
            // Step 4: Send request body
            try (OutputStream os = conn.getOutputStream()) {
                byte[] input = payload.toString().getBytes(StandardCharsets.UTF_8);
                os.write(input, 0, input.length);
            }
            
            // Step 5: Read response
            int responseCode = conn.getResponseCode();
            
            if (responseCode == 200) {
                // Success - parse response
                in = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)
                );
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = in.readLine()) != null) {
                    response.append(line);
                }
                
                System.out.println("[JUMPCLOUD-UPDATE] Success: " + response.toString());
                
                UpdateResult result = new UpdateResult(
                    true, 
                    "User updated successfully in JumpCloud",
                    providerUserId,
                    updates
                );
                return result;
                
            } else {
                // Failure - read error details
                BufferedReader errorReader = new BufferedReader(
                    new InputStreamReader(conn.getErrorStream(), StandardCharsets.UTF_8)
                );
                StringBuilder errorResponse = new StringBuilder();
                String errorLine;
                while ((errorLine = errorReader.readLine()) != null) {
                    errorResponse.append(errorLine);
                }
                errorReader.close();
                
                String errorMsg = "JumpCloud API error (HTTP " + responseCode + "): " + errorResponse.toString();
                System.err.println("[ERROR] [JUMPCLOUD-UPDATE] " + errorMsg);
                
                UpdateResult result = new UpdateResult(false, errorMsg);
                result.setErrorCode(String.valueOf(responseCode));
                return result;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [JUMPCLOUD-UPDATE] Exception: " + e.getMessage());
            e.printStackTrace();
            
            UpdateResult result = new UpdateResult(false, "Exception during update: " + e.getMessage());
            result.setException(e);
            throw e;
            
        } finally {
            closeResources(in, conn);
        }
    }
    
    /**
     * Validate if proposed update is allowed for JumpCloud
     * 
     * Validation Rules:
     * - Email must be valid format
     * - Username must be alphanumeric
     * - First/Last name cannot be empty
     * 
     * @param providerUserId JumpCloud user ID
     * @param updates Proposed changes
     * @return ValidationResult with errors if any
     */
    @Override
    public ValidationResult validateUpdate(String providerUserId, Map<String, String> updates) {
        List<String> errors = new ArrayList<>();
        
        // Validate email format
        if (updates.containsKey("email")) {
            String email = updates.get("email");
            if (email == null || email.trim().isEmpty()) {
                errors.add("Email cannot be empty");
            } else if (!email.matches("^[A-Za-z0-9+_.-]+@(.+)$")) {
                errors.add("Invalid email format");
            }
        }
        
        // Validate username
        if (updates.containsKey("username")) {
            String username = updates.get("username");
            if (username == null || username.trim().isEmpty()) {
                errors.add("Username cannot be empty");
            } else if (!username.matches("^[a-zA-Z0-9._-]+$")) {
                errors.add("Username can only contain letters, numbers, dots, underscores, and hyphens");
            }
        }
        
        // Validate first name
        if (updates.containsKey("first_name")) {
            String firstName = updates.get("first_name");
            if (firstName == null || firstName.trim().isEmpty()) {
                errors.add("First name cannot be empty");
            }
        }
        
        // Validate last name
        if (updates.containsKey("last_name")) {
            String lastName = updates.get("last_name");
            if (lastName == null || lastName.trim().isEmpty()) {
                errors.add("Last name cannot be empty");
            }
        }
        
        return new ValidationResult(errors.isEmpty(), errors);
    }
    
    /**
     * Get list of fields that can be updated in JumpCloud
     * 
     * JumpCloud supports updating:
     * - firstname, lastname, email (core fields)
     * - username, displayname (extended)
     * 
     * @return List of updatable field names
     */
    @Override
    public List<String> getUpdatableFields() {
        return Arrays.asList(
            "first_name",
            "last_name",
            "email",
            "username",
            "display_name"
        );
    }
    
    /**
     * Verify that update was applied successfully
     * 
     * Makes a GET request to fetch user and compare values
     * 
     * @param providerUserId JumpCloud user ID
     * @param expectedValues Expected field values
     * @return true if all values match
     */
    @Override
    public boolean verifyUpdate(String providerUserId, Map<String, String> expectedValues) throws Exception {
        // Fetch current user data
        String userData = fetchUserById(providerUserId);
        if (userData == null) {
            return false;
        }
        
        // Parse JSON and compare values
        JSONObject user = new JSONObject(userData);
        
        for (Map.Entry<String, String> entry : expectedValues.entrySet()) {
            String fieldName = entry.getKey();
            String expectedValue = entry.getValue();
            
            String jcFieldName = mapToJumpCloudField(fieldName);
            String actualValue = user.optString(jcFieldName);
            
            if (!expectedValue.equals(actualValue)) {
                System.err.println("[VERIFY] Mismatch for " + fieldName + ": expected=" + expectedValue + ", actual=" + actualValue);
                return false;
            }
        }
        
        return true;
    }
    
    /**
     * Check if JumpCloud API is accessible
     * 
     * Makes a lightweight API call to /api/systemusers?limit=1
     * 
     * @return true if API responds successfully
     */
    @Override
    public boolean isHealthy() {
        HttpURLConnection conn = null;
        try {
            String urlString = BASE_URL + "/systemusers?limit=1";
            URL url = new URL(urlString);
            
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("x-api-key", apiKey);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            
            int responseCode = conn.getResponseCode();
            return responseCode == 200;
            
        } catch (Exception e) {
            System.err.println("[ERROR] [JUMPCLOUD] Health check failed: " + e.getMessage());
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
    
    /**
     * Helper: Map our generic field names to JumpCloud's field names
     */
    private String mapToJumpCloudField(String genericField) {
        switch (genericField) {
            case "first_name": return "firstname";
            case "last_name": return "lastname";
            case "email": return "email";
            case "username": return "username";
            case "display_name": return "displayname";
            default: return genericField;
        }
    }
}
