package com.example.oktasync;

import java.util.Map;
import java.util.List;

/**
 * Interface for identity providers that support bi-directional user updates
 * 
 * This interface defines the contract for providers (Okta, JumpCloud, etc.) 
 * that can push user data changes back to their systems.
 * 
 * Implementation Flow:
 * 1. validateUpdate() - Check if update is allowed and values are valid
 * 2. updateUser() - Push changes to provider's API
 * 3. verifyUpdate() - Confirm changes were applied successfully
 */
public interface UserUpdateCapable {
    
    /**
     * Update a user's profile in the identity provider
     * 
     * This method pushes changes to the provider's API using their update endpoint.
     * For Okta: PUT /api/v1/users/{userId}
     * For JumpCloud: PATCH /api/systemusers/{userId}
     * 
     * @param providerUserId The user's ID in the provider system (e.g., Okta user ID)
     * @param updates Map of field names to new values
     *                Supported fields: first_name, last_name, email, display_name, status
     * @param applicationId The application ID for logging/tracking
     * @return UpdateResult object containing success status and details
     * @throws Exception if API call fails or network error occurs
     */
    UpdateResult updateUser(String providerUserId, Map<String, String> updates, int applicationId) throws Exception;
    
    /**
     * Validate if the proposed update is allowed and values are valid
     * 
     * Checks:
     * - Are the fields updatable by this provider?
     * - Are the new values in valid format?
     * - Does the user have permission to make this change?
     * 
     * @param providerUserId The user's ID in the provider system
     * @param updates Map of field names to new values
     * @return ValidationResult with success flag and error messages
     */
    ValidationResult validateUpdate(String providerUserId, Map<String, String> updates);
    
    /**
     * Get list of fields that can be updated through this provider
     * 
     * Returns common fields like:
     * - first_name (String)
     * - last_name (String)
     * - email (String)
     * - display_name (String)
     * - status (String: ACTIVE, SUSPENDED, DEPROVISIONED)
     * 
     * @return List of updatable field names
     */
    List<String> getUpdatableFields();
    
    /**
     * Verify that a user update was successfully applied
     * 
     * Makes a GET request to fetch the user and confirms the values match
     * 
     * @param providerUserId The user's ID in the provider system
     * @param expectedValues Map of fields to expected values
     * @return true if all values match, false otherwise
     * @throws Exception if verification API call fails
     */
    boolean verifyUpdate(String providerUserId, Map<String, String> expectedValues) throws Exception;
    
    /**
     * Get the provider's name for logging/display
     * @return Provider name (e.g., "Okta", "JumpCloud")
     */
    String getProviderName();
    
    /**
     * Check if the provider connection is healthy and API is accessible
     * @return true if provider API is reachable, false otherwise
     */
    boolean isHealthy();
    
    /**
     * Inner class representing the result of an update operation
     */
    public static class UpdateResult {
        private boolean success;
        private String message;
        private String providerUserId;
        private Map<String, String> updatedFields;
        private String errorCode;
        private Exception exception;
        
        public UpdateResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
        
        public UpdateResult(boolean success, String message, String providerUserId, Map<String, String> updatedFields) {
            this.success = success;
            this.message = message;
            this.providerUserId = providerUserId;
            this.updatedFields = updatedFields;
        }
        
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }
        
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        
        public String getProviderUserId() { return providerUserId; }
        public void setProviderUserId(String providerUserId) { this.providerUserId = providerUserId; }
        
        public Map<String, String> getUpdatedFields() { return updatedFields; }
        public void setUpdatedFields(Map<String, String> updatedFields) { this.updatedFields = updatedFields; }
        
        public String getErrorCode() { return errorCode; }
        public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
        
        public Exception getException() { return exception; }
        public void setException(Exception exception) { this.exception = exception; }
        
        @Override
        public String toString() {
            return String.format("UpdateResult{success=%s, message='%s', providerUserId='%s', fields=%s}",
                    success, message, providerUserId, updatedFields);
        }
    }
    
    /**
     * Inner class representing the result of a validation operation
     */
    public static class ValidationResult {
        private boolean valid;
        private List<String> errors;
        private Map<String, String> sanitizedValues;
        
        public ValidationResult(boolean valid) {
            this.valid = valid;
            this.errors = new java.util.ArrayList<>();
        }
        
        public ValidationResult(boolean valid, List<String> errors) {
            this.valid = valid;
            this.errors = errors;
        }
        
        public boolean isValid() { return valid; }
        public void setValid(boolean valid) { this.valid = valid; }
        
        public List<String> getErrors() { return errors; }
        public void setErrors(List<String> errors) { this.errors = errors; }
        public void addError(String error) { this.errors.add(error); }
        
        public Map<String, String> getSanitizedValues() { return sanitizedValues; }
        public void setSanitizedValues(Map<String, String> sanitizedValues) { 
            this.sanitizedValues = sanitizedValues; 
        }
        
        public String getErrorMessage() {
            return errors.isEmpty() ? "" : String.join("; ", errors);
        }
        
        @Override
        public String toString() {
            return String.format("ValidationResult{valid=%s, errors=%s}", valid, errors);
        }
    }
}
