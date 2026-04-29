package com.example.oktasync;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Factory class to create appropriate IdentityProvider instance
 * based on configuration
 */
public class ProviderFactory {
    
    /**
     * Create identity provider based on configuration
     * @param providerType "okta", "jumpcloud", "azuread", etc.
     * @return IdentityProvider instance or null if type unknown
     */
    public static IdentityProvider createProvider(String providerType) {
        if (providerType == null) {
            System.err.println("[ERROR] Provider type is null");
            return null;
        }
        return buildProvider(providerType.toLowerCase().trim(), null);
    }

    public static IdentityProvider createProvider(int applicationId) {
        DatabaseConnection db = DatabaseConnection.getInstance();
        String providerType = db.getProviderType(applicationId);
        if (providerType == null) {
            System.err.println("[ERROR] Provider type not found for application " + applicationId);
            return null;
        }
        // Prefer selecting a single config row that contains the required keys for the provider.
        // If no single row satisfies the requirement, fall back to the merged map (backward compatible).
        Map<String, String> configs = null;
        try {
            java.util.List<java.util.Map<String, String>> rows = db.getApplicationConfigRows(applicationId);
            configs = selectBestConfigRow(rows, providerType.toLowerCase().trim());
        } catch (Exception e) {
            // fall back
        }
        if (configs == null) {
            configs = db.getApplicationConfigs(applicationId);
        }
        IdentityProvider provider = buildProvider(providerType.toLowerCase().trim(), configs);
        if (provider == null) {
            System.err.println("[ERROR] Failed to build provider for application " + applicationId + " of type " + providerType);
        }
        return provider;
    }

    /**
     * Create ALL identity providers for an application (one per config row)
     * @param applicationId The application ID
     * @return List of IdentityProvider instances, one for each valid config row
     */
    public static List<IdentityProvider> createProviders(int applicationId) {
        java.util.List<IdentityProvider> providers = new java.util.ArrayList<>();
        
        DatabaseConnection db = DatabaseConnection.getInstance();
        String providerType = db.getProviderType(applicationId);
        if (providerType == null) {
            System.err.println("[ERROR] Provider type not found for application " + applicationId);
            return providers;
        }
        
        String normalizedType = providerType.toLowerCase().trim();
        
        try {
            // Get all config rows for this application
            java.util.List<java.util.Map<String, String>> rows = db.getApplicationConfigRows(applicationId);
            
            if (rows == null || rows.isEmpty()) {
                System.err.println("[WARN] No config rows found for application " + applicationId);
                return providers;
            }
            
            // Create a provider for each valid config row
            for (Map<String, String> row : rows) {
                try {
                    String rowId = row.get("id");
                    
                    // Check if this row has all required fields for the provider type
                    if (isValidConfigRow(row, normalizedType)) {
                        IdentityProvider provider = buildProvider(normalizedType, row);
                        if (provider != null && provider.validateConfiguration()) {
                            providers.add(provider);
                        } else {
                            System.err.println("[WARN] Invalid provider configuration for config row ID: " + rowId);
                        }
                    } else {
                        System.err.println("[WARN] Config row ID " + rowId + " missing required fields");
                    }
                } catch (Exception e) {
                    System.err.println("[ERROR] Failed to create provider from config row: " + e.getMessage());
                    e.printStackTrace();
                }
            }
            
            System.out.println("[INFO] Created " + providers.size() + " provider(s) for application " + applicationId);
            
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to create providers for application " + applicationId + ": " + e.getMessage());
            e.printStackTrace();
        }
        
        return providers;
    }
    
    /**
     * Check if a config row has all required fields for the provider type
     */
    private static boolean isValidConfigRow(Map<String, String> row, String providerType) {
        if (row == null || row.isEmpty()) return false;
        
        switch (providerType) {
            case "okta":
                return firstNonEmpty(row.get("okta_domain"), row.get("domain")) != null &&
                       firstNonEmpty(row.get("okta_token"), row.get("api_token")) != null;
            case "jumpcloud":
                return firstNonEmpty(row.get("jumpcloud_api_key"), row.get("api_key")) != null;
            case "azuread":
            case "azure":
                return firstNonEmpty(row.get("azuread_tenant_id"), row.get("tenant_id")) != null &&
                       firstNonEmpty(row.get("azuread_client_id"), row.get("client_id")) != null &&
                       firstNonEmpty(row.get("azuread_client_secret"), row.get("client_secret")) != null;
            default:
                return false;
        }
    }

    public static String getCurrentProviderType() {
        // Get first active application (for backward compatibility with code that expects a single provider)
        ApplicationManager manager = new ApplicationManager();
        List<ApplicationManager.Application> activeApps = manager.getActiveApplications();
        if (!activeApps.isEmpty() && activeApps.get(0) != null) {
            return activeApps.get(0).providerType;
        }
        // No applications configured
        System.err.println("[WARN] No active applications found");
        return null;
    }

