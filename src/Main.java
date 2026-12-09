import javax.swing.*;
import java.sql.SQLException;

/**
 * Application Entry Point for Smart Movie Ticket Booking System Using RFID.
 */
public class Main {
    public static void main(String[] args) {
        Theme.applyLookAndFeel();
        AppConfig.load();

        SwingUtilities.invokeLater(() -> {
            try {
                DatabaseConnection.initializeDatabase();
                new Login().setVisible(true);
            } catch (SQLException ex) {
                int choice = JOptionPane.showConfirmDialog(
                        null,
                        "Could not connect to MySQL Server:\n" + ex.getMessage()
                        + "\n\nWould you like to configure MySQL connection settings now?",
                        "MySQL Startup Check",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE
                );
                if (choice == JOptionPane.YES_OPTION) {
                    Login.showDbConfigDialog(null);
                }
                // Still open Login so user can update DB settings and retry
                new Login().setVisible(true);
            }
        });
    }
}
