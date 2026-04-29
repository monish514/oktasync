package com.example.oktasync;

/**
 * Interface for Identity Provider operations
 * Implementations: OktaProvider, JumpCloudProvider, Azure AD, etc.
 */
public interface IdentityProvider {
    
    /**
     * Get the name of this identity provider
     * @return Provider name (e.g., "Okta", "JumpCloud", "Azure AD")
     */
    String getProviderName();
    
    /**
     * Fetch users from the identity provider
     * @return JSON string containing user data
     */
    String fetchUsers();
    
    /**
     * Fetch a single user by ID from the identity provider
     * @param userId The provider-specific user ID
     * @return JSON string containing user data, or null if not found
     */
    String fetchUserById(String userId);
    
    /**
     * Fetch events/logs from the identity provider
     * @param since Optional timestamp to fetch events after this time
     * @return JSON string containing event data
     */
    String fetchEvents(String since);
    
    /**
     * Validate the provider configuration/credentials
     * @return true if configuration is valid, false otherwise
     */
    boolean validateConfiguration();
    
    /**
     * Get the configuration keys needed for this provider
     * @return Array of configuration keys (e.g., ["domain", "api_token"])
     */
    String[] getRequiredConfigKeys();
}