    private static IdentityProvider buildProvider(String providerType, Map<String, String> configs) {
        switch (providerType) {
            case "okta":
                return createOktaProvider(configs);
            case "jumpcloud":
                return createJumpCloudProvider(configs);
            case "azuread":
            case "azure":
                return createAzureADProvider(configs);
            default:
                System.err.println("[ERROR] Unknown provider type: " + providerType);
                return null;
        }
    }
    
    /**
     * Create provider from a specific config row (with _row_id metadata).
     * This method is used for per-config tracking where we need to create a provider
     * instance from a specific configuration row identified by its ID.
     * 
     * @param providerType Provider type (okta, jumpcloud, azuread)
     * @param configRow Config row as Map with _row_id, _sequence, and config key-value pairs
     * @return IdentityProvider instance, or null if configuration is invalid
     */
    public static IdentityProvider createProviderFromConfigRow(String providerType, Map<String, Object> configRow) {
        if (configRow == null || configRow.isEmpty()) {
            System.err.println("[ERROR] Config row is empty");
            return null;
        }
        
        // Convert Object values to String for compatibility with buildProvider
        Map<String, String> configMap = new HashMap<>();
        for (Map.Entry<String, Object> entry : configRow.entrySet()) {
            // Skip metadata fields like _row_id, _sequence
            if (!entry.getKey().startsWith("_")) {
                configMap.put(entry.getKey(), entry.getValue() != null ? entry.getValue().toString() : null);
            }
        }
        
        if (configMap.isEmpty()) {
            System.err.println("[ERROR] No configuration keys found in config row (only metadata)");
            return null;
        }
        
        return buildProvider(providerType.toLowerCase().trim(), configMap);
    }

    private static IdentityProvider createOktaProvider(Map<String, String> configs) {
        if (configs == null || configs.isEmpty()) {
            System.err.println("[ERROR] No Okta configuration provided");
            return null;
        }
        String domain = firstNonEmpty(configs.get("okta_domain"), configs.get("domain"));
        String token = firstNonEmpty(configs.get("okta_token"), configs.get("api_token"));
        if (domain == null || token == null) {
            System.err.println("[ERROR] Okta configuration incomplete: missing domain or token");
            return null;
        }
        return new OktaProvider(domain, token);
    }

    private static IdentityProvider createJumpCloudProvider(Map<String, String> configs) {
        if (configs == null || configs.isEmpty()) {
            System.err.println("[ERROR] No JumpCloud configuration provided");
            return null;
        }
        String apiKey = firstNonEmpty(configs.get("jumpcloud_api_key"), configs.get("api_key"));
        String orgId = firstNonEmpty(configs.get("jumpcloud_org_id"), configs.get("org_id"));
        if (apiKey == null || apiKey.trim().isEmpty()) {
            System.err.println("[ERROR] JumpCloud API key not found");
            return null;
        }
        if (orgId == null || orgId.trim().isEmpty()) {
            System.out.println("[WARN] JumpCloud org id not provided; some functionality may be limited");
        }
        return new JumpCloudProvider(apiKey, orgId);
    }

    private static IdentityProvider createAzureADProvider(Map<String, String> configs) {
        if (configs == null || configs.isEmpty()) {
            System.err.println("[ERROR] No Azure AD configuration provided");
            return null;
        }
        String tenantId = firstNonEmpty(configs.get("azuread_tenant_id"), configs.get("tenant_id"));
        String clientId = firstNonEmpty(configs.get("azuread_client_id"), configs.get("client_id"));
        String clientSecret = firstNonEmpty(configs.get("azuread_client_secret"), configs.get("client_secret"));
        if (tenantId == null || clientId == null || clientSecret == null) {
            System.err.println("[ERROR] Azure AD configuration incomplete: missing tenant_id, client_id, or client_secret");
            return null;
        }
        System.err.println("[ERROR] Azure AD provider not yet implemented");
        return null;
    }

    private static Map<String, String> selectBestConfigRow(java.util.List<java.util.Map<String, String>> rows, String providerType) {
        if (rows == null || rows.isEmpty()) return null;
        for (Map<String, String> row : rows) {
            switch (providerType) {
                case "okta":
                    if (firstNonEmpty(row.get("okta_domain"), row.get("domain")) != null &&
                        firstNonEmpty(row.get("okta_token"), row.get("api_token")) != null) {
                        return row;
                    }
                    break;
                case "jumpcloud":
                    if (firstNonEmpty(row.get("jumpcloud_api_key"), row.get("api_key")) != null) {
                        return row;
                    }
                    break;
                case "azuread":
                case "azure":
                    if (firstNonEmpty(row.get("azuread_tenant_id"), row.get("tenant_id")) != null &&
                        firstNonEmpty(row.get("azuread_client_id"), row.get("client_id")) != null &&
                        firstNonEmpty(row.get("azuread_client_secret"), row.get("client_secret")) != null) {
                        return row;
                    }
                    break;
                default:
                    // unknown provider: return the first row
                    return row;
            }
        }
        return null;
    }

    private static String firstNonEmpty(String primary, String fallback) {
        if (primary != null && !primary.trim().isEmpty()) {
            return primary.trim();
        }
        if (fallback != null && !fallback.trim().isEmpty()) {
            return fallback.trim();
        }
        return null;
    }
}