package com.example.oktasync;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Properties;
import java.io.InputStream;
import java.util.logging.Logger;
import java.util.logging.Level;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * Enhanced Database Connection Manager with multi-provider helpers.
 * Now uses oktasync_normalized database with user mapping support.
 * 
 * v2.1 OPTIMIZATIONS:
 * - HikariCP connection pooling (10-20x faster connection acquisition)
 * - Connection leak detection
 * - Automatic connection validation
 * - Better resource management
 */
public class DatabaseConnection {
    private static final Logger LOGGER = Logger.getLogger(DatabaseConnection.class.getName());
    private static final String DEFAULT_DB_URL = "jdbc:mysql://localhost:3306/oktasync_normalized?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&useUnicode=true&characterEncoding=utf8";
    private static final String DB_URL = getEnvOrDefault("DB_URL", DEFAULT_DB_URL);
    private static final String DB_USER = getEnvOrDefault("DB_USER", "root");
    private static final String DB_PASSWORD = getRequiredEnv("DB_PASSWORD");

    private static DatabaseConnection instance;
    private final Map<String, Integer> appIdCache = new HashMap<>();
    
    // v2.1: HikariCP connection pool
    private HikariDataSource dataSource;
    
    public static class ConfigEntry {
        private final String value;
        private final boolean sensitive;

        public ConfigEntry(String value, boolean sensitive) {
            this.value = value;
            this.sensitive = sensitive;
        }

        public String getValue() {
            return value;
        }

        public boolean isSensitive() {
            return sensitive;
        }
    }

