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
 * Okta implementation of IdentityProvider interface
 * Handles all Okta-specific API calls including bi-directional user updates
 * 
 * @version 2.3 - Added UserUpdateCapable implementation
 */
public class OktaProvider implements IdentityProvider, UserUpdateCapable {
    
    private String oktaDomain;
    private String apiToken;
    private static final int TIMEOUT = 30000; // 30 seconds
    
    /**
     * Constructor with credentials
     */
    public OktaProvider(String oktaDomain, String apiToken) {
        this.oktaDomain = oktaDomain;
        this.apiToken = apiToken;
    }
    
    @Override
    public String getProviderName() {
        return "Okta";
    }
    
    @Override
    public String fetchUsers() {
        HttpURLConnection conn = null;
        BufferedReader in = null;
        
        try {
            String urlString = "https://" + oktaDomain + "/api/v1/users";
            URL url = new URL(urlString);
            
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "SSWS " + apiToken);
            conn.setRequestProperty("Accept", "application/json");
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
                
                System.out.println("[INFO] [Okta] Fetched users successfully");
                return response.toString();
                
            } else {
                System.err.println("[ERROR] [Okta] API error: " + responseCode);
                logErrorResponse(conn);
                return null;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [Okta] Error fetching users: " + e.getMessage());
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
            String urlString = "https://" + oktaDomain + "/api/v1/users/" + userId;
            URL url = new URL(urlString);
            
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "SSWS " + apiToken);
            conn.setRequestProperty("Accept", "application/json");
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
                
