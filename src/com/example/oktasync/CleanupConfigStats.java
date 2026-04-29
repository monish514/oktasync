package com.example.oktasync;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * Utility to clean up invalid config_poll_stats records.
 * Removes records for Config 3 and higher which were created by the old grouping logic.
 */
public class CleanupConfigStats {
    
    public static void main(String[] args) {
        System.out.println("==============================================");
        System.out.println("Config Poll Stats Cleanup Utility");
        System.out.println("==============================================\n");
        
        try {
            // Show current state
            System.out.println("BEFORE CLEANUP:");
            showStats();
            
            // Delete invalid records
            System.out.println("\nCLEANING UP...");
            int deleted = deleteInvalidRecords();
            System.out.println("Deleted " + deleted + " invalid config_poll_stats records\n");
            
            // Show final state
            System.out.println("AFTER CLEANUP:");
            showStats();
            
            System.out.println("\n✓ Cleanup complete!");
            
        } catch (Exception e) {
            System.err.println("ERROR during cleanup: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    private static void showStats() throws Exception {
        String sql = "SELECT application_id, config_row_id, config_identifier, " +
                    "total_polls, successful_polls, failed_polls " +
                    "FROM config_poll_stats " +
                    "ORDER BY application_id, config_row_id";
        
        try (Connection conn = DatabaseConnection.getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            
            System.out.printf("%-8s %-12s %-20s %-12s %-12s %-12s%n",
                "APP_ID", "CONFIG_ROW", "IDENTIFIER", "TOTAL", "SUCCESS", "FAILED");
            System.out.println("--------------------------------------------------------------------------------");
            
            int count = 0;
            while (rs.next()) {
                System.out.printf("%-8d %-12d %-20s %-12d %-12d %-12d%n",
                    rs.getInt("application_id"),
                    rs.getInt("config_row_id"),
                    rs.getString("config_identifier"),
                    rs.getInt("total_polls"),
                    rs.getInt("successful_polls"),
                    rs.getInt("failed_polls"));
                count++;
            }
            
            System.out.println("Total records: " + count);
        }
    }
    
    private static int deleteInvalidRecords() throws Exception {
        // Delete any config_poll_stats records where the config_identifier
        // is NOT "Config 1" or "Config 2" (these are leftovers from old logic)
        String sql = "DELETE FROM config_poll_stats " +
                    "WHERE config_identifier NOT IN ('Config 1', 'Config 2')";
        
        try (Connection conn = DatabaseConnection.getInstance().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            int rowsDeleted = stmt.executeUpdate();
            return rowsDeleted;
        }
    }
}
