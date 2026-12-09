import javax.swing.*;
import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Admin Login Window with PBKDF2 password verification and DB configuration dialog.
 */
public class Login extends JFrame {
    private final JTextField usernameField = new JTextField(20);
    private final JPasswordField passwordField = new JPasswordField(20);
    private final JCheckBox showPasswordCheck = new JCheckBox("Show password");
    private final JLabel statusLabel = new JLabel(" ");

    public Login() {
        setTitle("Smart Movie Ticket Booking System - Admin Login");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(860, 520);
        setLocationRelativeTo(null);
        setResizable(false);

        JPanel root = new JPanel(new GridLayout(1, 2));

        // Left Brand Panel (Deep Blue)
        JPanel brandPanel = new JPanel();
        brandPanel.setBackground(Theme.SIDEBAR_BG);
        brandPanel.setLayout(new BoxLayout(brandPanel, BoxLayout.Y_AXIS));
        brandPanel.setBorder(BorderFactory.createEmptyBorder(48, 38, 48, 38));

        JLabel badge = new JLabel("ESP32 + RC522 RFID + MYSQL");
        badge.setFont(new Font("Segoe UI", Font.BOLD, 11));
        badge.setForeground(new Color(144, 202, 249));
        badge.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel title = new JLabel("<html>Smart Movie Ticket<br>Booking System</html>");
        title.setFont(new Font("Segoe UI", Font.BOLD, 28));
        title.setForeground(Color.WHITE);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel desc = new JLabel("<html><br>Final-Year Java Full-Stack &amp; IoT Project.<br><br>"
                + "&bull; Interactive Seat Selection &amp; Showtimes<br>"
                + "&bull; Real-Time ESP32 RC522 Serial RFID Verification<br>"
                + "&bull; Atomic MySQL Transactions &amp; PDF Tickets<br>"
                + "&bull; Live Sales &amp; Booking Reports</html>");
        desc.setFont(Theme.FONT_BODY);
        desc.setForeground(new Color(210, 226, 245));
        desc.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel demoHint = new JLabel("<html><br><b>Demo Admin Login:</b><br>Username: <code>admin</code> &nbsp;|&nbsp; Password: <code>admin123</code></html>");
        demoHint.setFont(Theme.FONT_SMALL);
        demoHint.setForeground(new Color(187, 222, 251));
        demoHint.setAlignmentX(Component.LEFT_ALIGNMENT);

        brandPanel.add(badge);
        brandPanel.add(Box.createVerticalStrut(12));
        brandPanel.add(title);
        brandPanel.add(Box.createVerticalStrut(12));
        brandPanel.add(desc);
        brandPanel.add(Box.createVerticalGlue());
        brandPanel.add(demoHint);

        // Right Login Form Panel (White)
        JPanel formPanel = new JPanel(new GridBagLayout());
        formPanel.setBackground(Color.WHITE);
        formPanel.setBorder(BorderFactory.createEmptyBorder(36, 40, 36, 40));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 0, 6, 0);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.gridx = 0;
        gbc.weightx = 1.0;

        JLabel loginHeader = new JLabel("Admin Sign In");
        loginHeader.setFont(Theme.FONT_TITLE);
        loginHeader.setForeground(Theme.TEXT_DARK);
        gbc.gridy = 0;
        formPanel.add(loginHeader, gbc);

        JLabel sub = new JLabel("Sign in to manage movies, RFID cards, and ticket bookings");
        sub.setFont(Theme.FONT_SMALL);
        sub.setForeground(Theme.TEXT_MUTED);
        gbc.gridy = 1;
        gbc.insets = new Insets(0, 0, 18, 0);
        formPanel.add(sub, gbc);

        gbc.insets = new Insets(4, 0, 4, 0);
        JLabel userLbl = new JLabel("Username");
        userLbl.setFont(Theme.FONT_BODY_BOLD);
        userLbl.setForeground(Theme.TEXT_DARK);
        gbc.gridy = 2;
        formPanel.add(userLbl, gbc);

        usernameField.setText("admin");
        usernameField.setPreferredSize(new Dimension(260, 36));
        gbc.gridy = 3;
        formPanel.add(usernameField, gbc);

        JLabel passLbl = new JLabel("Password");
        passLbl.setFont(Theme.FONT_BODY_BOLD);
        passLbl.setForeground(Theme.TEXT_DARK);
        gbc.gridy = 4;
        gbc.insets = new Insets(10, 0, 4, 0);
        formPanel.add(passLbl, gbc);

        passwordField.setText("admin123");
        passwordField.setPreferredSize(new Dimension(260, 36));
        gbc.gridy = 5;
        gbc.insets = new Insets(4, 0, 4, 0);
        formPanel.add(passwordField, gbc);