                System.out.println("[INFO] [Okta] Fetched user " + userId + " successfully");
                return response.toString();
                
            } else if (responseCode == 404) {
                System.out.println("[WARN] [Okta] User " + userId + " not found (may have been deleted)");
                return null;
            } else {
                System.err.println("[ERROR] [Okta] API error fetching user " + userId + ": " + responseCode);
                logErrorResponse(conn);
                return null;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [Okta] Error fetching user " + userId + ": " + e.getMessage());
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
            // Okta System Log API with filter for user-specific events
            // Filter format: filter=eventType sw "user."
            String urlString = "https://" + oktaDomain + "/api/v1/logs?limit=100";
            
            // Add filter for user-specific events (eventType starts with "user.")
            urlString += "&filter=" + java.net.URLEncoder.encode("eventType sw \"user.\"", "UTF-8");
            
            if (since != null && !since.isEmpty()) {
                urlString += "&since=" + since;
            }
            
            URL url = new URL(urlString);
            
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "SSWS " + apiToken);
            conn.setRequestProperty("Accept", "application/json");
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
                
                System.out.println("[INFO] [Okta] Fetched events successfully");
                return response.toString();
                
            } else {
                System.err.println("[ERROR] [Okta] API error: " + responseCode);
                logErrorResponse(conn);
                return null;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [Okta] Error fetching events: " + e.getMessage());
            e.printStackTrace();
            return null;
        } finally {
            closeResources(in, conn);
        }
    }
    
    @Override
    public boolean validateConfiguration() {
        if (oktaDomain == null || oktaDomain.trim().isEmpty()) {
            System.err.println("[ERROR] [Okta] Domain is not configured");
            return false;
        }
        
        if (apiToken == null || apiToken.trim().isEmpty()) {
            System.err.println("[ERROR] [Okta] API token is not configured");
            return false;
        }
        
        // Could optionally make a test API call here
        return true;
    }
    
    @Override
    public String[] getRequiredConfigKeys() {
        return new String[]{"okta_domain", "okta_token"};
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
            System.err.println("[ERROR] [Okta] Error details: " + errorResponse.toString());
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
     * Update a user in Okta using the Users API
     * 
     * Okta API: PUT /api/v1/users/{userId}
     * Documentation: https://developer.okta.com/docs/reference/api/users/#update-user
     * 
     * Internal Working:
     * 1. Build JSON payload with profile updates
     * 2. Send PUT request to Okta API
     * 3. Parse response and verify changes
     * 4. Return UpdateResult with success/failure details
     * 
     * @param providerUserId Okta user ID (e.g., "00u1a2b3c4d5e6f7g8h9")
     * @param updates Map of fields to update (firstName, lastName, email, etc.)
     * @param applicationId Application ID for logging
     * @return UpdateResult indicating success or failure
     */
    @Override
    public UpdateResult updateUser(String providerUserId, Map<String, String> updates, int applicationId) throws Exception {
        HttpURLConnection conn = null;
        BufferedReader in = null;
        
        try {
            System.out.println("[OKTA-UPDATE] Starting update for user: " + providerUserId);
            
            // Step 1: Build URL for Okta Users API
            String urlString = "https://" + oktaDomain + "/api/v1/users/" + providerUserId;
            URL url = new URL(urlString);
            
            // Step 2: Build JSON payload with profile updates
            JSONObject payload = new JSONObject();
            JSONObject profile = new JSONObject();
            
            // Map our generic field names to Okta's field names
            if (updates.containsKey("first_name")) {
                profile.put("firstName", updates.get("first_name"));
            }
            if (updates.containsKey("last_name")) {
                profile.put("lastName", updates.get("last_name"));
            }
            if (updates.containsKey("email")) {
                profile.put("email", updates.get("email"));
                profile.put("login", updates.get("email")); // Okta uses email as login
            }
            if (updates.containsKey("display_name")) {
                profile.put("displayName", updates.get("display_name"));
            }
            
            payload.put("profile", profile);
            
            System.out.println("[OKTA-UPDATE] Payload: " + payload.toString());
            
            // Step 3: Configure HTTP connection for PUT request
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("PUT");
            conn.setRequestProperty("Authorization", "SSWS " + apiToken);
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
                
                System.out.println("[OKTA-UPDATE] Success: " + response.toString());
                
                UpdateResult result = new UpdateResult(
                    true, 
                    "User updated successfully in Okta",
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
                
                String errorMsg = "Okta API error (HTTP " + responseCode + "): " + errorResponse.toString();
                System.err.println("[ERROR] [OKTA-UPDATE] " + errorMsg);
                
                UpdateResult result = new UpdateResult(false, errorMsg);
                result.setErrorCode(String.valueOf(responseCode));
                
                // 404 indicates user not found - likely stale provider_account reference
                // Don't retry these as they won't succeed without fixing the data
                if (responseCode == 404) {
                    System.err.println("[WARN] [OKTA-UPDATE] User not found in Okta - provider_account may be stale: " + providerUserId);
                    System.err.println("[WARN] [OKTA-UPDATE] Consider cleaning up provider_account record or re-syncing from Okta");
                }
                
                return result;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] [OKTA-UPDATE] Exception: " + e.getMessage());
            e.printStackTrace();
            
            UpdateResult result = new UpdateResult(false, "Exception during update: " + e.getMessage());
            result.setException(e);
            throw e;
            
        } finally {
            closeResources(in, conn);
        }
    }
    
    /**
     * Validate if proposed update is allowed for Okta
     * 
     * Validation Rules:
     * - Email must be valid format
     * - First/Last name cannot be empty
     * - Status must be valid Okta status
     * 
     * @param providerUserId Okta user ID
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
        
        // Validate status
        if (updates.containsKey("status")) {
            String status = updates.get("status");
            List<String> validStatuses = Arrays.asList("ACTIVE", "SUSPENDED", "DEPROVISIONED", "STAGED");
            if (!validStatuses.contains(status.toUpperCase())) {
                errors.add("Invalid status. Must be one of: " + String.join(", ", validStatuses));
            }
        }
        
        return new ValidationResult(errors.isEmpty(), errors);
    }
    
    /**
     * Get list of fields that can be updated in Okta
     * 
     * Okta supports updating most profile fields:
     * - firstName, lastName, email (core fields)
     * - displayName, mobilePhone, etc. (extended)
     * 
     * @return List of updatable field names
     */
    @Override
    public List<String> getUpdatableFields() {
        return Arrays.asList(
            "first_name",
            "last_name", 
            "email",
            "display_name",
            "status"
        );
    }
    
    /**
     * Verify that update was applied successfully
     * 
     * Makes a GET request to fetch user and compare values
     * 
     * @param providerUserId Okta user ID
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
        JSONObject profile = user.getJSONObject("profile");
        
        for (Map.Entry<String, String> entry : expectedValues.entrySet()) {
            String fieldName = entry.getKey();
            String expectedValue = entry.getValue();
            
            String oktaFieldName = mapToOktaField(fieldName);
            String actualValue = profile.optString(oktaFieldName);
            
            if (!expectedValue.equals(actualValue)) {
                System.err.println("[VERIFY] Mismatch for " + fieldName + ": expected=" + expectedValue + ", actual=" + actualValue);
                return false;
            }
        }
        
        return true;
    }
    
    /**
     * Check if Okta API is accessible
     * 
     * Makes a lightweight API call to /api/v1/users?limit=1
     * 
     * @return true if API responds successfully
     */
    @Override
    public boolean isHealthy() {
        HttpURLConnection conn = null;
        try {
            String urlString = "https://" + oktaDomain + "/api/v1/users?limit=1";
            URL url = new URL(urlString);
            
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "SSWS " + apiToken);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            
            int responseCode = conn.getResponseCode();
            return responseCode == 200;
            
        } catch (Exception e) {
            System.err.println("[ERROR] [OKTA] Health check failed: " + e.getMessage());
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
    
    /**
     * Helper: Map our generic field names to Okta's field names
     */
    private String mapToOktaField(String genericField) {
        switch (genericField) {
            case "first_name": return "firstName";
            case "last_name": return "lastName";
            case "email": return "email";
            case "display_name": return "displayName";
            case "status": return "status";
            default: return genericField;
        }
    }
}