    private DatabaseConnection() {
        System.out.println("[INFO] ========================================");
        System.out.println("[INFO] DatabaseConnection v2.1 Initializing");
        System.out.println("[INFO] ========================================");
        
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
            System.out.println("[INFO] ✓ MySQL JDBC Driver loaded successfully");
            
            // v2.1: Initialize HikariCP connection pool (non-fatal)
            initializeConnectionPool();
            
            System.out.println("[INFO] ========================================");
            System.out.println("[INFO] DatabaseConnection initialized successfully");
            System.out.println("[INFO] Mode: " + (dataSource != null ? "POOLED (HikariCP)" : "DIRECT (DriverManager)"));
            System.out.println("[INFO] ========================================");
            
        } catch (Exception e) {
            System.err.println("[ERROR] ========================================");
            System.err.println("[ERROR] Database initialization FAILED");
            System.err.println("[ERROR] " + e.getClass().getName() + ": " + e.getMessage());
            System.err.println("[ERROR] ========================================");
            e.printStackTrace();
            throw new RuntimeException("Failed to initialize database driver", e);
        }
    }
    
    /**
     * v2.1: Initialize HikariCP connection pool for better performance
     */
    private void initializeConnectionPool() {
        try {
            System.out.println("[INFO] Attempting to initialize HikariCP connection pool...");
            
            // Load configuration
            Properties props = loadConfiguration();
            
            // Only proceed if we have valid database credentials
            if (props == null || props.isEmpty()) {
                System.out.println("[INFO] No HikariCP configuration available");
                System.out.println("[INFO] Using direct JDBC connections (no pooling)");
                this.dataSource = null;
                return; // Exit early without error
            }
            
            // Create HikariCP configuration
            HikariConfig config = new HikariConfig();
            
            // Database connection settings
            String dbUrl = props.getProperty("db.url", DB_URL);
            String dbUser = props.getProperty("db.user", DB_USER);
            String dbPassword = props.getProperty("db.password", DB_PASSWORD);
            
            config.setJdbcUrl(dbUrl);
            config.setUsername(dbUser);
            config.setPassword(dbPassword);
            
            // Pool configuration
            int maxPoolSize = Integer.parseInt(props.getProperty("db.pool.maxSize", "20"));
            int minIdle = Integer.parseInt(props.getProperty("db.pool.minIdle", "5"));
            
            config.setMaximumPoolSize(maxPoolSize);
            config.setMinimumIdle(minIdle);
            config.setConnectionTimeout(30000); // 30 seconds
            config.setIdleTimeout(600000); // 10 minutes
            config.setMaxLifetime(1800000); // 30 minutes
            
            // Performance optimizations
            config.addDataSourceProperty("cachePrepStmts", "true");
            config.addDataSourceProperty("prepStmtCacheSize", "250");
            config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
            config.addDataSourceProperty("useServerPrepStmts", "true");
            config.addDataSourceProperty("rewriteBatchedStatements", "true");
            config.addDataSourceProperty("cacheResultSetMetadata", "true");
            config.addDataSourceProperty("cacheServerConfiguration", "true");
            config.addDataSourceProperty("elideSetAutoCommits", "true");
            config.addDataSourceProperty("maintainTimeStats", "false");
            
            // Connection validation
            config.setConnectionTestQuery("SELECT 1");
            config.setValidationTimeout(5000);
            
            // Leak detection (helps identify connection leaks)
            config.setLeakDetectionThreshold(60000); // 60 seconds
            
            // Pool name for monitoring
            config.setPoolName("OktaSyncPool");
            config.setRegisterMbeans(true);
            
            // CRITICAL: Don't fail initialization if pool creation fails
            config.setInitializationFailTimeout(-1); // Don't wait, fail fast
            
            // Create the data source
            this.dataSource = new HikariDataSource(config);
            
            System.out.println("[INFO] ✓ HikariCP connection pool initialized successfully");
            System.out.println("[INFO]   Pool config: maxSize=" + maxPoolSize + ", minIdle=" + minIdle);
            System.out.println("[INFO]   Database URL: " + dbUrl);
            System.out.println("[INFO]   Database User: " + dbUser);
            System.out.println("[INFO]   Connection pooling: ENABLED (10-20x faster)");
            
        } catch (Throwable t) {
            // Catch ALL exceptions and errors (including RuntimeException, Error, etc.)
            System.out.println("[WARN] Failed to initialize HikariCP connection pool");
            System.out.println("[WARN] Error: " + t.getClass().getName() + ": " + t.getMessage());
            // Fall back to direct connections if pool initialization fails
            System.out.println("[INFO] Falling back to direct JDBC connections (no pooling)");
            this.dataSource = null;
        }
    }
    
    /**
     * v2.1: Load configuration from properties file or environment variables
     */
    private Properties loadConfiguration() {
        Properties props = new Properties();
        
        try (InputStream input = getClass().getClassLoader()
                .getResourceAsStream("db.properties")) {
            
            if (input != null) {
                props.load(input);
                System.out.println("[INFO] Loaded configuration from db.properties");
            } else {
                System.out.println("[INFO] No db.properties found, using environment variables");
            }
            
        } catch (Exception e) {
            System.out.println("[INFO] Could not load db.properties: " + e.getMessage());
        }
        
        return props;
    }

    public static synchronized DatabaseConnection getInstance() {
        if (instance == null) {
            instance = new DatabaseConnection();
        }
        return instance;
    }

    /**
     * Get a database connection from the pool (v2.1 optimized).
     * Falls back to DriverManager if pool is not initialized.
     * Each caller is responsible for closing the connection when done.
     * For UniversalSyncService, this allows multiple polling threads to have independent connections.
     */
    public Connection getConnection() {
        try {
            // v2.1: Use HikariCP pool if available (10-20x faster)
            if (dataSource != null) {
                Connection conn = dataSource.getConnection();
                conn.setAutoCommit(true);
                return conn;
            }
            
            // Fallback to direct connection if pool not initialized
            Connection newConn = DriverManager.getConnection(buildConnectionUrl(), DB_USER, DB_PASSWORD);
            newConn.setAutoCommit(true);
            return newConn;
        } catch (SQLException e) {
            System.err.println("[ERROR] Error creating database connection: " + e.getMessage());
            throw new RuntimeException("Failed to create database connection", e);
        }
    }
    
    /**
     * v2.1: Get pool statistics for monitoring
     */
    public String getPoolStats() {
        if (dataSource == null) {
            return "Connection pool not initialized (using direct connections)";
        }
        
        try {
            return String.format("Pool Stats: Active=%d, Idle=%d, Total=%d, Waiting=%d",
                dataSource.getHikariPoolMXBean().getActiveConnections(),
                dataSource.getHikariPoolMXBean().getIdleConnections(),
                dataSource.getHikariPoolMXBean().getTotalConnections(),
                dataSource.getHikariPoolMXBean().getThreadsAwaitingConnection());
        } catch (Exception e) {
            return "Pool stats unavailable: " + e.getMessage();
        }
    }
    
    /**
     * v2.1: Shutdown connection pool (for clean shutdown)
     */
    public void shutdownPool() {
        if (dataSource != null && !dataSource.isClosed()) {
            System.out.println("[INFO] Closing HikariCP connection pool...");
            dataSource.close();
            System.out.println("[INFO] Connection pool closed successfully");
        }
    }

    public Integer getApplicationId(String appName) {
        if (appIdCache.containsKey(appName)) {
            return appIdCache.get(appName);
        }
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = getConnection();
            stmt = conn.prepareStatement(
                "SELECT id FROM applications WHERE app_name = ? AND is_active = TRUE"
            );
            stmt.setString(1, appName);
            rs = stmt.executeQuery();
            if (rs.next()) {
                int id = rs.getInt("id");
                appIdCache.put(appName, id);
                return id;
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error getting application ID for " + appName + ": " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return null;
    }

    /**
     * Get application configs from normalized provider_configs table.
     * Returns a merged map of config_key -> config_value for the application.
     */
    public Map<String, String> getApplicationConfigs(int applicationId) {
        Map<String, String> configs = new HashMap<>();
        
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = getConnection();
            stmt = conn.prepareStatement(
                "SELECT config_key, config_value FROM provider_configs WHERE application_id = ?"
            );
            stmt.setInt(1, applicationId);
            rs = stmt.executeQuery();
            
            while (rs.next()) {
                String key = rs.getString("config_key");
                String value = rs.getString("config_value");
                if (key != null && value != null) {
                    configs.put(key, value);
                    
                    // Add provider-specific aliases for backward compatibility
                    if (key.startsWith("domain_")) {
                        configs.putIfAbsent("okta_domain", value);
                        configs.putIfAbsent("domain", value);
                    } else if (key.startsWith("api_token_")) {
                        configs.putIfAbsent("okta_token", value);
                        configs.putIfAbsent("api_token", value);
                    } else if (key.startsWith("api_key_")) {
                        configs.putIfAbsent("api_key", value);
                        configs.putIfAbsent("jumpcloud_api_key", value);
                    } else if (key.startsWith("base_url_")) {
                        configs.putIfAbsent("base_url", value);
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error loading configs for application " + applicationId + ": " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return configs;
    }

    public Map<String, ConfigEntry> getApplicationConfigEntries(int applicationId) {
        Map<String, ConfigEntry> configs = new HashMap<>();
        Map<String, String> plainConfigs = getApplicationConfigs(applicationId);
        
        // Mark sensitive fields
        for (Map.Entry<String, String> entry : plainConfigs.entrySet()) {
            boolean isSensitive = entry.getKey().contains("token") || 
                                 entry.getKey().contains("secret") || 
                                 entry.getKey().contains("key");
            configs.put(entry.getKey(), new ConfigEntry(entry.getValue(), isSensitive));
        }
        return configs;
    }

    public String getGlobalConfig(String key) {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = getConnection();
            stmt = conn.prepareStatement(
                "SELECT config_value FROM global_config WHERE config_key = ?"
            );
            stmt.setString(1, key);
            rs = stmt.executeQuery();
            if (rs.next()) {
                return rs.getString("config_value");
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error reading global config " + key + ": " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return null;
    }

    public void saveGlobalConfig(String key, String value) {
        Connection conn = null;
        PreparedStatement stmt = null;
        try {
            conn = getConnection();
            stmt = conn.prepareStatement(
                "INSERT INTO global_config (config_key, config_value) VALUES (?, ?) " +
                "ON DUPLICATE KEY UPDATE config_value = VALUES(config_value), updated_at = CURRENT_TIMESTAMP"
            );
            stmt.setString(1, key);
            stmt.setString(2, value);
            stmt.executeUpdate();
        } catch (Exception e) {
            System.err.println("[ERROR] Error saving global config " + key + ": " + e.getMessage());
            throw new RuntimeException(e);
        } finally {
            close(null, stmt, conn);
        }
    }

    /**
     * Get provider type for an application from normalized schema.
     */
    public String getProviderType(int applicationId) {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = getConnection();
            stmt = conn.prepareStatement(
                "SELECT p.name FROM applications a " +
                "JOIN providers p ON p.id = a.provider_id " +
                "WHERE a.id = ?"
            );
            stmt.setInt(1, applicationId);
            rs = stmt.executeQuery();
            if (rs.next()) {
                return rs.getString("name");
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error retrieving provider type: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return null;
    }

    /**
     * Return all provider config rows for an application.
     * Each entry in the list is a map of config_key -> config_value
     */
    public List<Map<String, String>> getApplicationConfigRows(int applicationId) {
        List<Map<String, String>> rows = new ArrayList<>();
        
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = getConnection();
            stmt = conn.prepareStatement(
                "SELECT id, config_key, config_value FROM provider_configs WHERE application_id = ? ORDER BY id"
            );
            stmt.setInt(1, applicationId);
            rs = stmt.executeQuery();
            
            Map<Integer, Map<String, String>> rowMap = new HashMap<>();
            
            while (rs.next()) {
                int id = rs.getInt("id");
                String key = rs.getString("config_key");
                String value = rs.getString("config_value");
                
                // Group by config row ID (extracted from key like "domain_1", "api_token_1")
                Integer configRowId = extractConfigRowId(key);
                if (configRowId == null) configRowId = id;
                
                Map<String, String> row = rowMap.computeIfAbsent(configRowId, k -> new HashMap<>());
                row.put("id", String.valueOf(configRowId));
                
                // Store with cleaned key name (remove _ID suffix)
                String cleanKey = cleanConfigKey(key);
                row.put(cleanKey, value);
            }
            
            rows.addAll(rowMap.values());
            
        } catch (Exception e) {
            System.err.println("[ERROR] Error reading config rows for application " + applicationId + ": " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return rows;
    }
    
    private Integer extractConfigRowId(String configKey) {
        if (configKey == null) return null;
        // Extract ID from keys like "domain_1", "api_token_11", "api_key_5"
        String[] parts = configKey.split("_");
        if (parts.length > 0) {
            try {
                return Integer.parseInt(parts[parts.length - 1]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
    
    // Helper method to get the related config key pattern
    // For okta_domain -> okta_token, for okta_token -> okta_domain
    private String getRelatedKeyPattern(String configKey) {
        if (configKey == null) return null;
        
        if (configKey.equals("okta_domain")) {
            return "okta_token";
        } else if (configKey.equals("okta_token")) {
            return "okta_domain";
        }
        // For other providers or keys, return null
        return null;
    }
    
    private String cleanConfigKey(String configKey) {
        if (configKey == null) return null;
        // Remove _ID suffix: "domain_1" -> "domain", "api_token_11" -> "api_token"
        int lastUnderscore = configKey.lastIndexOf('_');
        if (lastUnderscore > 0) {
            String suffix = configKey.substring(lastUnderscore + 1);
            try {
                Integer.parseInt(suffix);
                return configKey.substring(0, lastUnderscore);
            } catch (NumberFormatException e) {
                // Not a numeric suffix, return as-is
            }
        }
        return configKey;
    }

    /**
     * @deprecated This method is obsolete in the normalized schema.
     * The normalized schema uses provider_configs table with flexible key-value pairs.
     * Use upsertProviderConfig() or direct queries against provider_configs table instead.
     */
    /**
     * Get or create a default provider_id for an application
     * This is used for backward compatibility with the deprecated saveApplicationConfig method
     */
    private int getOrCreateDefaultProviderId(int applicationId) {
        // First, try to get provider_id from existing config rows for this application
        String sql = "SELECT DISTINCT provider_id FROM provider_configs WHERE application_id = ? AND provider_id IS NOT NULL LIMIT 1";
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("provider_id");
                }
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to get provider_id from existing configs: " + e.getMessage());
        }
        
        // If no provider_id exists in configs, create a new provider
        // Note: The providers table doesn't have application_id, so we just create a standalone provider
        String insertSql = "INSERT INTO providers (name, created_at) VALUES (?, NOW())";
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(insertSql, PreparedStatement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, "default_provider_app_" + applicationId);
            stmt.executeUpdate();
            try (ResultSet rs = stmt.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to create default provider: " + e.getMessage());
            e.printStackTrace();
        }
        
        return -1; // Should not happen
    }

    @Deprecated
    public void saveApplicationConfig(int applicationId, String configKey, String configValue, boolean isSensitive) {
        // For backward compatibility, convert to normalized schema
        System.err.println("[WARN] saveApplicationConfig is deprecated. Use provider_configs table directly.");
        
        Connection conn = null;
        PreparedStatement stmt = null;
        
        try {
            // Get or create a default provider for this application
            int providerId = getOrCreateDefaultProviderId(applicationId);
            if (providerId < 0) {
                throw new RuntimeException("Failed to get or create provider_id for application " + applicationId);
            }
            
            // Find the highest config number for this application
            int maxConfigNum = 0;
            String findMaxSql = "SELECT config_key FROM provider_configs WHERE application_id = ?";
            conn = getConnection();
            try (PreparedStatement findStmt = conn.prepareStatement(findMaxSql)) {
                findStmt.setInt(1, applicationId);
                try (ResultSet rs = findStmt.executeQuery()) {
                    while (rs.next()) {
                        String key = rs.getString("config_key");
                        Integer num = extractConfigRowId(key);
                        if (num != null && num > maxConfigNum) {
                            maxConfigNum = num;
                        }
                    }
                }
            }
            
            // First, check if there's an incomplete config group (missing the current key)
            // For example, if okta_domain_2 exists but okta_token_2 doesn't, use _2
            int configNum = -1;
            for (int i = 1; i <= maxConfigNum; i++) {
                String testKey = configKey + "_" + i;
                String checkMissingSql = "SELECT COUNT(*) FROM provider_configs WHERE application_id = ? AND config_key = ?";
                try (PreparedStatement checkStmt = conn.prepareStatement(checkMissingSql)) {
                    checkStmt.setInt(1, applicationId);
                    checkStmt.setString(2, testKey);
                    try (ResultSet rs = checkStmt.executeQuery()) {
                        if (rs.next() && rs.getInt(1) == 0) {
                            // This key doesn't exist at this number, check if related key exists
                            String relatedKeyPattern = getRelatedKeyPattern(configKey);
                            if (relatedKeyPattern != null) {
                                String checkRelatedSql = "SELECT COUNT(*) FROM provider_configs WHERE application_id = ? AND config_key = ?";
                                try (PreparedStatement relStmt = conn.prepareStatement(checkRelatedSql)) {
                                    relStmt.setInt(1, applicationId);
                                    relStmt.setString(2, relatedKeyPattern + "_" + i);
                                    try (ResultSet relRs = relStmt.executeQuery()) {
                                        if (relRs.next() && relRs.getInt(1) > 0) {
                                            // Related key exists but this key doesn't - complete the group
                                            configNum = i;
                                            System.out.println("[INFO] Completing config group #" + i + " by adding " + configKey);
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            
            // If no incomplete group found, create a new config number
            if (configNum == -1) {
                configNum = maxConfigNum + 1;
                System.out.println("[INFO] Creating new config group #" + configNum);
            }
            
            String keyWithSuffix = configKey + "_" + configNum;
            
            // Upsert into provider_configs table with provider_id and numbered suffix
            String sql = "INSERT INTO provider_configs (application_id, provider_id, config_key, config_value) " +
                        "VALUES (?, ?, ?, ?) " +
                        "ON DUPLICATE KEY UPDATE config_value = VALUES(config_value)";
            
            stmt = conn.prepareStatement(sql);
            stmt.setInt(1, applicationId);
            stmt.setInt(2, providerId);
            stmt.setString(3, keyWithSuffix);
            stmt.setString(4, configValue);
            stmt.executeUpdate();
            
        } catch (Exception e) {
            System.err.println("[ERROR] Error saving application config: " + e.getMessage());
            throw new RuntimeException(e);
        } finally {
            close(null, stmt, conn);
        }
    }

    /**
     * @deprecated This method is obsolete in the normalized schema.
     * Use direct INSERT queries against provider_configs table instead.
     * @return -1
     */
    @Deprecated
    public int createApplicationConfigRow(int applicationId, Map<String, String> values) {
        System.err.println("[WARN] createApplicationConfigRow is deprecated. Use provider_configs table directly.");
        return -1;
    }

    /**
     * Delete all config rows for a specific config number (e.g., all rows with keys ending in "_1")
     * @param applicationId The application ID
     * @param configNumber The config number suffix (e.g., 1 for domain_1, api_token_1, etc.)
     * @return true if at least one row was deleted
     */
    public boolean deleteApplicationConfigByNumber(int applicationId, int configNumber) {
        String sql = "DELETE FROM provider_configs WHERE application_id = ? AND (config_key LIKE ? OR config_key LIKE ?)";
        try (Connection conn = getConnection(); 
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setString(2, "%_" + configNumber);
            stmt.setString(3, "config_row_id_" + configNumber);
            int deleted = stmt.executeUpdate();
            System.out.println("[INFO] Deleted " + deleted + " config rows for app " + applicationId + ", config number " + configNumber);
            return deleted > 0;
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to delete config rows: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    /**
     * Find the config number for a specific domain value
     * @param applicationId The application ID
     * @param domainKey The domain key to search for (e.g., "okta_domain", "domain")
     * @param domainValue The domain value to match
     * @return The config number if found, or -1 if not found
     */
    public int findConfigNumberByDomain(int applicationId, String domainKey, String domainValue) {
        String sql = "SELECT config_key FROM provider_configs WHERE application_id = ? AND config_key LIKE ? AND config_value = ?";
        try (Connection conn = getConnection(); 
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setString(2, domainKey + "_%");
            stmt.setString(3, domainValue.trim());
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String configKey = rs.getString("config_key");
                    Integer configNum = extractConfigRowId(configKey);
                    if (configNum != null) {
                        System.out.println("[INFO] Found existing domain '" + domainValue + "' with config number: " + configNum);
                        return configNum;
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to find config by domain: " + e.getMessage());
            e.printStackTrace();
        }
        return -1;
    }

    /**
     * Update or insert a config value for a specific config number
     * @param applicationId The application ID
     * @param configNumber The config number suffix
     * @param configKey The base config key (without number suffix)
     * @param configValue The config value
     * @return true if successful
     */
    public boolean upsertConfigByNumber(int applicationId, int configNumber, String configKey, String configValue) {
        try {
            int providerId = getOrCreateDefaultProviderId(applicationId);
            if (providerId < 0) {
                throw new RuntimeException("Failed to get or create provider_id for application " + applicationId);
            }
            
            String keyWithSuffix = configKey + "_" + configNumber;
            String sql = "INSERT INTO provider_configs (application_id, provider_id, config_key, config_value) "
                       + "VALUES (?, ?, ?, ?) "
                       + "ON DUPLICATE KEY UPDATE config_value = VALUES(config_value), updated_at = NOW()";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setInt(1, applicationId);
                stmt.setInt(2, providerId);
                stmt.setString(3, keyWithSuffix);
                stmt.setString(4, configValue);
                
                int affected = stmt.executeUpdate();
                System.out.println("[INFO] Upserted config " + keyWithSuffix + " for app " + applicationId + ", affected rows: " + affected);
                return affected > 0;
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to upsert config: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    /**
     * @deprecated This method is obsolete in the normalized schema.
     * Use UPDATE queries against provider_configs table instead.
     * @return false
     */
    @Deprecated
    public boolean updateApplicationConfigRow(int rowId, Map<String, String> values) {
        System.err.println("[WARN] updateApplicationConfigRow is deprecated. Use provider_configs table directly.");
        return false;
    }

    /**
     * @deprecated This method is obsolete in the normalized schema.
     * Use DELETE queries against provider_configs table instead.
     * @return false
     */
    @Deprecated
    public boolean deleteApplicationConfigRow(int rowId) {
        System.err.println("[WARN] deleteApplicationConfigRow is deprecated but still functional.");
        String sql = "DELETE FROM provider_configs WHERE id = ?";
        
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setInt(1, rowId);
            int deleted = stmt.executeUpdate();
            
            if (deleted > 0) {
                System.out.println("[INFO] Deleted config row with id=" + rowId);
                return true;
            } else {
                System.err.println("[WARN] No config row found with id=" + rowId);
                return false;
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] Failed to delete config row " + rowId + ": " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    public void clearAppCache() {
        appIdCache.clear();
    }

    public void closeConnection() {
        // No-op: connections are now created per-operation and closed by caller
        System.out.println("[INFO] DatabaseConnection.closeConnection() called (no-op with per-operation connections)");
    }

    public boolean testConnection() {
        try (Connection conn = getConnection()) {
            return conn != null && !conn.isClosed() && conn.isValid(5);
        } catch (Exception e) {
            System.err.println("[ERROR] Connection test failed: " + e.getMessage());
            return false;
        }
    }

    private static String buildConnectionUrl() {
        // DB_URL already contains all necessary parameters
        return DB_URL;
    }

    private static String getEnvOrDefault(String key, String defaultValue) {
        String value = System.getenv(key);
        if (value != null && !value.trim().isEmpty()) {
            return value;
        }
        return defaultValue;
    }

    private static String getRequiredEnv(String key) {
        String value = System.getenv(key);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalStateException("Environment variable " + key + " must be set");
        }
        return value;
    }

    private void close(ResultSet rs, PreparedStatement stmt) {
        try {
            if (rs != null) {
                rs.close();
            }
        } catch (Exception ignore) {}
        try {
            if (stmt != null) {
                stmt.close();
            }
        } catch (Exception ignore) {}
    }
    
    private void close(ResultSet rs, PreparedStatement stmt, Connection conn) {
        close(rs, stmt);
        try {
            if (conn != null) {
                conn.close();
            }
        } catch (Exception ignore) {}
    }
    
    /**
     * @deprecated This method is obsolete in the normalized schema.
     * The normalized schema uses a single provider_accounts table instead of provider-specific tables.
     * Use queries against provider_accounts table directly.
     * @param applicationId The application ID
     * @return Always returns "provider_accounts" for compatibility
     */
    @Deprecated
    public static String getUserTableName(int applicationId) throws SQLException {
        return "provider_accounts";
    }
    
    /**
     * @deprecated This method is obsolete in the normalized schema.
     * The normalized schema uses a single provider_accounts table instead of provider-specific tables.
     * Use queries against provider_accounts table directly.
     * @param providerType The provider type (okta, jumpcloud, azuread)
     * @return Always returns "provider_accounts" for compatibility
     */
    @Deprecated
    public static String getUserTableNameByProvider(String providerType) {
        return "provider_accounts";
    }
    
    /**
     * @deprecated This method is obsolete in the normalized schema.
     * The user_app_mappings table doesn't exist. User mapping is now handled by
     * user_mappings and mapping_members tables through MappingManager.
     * Use MappingManager.ensureMapping() instead.
     */
    @Deprecated
    public static void saveUserAppMapping(Connection conn, String email, int applicationId, String providerUserId, 
                                         String providerType, String displayName, String status) throws SQLException {
        System.err.println("[WARN] saveUserAppMapping is deprecated. Use MappingManager.ensureMapping() instead.");
        // No-op for backward compatibility
    }
    
    /**
     * @deprecated This method is obsolete in the normalized schema.
     * The user_app_mappings table doesn't exist. Use provider_accounts table for deletions.
     */
    @Deprecated
    public static void deleteUserAppMapping(Connection conn, String providerUserId, int applicationId) throws SQLException {
        System.err.println("[WARN] deleteUserAppMapping is deprecated. Use DELETE from provider_accounts instead.");
        // No-op for backward compatibility
    }
    
    // ========== NORMALIZED SCHEMA HELPER METHODS ==========
    
    /**
     * Get provider ID by name (okta, jumpcloud, azuread)
     */
    public Integer getProviderId(String providerName) {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = getConnection();
            stmt = conn.prepareStatement("SELECT id FROM providers WHERE name = ?");
            stmt.setString(1, providerName.toLowerCase());
            rs = stmt.executeQuery();
            if (rs.next()) {
                return rs.getInt("id");
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error getting provider ID: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return null;
    }
    
    /**
     * Ensure a canonical user exists and return their ID.
     * Creates the user if they don't exist.
     */
    public Integer ensureCanonicalUser(String email, String firstName, String lastName, 
                                      String displayName, String username) {
        if (email == null || email.trim().isEmpty()) {
            System.err.println("[ERROR] Cannot create user without email");
            return null;
        }
        
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = getConnection();
            
            // Check if user exists
            stmt = conn.prepareStatement("SELECT id FROM users WHERE email = ?");
            stmt.setString(1, email.trim().toLowerCase());
            rs = stmt.executeQuery();
            if (rs.next()) {
                return rs.getInt("id");
            }
            close(rs, stmt, null);
            
            // Create new user
            stmt = conn.prepareStatement(
                "INSERT INTO users (email, first_name, last_name, display_name, username, status) " +
                "VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
                Statement.RETURN_GENERATED_KEYS
            );
            stmt.setString(1, email.trim().toLowerCase());
            stmt.setString(2, firstName);
            stmt.setString(3, lastName);
            stmt.setString(4, displayName);
            stmt.setString(5, username);
            stmt.executeUpdate();
            
            rs = stmt.getGeneratedKeys();
            if (rs.next()) {
                int userId = rs.getInt(1);
                System.out.println("[INFO] Created canonical user: " + email + " (ID: " + userId + ")");
                return userId;
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error ensuring canonical user: " + e.getMessage());
        } finally {
            close(rs, stmt, conn);
        }
        return null;
    }
    
    /**
     * Upsert a provider account and return its ID.
     * 
     * @param configSequence Config sequence for this provider account
     * @param providerConfigId Optional FK to provider_configs table
     */
    public Integer upsertProviderAccount(int userId, int providerId, int applicationId,
                                        String providerUserId, String email, String username,
                                        String rawProfileJson, int configSequence, Integer providerConfigId) {
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        try {
            conn = getConnection();
            
            // Check if account exists (including config_sequence for multi-config support)
            stmt = conn.prepareStatement(
                "SELECT id FROM provider_accounts WHERE provider_user_id = ? AND application_id = ? AND provider_id = ? AND config_sequence = ?"
            );
            stmt.setString(1, providerUserId);
            stmt.setInt(2, applicationId);
            stmt.setInt(3, providerId);
            stmt.setInt(4, configSequence);
            rs = stmt.executeQuery();
            
            if (rs.next()) {
                int accountId = rs.getInt("id");
                close(rs, stmt, null);
                
                // Update existing account
                stmt = conn.prepareStatement(
                    "UPDATE provider_accounts SET user_id = ?, provider_email = ?, " +
                    "provider_username = ?, raw_profile = ?, provider_config_id = ?, synced_at = NOW() WHERE id = ?"
                );
                stmt.setInt(1, userId);
                stmt.setString(2, email);
                stmt.setString(3, username);
                stmt.setString(4, rawProfileJson);
                if (providerConfigId != null) {
                    stmt.setInt(5, providerConfigId);
                } else {
                    stmt.setNull(5, java.sql.Types.INTEGER);
                }
                stmt.setInt(6, accountId);
                stmt.executeUpdate();
                return accountId;
            }
            close(rs, stmt, null);
            
            // Insert new account with config_sequence and provider_config_id
            stmt = conn.prepareStatement(
                "INSERT INTO provider_accounts (user_id, provider_id, config_sequence, application_id, " +
                "provider_user_id, provider_email, provider_username, raw_profile, provider_config_id, synced_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())",
                Statement.RETURN_GENERATED_KEYS
            );
            stmt.setInt(1, userId);
            stmt.setInt(2, providerId);
            stmt.setInt(3, configSequence);
            stmt.setInt(4, applicationId);
            stmt.setString(5, providerUserId);
            stmt.setString(6, email);
            stmt.setString(7, username);
            stmt.setString(8, rawProfileJson);
            if (providerConfigId != null) {
                stmt.setInt(9, providerConfigId);
            } else {
                stmt.setNull(9, java.sql.Types.INTEGER);
            }
            stmt.executeUpdate();
            
            rs = stmt.getGeneratedKeys();
            if (rs.next()) {
                return rs.getInt(1);
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error upserting provider account: " + e.getMessage());
            e.printStackTrace();
        } finally {
            close(rs, stmt, conn);
        }
        return null;
    }
    
    /**
     * Get config_sequence from provider_configs by row ID
     */
    public int getConfigSequence(int configRowId) throws Exception {
        if (configRowId <= 0) {
            return 1; // Default config sequence
        }
        
        String sql = "SELECT config_sequence FROM provider_configs WHERE id = ?";
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, configRowId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("config_sequence");
                }
            }
        }
        return 1; // Default if not found
    }
    
    /**
     * Get provider_config_id (row ID) from provider_configs table
     */
    public Integer getProviderConfigId(int applicationId, int configSequence) {
        LOGGER.info("[getProviderConfigId] ENTER: app=" + applicationId + ", seq=" + configSequence);
        
        String sql = "SELECT id FROM provider_configs WHERE application_id = ? AND config_sequence = ? LIMIT 1";
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            LOGGER.info("[getProviderConfigId] Connection obtained, executing query");
            stmt.setInt(1, applicationId);
            stmt.setInt(2, configSequence);
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    int configId = rs.getInt("id");
                    LOGGER.info("[getProviderConfigId] SUCCESS: Found id=" + configId + " for app=" + applicationId + ", seq=" + configSequence);
                    return configId;
                } else {
                    LOGGER.severe("[getProviderConfigId] FAILURE: No provider_config row found for app=" + applicationId + ", seq=" + configSequence);
                    return null;
                }
            }
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "[getProviderConfigId] EXCEPTION for app=" + applicationId + ", seq=" + configSequence, e);
        }
        LOGGER.severe("[getProviderConfigId] EXIT: Returning NULL (catch block)");
        return null;
    }
    
    // ========== Per-Application Polling Configuration & Statistics ==========
    
    /**
     * Get polling configuration for a specific application
     */
    public static AppPollingConfig getAppPollingConfig(int applicationId) throws SQLException {
        String sql = "SELECT application_id, enabled, poll_interval_seconds, max_events_per_poll " +
                     "FROM app_polling_configs WHERE application_id = ?";
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return new AppPollingConfig(
                        rs.getInt("application_id"),
                        rs.getBoolean("enabled"),
                        rs.getInt("poll_interval_seconds"),
                        rs.getInt("max_events_per_poll")
                    );
                }
            }
        }
        return null;
    }
    
    /**
     * Save or update polling configuration for an application
     */
    public static void saveAppPollingConfig(int applicationId, boolean enabled, int pollIntervalSeconds, int maxEventsPerPoll) throws SQLException {
        String sql = "INSERT INTO app_polling_configs (application_id, enabled, poll_interval_seconds, max_events_per_poll) " +
                     "VALUES (?, ?, ?, ?) " +
                     "ON DUPLICATE KEY UPDATE enabled = VALUES(enabled), poll_interval_seconds = VALUES(poll_interval_seconds), " +
                     "max_events_per_poll = VALUES(max_events_per_poll), updated_at = CURRENT_TIMESTAMP";
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setBoolean(2, enabled);
            stmt.setInt(3, pollIntervalSeconds);
            stmt.setInt(4, maxEventsPerPoll);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Record start of a poll (atomic increment of total_polls, update last_poll_at)
     */
    public static void recordPollStart(int applicationId) throws SQLException {
        String sql = "INSERT INTO poll_stats (application_id, total_polls, last_poll_at) " +
                     "VALUES (?, 1, NOW()) " +
                     "ON DUPLICATE KEY UPDATE total_polls = total_polls + 1, last_poll_at = NOW()";
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Record successful poll (atomic increment of successful_polls, update last_success_at)
     */
    public static void recordPollSuccess(int applicationId) throws SQLException {
        String sql = "INSERT INTO poll_stats (application_id, successful_polls, last_success_at) " +
                     "VALUES (?, 1, NOW()) " +
                     "ON DUPLICATE KEY UPDATE successful_polls = successful_polls + 1, last_success_at = NOW()";
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Record failed poll (atomic increment of failed_polls, save error message)
     */
    public static void recordPollFailure(int applicationId, String errorMessage) throws SQLException {
        String sql = "INSERT INTO poll_stats (application_id, failed_polls, last_error, updated_at) " +
                     "VALUES (?, 1, ?, NOW()) " +
                     "ON DUPLICATE KEY UPDATE failed_polls = failed_polls + 1, last_error = VALUES(last_error), updated_at = NOW()";
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setString(2, errorMessage != null && errorMessage.length() > 1000 ? 
                           errorMessage.substring(0, 1000) : errorMessage);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Get poll statistics for a specific application
     * Aggregates stats from all configs for this application
     */
    public static PollStats getPollStats(int applicationId) throws SQLException {
        String sql = "SELECT " +
                     "SUM(total_polls) AS total_polls, " +
                     "SUM(successful_polls) AS successful_polls, " +
                     "SUM(failed_polls) AS failed_polls, " +
                     "MAX(last_poll_at) AS last_poll_at, " +
                     "MAX(last_success_at) AS last_success_at, " +
                     "(SELECT last_error FROM config_poll_stats WHERE application_id = ? AND last_error IS NOT NULL ORDER BY updated_at DESC LIMIT 1) AS last_error " +
                     "FROM config_poll_stats WHERE application_id = ?";
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setInt(2, applicationId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    long totalPolls = rs.getLong("total_polls");
                    // Only return stats if data exists
                    if (totalPolls > 0 || rs.getTimestamp("last_poll_at") != null) {
                        return new PollStats(
                            applicationId,
                            totalPolls,
                            rs.getLong("successful_polls"),
                            rs.getLong("failed_polls"),
                            rs.getTimestamp("last_poll_at"),
                            rs.getTimestamp("last_success_at"),
                            rs.getString("last_error")
                        );
                    }
                }
            }
        }
        // Return empty stats if not found
        return new PollStats(applicationId, 0, 0, 0, null, null, null);
    }
    
    // ==================================================================================
    // PER-CONFIGURATION POLL TRACKING METHODS (New in v2.0)
    // ==================================================================================
    
    /**
     * Get all config rows with their IDs for an application.
     * Returns list of maps where each map represents one logical config (e.g., Config 1, Config 2).
     * 
     * Handles two config storage patterns:
     * 1. Numbered keys: domain_1, api_token_1 (one config), domain_2, api_token_2 (another config)
     * 2. Multiple rows: Each row is a separate config
     * 
     * Special keys in returned maps: _row_id, _config_num, _first_row_id
     * 
     * @param applicationId Application ID
     * @return List of config maps, each representing one logical configuration
     */
    public List<Map<String, Object>> getApplicationConfigRowsWithIds(int applicationId) {
        List<Map<String, Object>> configs = new ArrayList<>();
        String sql = "SELECT id, config_key, config_value " +
                     "FROM provider_configs WHERE application_id = ? ORDER BY id";
        
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            try (ResultSet rs = stmt.executeQuery()) {
                // Read all config rows into a map
                Map<Integer, Integer> configNumToFirstRowId = new HashMap<>();
                Map<Integer, Map<String, String>> groupedConfigs = new HashMap<>();
                
                while (rs.next()) {
                    int rowId = rs.getInt("id");
                    String key = rs.getString("config_key");
                    String value = rs.getString("config_value");
                    
                    // Skip internal metadata keys
                    if (key.startsWith("config_row_id_")) {
                        continue;
                    }
                    
                    // Extract config number from key suffix (e.g., domain_1 -> 1, api_key_2 -> 2)
                    Integer configNum = extractConfigNumber(key);
                    
                    if (configNum != null) {
                        // Numbered key pattern (domain_1, api_token_1, etc.)
                        groupedConfigs.putIfAbsent(configNum, new HashMap<>());
                        
                        // Track first row ID for this config number
                        if (!configNumToFirstRowId.containsKey(configNum)) {
                            configNumToFirstRowId.put(configNum, rowId);
                        }
                        
                        // Remove suffix from key (domain_1 -> domain, api_token_1 -> api_token)
                        String baseKey = key.replaceAll("_\\d+$", "");
                        groupedConfigs.get(configNum).put(baseKey, value);
                    }
                }
                
                // Convert grouped configs to list of maps
                for (Map.Entry<Integer, Map<String, String>> entry : groupedConfigs.entrySet()) {
                    Integer configNum = entry.getKey();
                    Map<String, String> configValues = entry.getValue();
                    
                    if (!configValues.isEmpty()) {
                        Map<String, Object> configMap = new HashMap<>(configValues);
                        configMap.put("_config_num", configNum);
                        configMap.put("_row_id", configNumToFirstRowId.get(configNum));
                        configMap.put("_first_row_id", configNumToFirstRowId.get(configNum));
                        configs.add(configMap);
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Error loading config rows with IDs: " + e.getMessage());
            e.printStackTrace();
        }
        
        // Sort by config number
        configs.sort((a, b) -> {
            Integer numA = (Integer) a.get("_config_num");
            Integer numB = (Integer) b.get("_config_num");
            return numA != null && numB != null ? numA.compareTo(numB) : 0;
        });
        
        return configs;
    }
    
    /**
     * Extract config number from key suffix (e.g., domain_1 -> 1, api_token_2 -> 2)
     * 
     * @param key Config key
     * @return Config number, or null if no number found
     */
    private Integer extractConfigNumber(String key) {
        if (key == null) return null;
        
        // Match _N at the end of the key
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("_(\\d+)$");
        java.util.regex.Matcher matcher = pattern.matcher(key);
        
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
    
    /**
     * Record config-level poll start
     * Creates or updates config_poll_stats record with incremented total_polls and updated last_poll_at
     * 
     * @param applicationId Application ID
     * @param configRowId Config row ID from provider_configs.id
     * @param configIdentifier Human-readable identifier (e.g., "Config 1", "dev.okta.com")
     * @throws SQLException If database error occurs
     */
    public static void recordConfigPollStart(int applicationId, int configRowId, String configIdentifier) throws SQLException {
        String sql = "INSERT INTO config_poll_stats (application_id, config_row_id, config_identifier, total_polls, last_poll_at) " +
                     "VALUES (?, ?, ?, 1, NOW()) " +
                     "ON DUPLICATE KEY UPDATE total_polls = total_polls + 1, last_poll_at = NOW()";
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setInt(2, configRowId);
            stmt.setString(3, configIdentifier);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Record config-level poll success
     * Increments successful_polls, updates last_success_at, clears last_error
     * 
     * @param applicationId Application ID
     * @param configRowId Config row ID from provider_configs.id
     * @throws SQLException If database error occurs
     */
    public static void recordConfigPollSuccess(int applicationId, int configRowId) throws SQLException {
        String sql = "INSERT INTO config_poll_stats (application_id, config_row_id, successful_polls, last_success_at) " +
                     "VALUES (?, ?, 1, NOW()) " +
                     "ON DUPLICATE KEY UPDATE successful_polls = successful_polls + 1, last_success_at = NOW(), last_error = NULL";
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setInt(2, configRowId);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Record config-level poll failure
     * Increments failed_polls, saves error message (truncated to 1000 chars if needed)
     * 
     * @param applicationId Application ID
     * @param configRowId Config row ID from provider_configs.id
     * @param errorMessage Error message describing the failure
     * @throws SQLException If database error occurs
     */
    public static void recordConfigPollFailure(int applicationId, int configRowId, String errorMessage) throws SQLException {
        String sql = "INSERT INTO config_poll_stats (application_id, config_row_id, failed_polls, last_error, updated_at) " +
                     "VALUES (?, ?, 1, ?, NOW()) " +
                     "ON DUPLICATE KEY UPDATE failed_polls = failed_polls + 1, last_error = VALUES(last_error), updated_at = NOW()";
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            stmt.setInt(2, configRowId);
            stmt.setString(3, errorMessage != null && errorMessage.length() > 1000 ? 
                           errorMessage.substring(0, 1000) : errorMessage);
            stmt.executeUpdate();
        }
    }
    
    /**
     * Get config-level statistics for an application
     * Returns list of ConfigPollStats objects, one for each config row
     * 
     * @param applicationId Application ID
     * @return List of ConfigPollStats for this application, empty list if none found
     * @throws SQLException If database error occurs
     */
    public static List<ConfigPollStats> getConfigPollStats(int applicationId) throws SQLException {
        List<ConfigPollStats> statsList = new ArrayList<>();
        String sql = "SELECT id, config_row_id, config_identifier, total_polls, successful_polls, failed_polls, " +
                     "last_poll_at, last_success_at, last_error " +
                     "FROM config_poll_stats WHERE application_id = ? ORDER BY config_row_id";
        
        try (Connection conn = getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, applicationId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    statsList.add(new ConfigPollStats(
                        rs.getInt("id"),
                        applicationId,
                        rs.getInt("config_row_id"),
                        rs.getString("config_identifier"),
                        rs.getLong("total_polls"),
                        rs.getLong("successful_polls"),
                        rs.getLong("failed_polls"),
                        rs.getTimestamp("last_poll_at"),
                        rs.getTimestamp("last_success_at"),
                        rs.getString("last_error")
                    ));
                }
            }
        }
        return statsList;
    }
    
    // ==============================================
    // v2.2: Incremental Sync Support Methods
    // ==============================================
    
    /**
     * Get last sync time for a specific config row
     * Used to implement incremental event syncing
     */
    public static java.sql.Timestamp getLastSyncTime(int configRowId) throws SQLException {
        String sql = "SELECT last_sync_time FROM provider_configs WHERE id = ?";
        
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        
        try {
            conn = getInstance().getConnection();
            stmt = conn.prepareStatement(sql);
            stmt.setInt(1, configRowId);
            rs = stmt.executeQuery();
            
            if (rs.next()) {
                return rs.getTimestamp("last_sync_time");
            }
            return null;
        } finally {
            getInstance().close(rs, stmt, conn);
        }
    }
    
    /**
     * Update last sync time for a specific config row
     * Called after successfully processing events
     */
    public static void updateLastSyncTime(int configRowId, java.sql.Timestamp syncTime) throws SQLException {
        String sql = "UPDATE provider_configs SET last_sync_time = ?, updated_at = NOW() WHERE id = ?";
        
        Connection conn = null;
        PreparedStatement stmt = null;
        
        try {
            conn = getInstance().getConnection();
            stmt = conn.prepareStatement(sql);
            stmt.setTimestamp(1, syncTime);
            stmt.setInt(2, configRowId);
            stmt.executeUpdate();
        } finally {
            getInstance().close(null, stmt, conn);
        }
    }
    
    /**
     * Get last sync time for an application (oldest across all configs)
     * Useful for dashboard displays
     */
    public static java.sql.Timestamp getApplicationLastSyncTime(int applicationId) throws SQLException {
        String sql = "SELECT MIN(last_sync_time) as oldest_sync " +
                     "FROM provider_configs WHERE application_id = ?";
        
        Connection conn = null;
        PreparedStatement stmt = null;
        ResultSet rs = null;
        
        try {
            conn = getInstance().getConnection();
            stmt = conn.prepareStatement(sql);
            stmt.setInt(1, applicationId);
            rs = stmt.executeQuery();
            
            if (rs.next()) {
                return rs.getTimestamp("oldest_sync");
            }
            return null;
        } finally {
            getInstance().close(rs, stmt, conn);
        }
    }
    
    /**
     * Format timestamp for provider API (ISO 8601 format)
     * Converts SQL Timestamp to "2025-11-13T10:30:00.000Z" format
     */
    public static String formatTimestampForAPI(java.sql.Timestamp timestamp) {
        if (timestamp == null) {
            return null;
        }
        java.time.Instant instant = timestamp.toInstant();
        return instant.toString(); // Returns: 2025-11-13T10:30:00.000Z
    }
}