        showPasswordCheck.setBackground(Color.WHITE);
        showPasswordCheck.setFont(Theme.FONT_SMALL);
        char defaultEcho = passwordField.getEchoChar();
        showPasswordCheck.addActionListener(e ->
                passwordField.setEchoChar(showPasswordCheck.isSelected() ? (char) 0 : defaultEcho));
        gbc.gridy = 6;
        formPanel.add(showPasswordCheck, gbc);

        statusLabel.setFont(Theme.FONT_SMALL);
        statusLabel.setForeground(Theme.DANGER_RED);
        gbc.gridy = 7;
        formPanel.add(statusLabel, gbc);

        JButton loginBtn = Theme.createPrimaryButton("Login to Dashboard");
        loginBtn.setPreferredSize(new Dimension(260, 40));
        loginBtn.addActionListener(e -> attemptLogin());
        gbc.gridy = 8;
        gbc.insets = new Insets(10, 0, 8, 0);
        formPanel.add(loginBtn, gbc);

        JButton dbConfigBtn = Theme.createOutlineButton("Database Connection Settings");
        dbConfigBtn.addActionListener(e -> showDbConfigDialog(this));
        gbc.gridy = 9;
        gbc.insets = new Insets(4, 0, 0, 0);
        formPanel.add(dbConfigBtn, gbc);

        getRootPane().setDefaultButton(loginBtn);

        root.add(brandPanel);
        root.add(formPanel);
        setContentPane(root);
    }

    private void attemptLogin() {
        String username = usernameField.getText().trim();
        String password = new String(passwordField.getPassword());

        if (username.isEmpty() || password.isEmpty()) {
            statusLabel.setText("Please enter both username and password.");
            return;
        }

        statusLabel.setForeground(Theme.PRIMARY_BLUE);
        statusLabel.setText("Verifying credentials...");

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT admin_id, full_name, password_hash, role FROM admin WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String storedHash = rs.getString("password_hash");
                    if (PasswordUtil.verifyPassword(password, storedHash)) {
                        String fullName = rs.getString("full_name");
                        dispose();
                        SwingUtilities.invokeLater(() -> {
                            Dashboard dashboard = new Dashboard(username, fullName);
                            dashboard.setVisible(true);
                        });
                        return;
                    }
                }
                statusLabel.setForeground(Theme.DANGER_RED);
                statusLabel.setText("Invalid username or password.");
            }
        } catch (SQLException ex) {
            statusLabel.setForeground(Theme.DANGER_RED);
            statusLabel.setText("Database error: " + ex.getMessage());
            JOptionPane.showMessageDialog(this,
                    "Could not connect to MySQL database.\n\n" + ex.getMessage()
                    + "\n\nClick 'Database Connection Settings' to check host/user/password.",
                    "Database Connection Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    public static boolean showDbConfigDialog(Component parent) {
        JTextField hostF = new JTextField(AppConfig.get("db.host", "localhost"), 18);
        JTextField portF = new JTextField(AppConfig.get("db.port", "3306"), 18);
        JTextField dbF = new JTextField(AppConfig.get("db.name", "movie_ticket_db"), 18);
        JTextField userF = new JTextField(AppConfig.get("db.user", "root"), 18);
        JPasswordField passF = new JPasswordField(AppConfig.get("db.password", ""), 18);

        JPanel panel = new JPanel(new GridLayout(5, 2, 8, 8));
        panel.add(new JLabel("MySQL Host:")); panel.add(hostF);
        panel.add(new JLabel("MySQL Port:")); panel.add(portF);
        panel.add(new JLabel("Database Name:")); panel.add(dbF);
        panel.add(new JLabel("MySQL Username:")); panel.add(userF);
        panel.add(new JLabel("MySQL Password:")); panel.add(passF);

        int res = JOptionPane.showConfirmDialog(parent, panel,
                "MySQL Database Settings", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res == JOptionPane.OK_OPTION) {
            AppConfig.set("db.host", hostF.getText().trim());
            AppConfig.set("db.port", portF.getText().trim());
            AppConfig.set("db.name", dbF.getText().trim());
            AppConfig.set("db.user", userF.getText().trim());
            AppConfig.set("db.password", new String(passF.getPassword()));
            AppConfig.save();
            try {
                DatabaseConnection.initializeDatabase();
                JOptionPane.showMessageDialog(parent, "Connected and initialized movie_ticket_db successfully!",
                        "Database Ready", JOptionPane.INFORMATION_MESSAGE);
                return true;
            } catch (SQLException ex) {
                JOptionPane.showMessageDialog(parent, "Connection failed:\n" + ex.getMessage(),
                        "Connection Error", JOptionPane.ERROR_MESSAGE);
            }
        }
        return false;
    }
}
