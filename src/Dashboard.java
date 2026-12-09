import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.sql.*;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Main Application Frame:
 * - Blue & White modern sidebar navigation
 * - Live ESP32 serial connection badge
 * - Dashboard KPI cards + Recent Bookings table
 * - Hosts MovieManagement, Booking, RFIDManager, TicketGenerator, and ReportManager
 */
public class Dashboard extends JFrame implements SerialCommunication.SerialListener {

    private final String adminUsername;
    private final String adminFullName;
    private final SerialCommunication serial = new SerialCommunication();

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel contentArea = new JPanel(cardLayout);
    private final Map<String, JButton> navButtons = new LinkedHashMap<>();

    // Top bar status
    private final JLabel lblEsp32Status = new JLabel("ESP32: Checking...");

    // Dashboard KPI labels
    private final JLabel lblTotalMovies = new JLabel("0");
    private final JLabel lblTotalBookings = new JLabel("0");
    private final JLabel lblAvailableSeats = new JLabel("0");
    private final JLabel lblRegisteredCards = new JLabel("0");
    private final DefaultTableModel recentBookingsModel;

    // Sub-modules
    private final MovieManagement moviePanel;
    private final Booking bookingPanel;
    private final RFIDManager rfidPanel;
    private final TicketGenerator ticketPanel;
    private final ReportManager reportPanel;

    public Dashboard(String adminUsername, String adminFullName) {
        this.adminUsername = adminUsername;
        this.adminFullName = adminFullName;
        this.serial.addListener(this);

        setTitle("Smart Movie Ticket Booking System (RFID + Java + MySQL)");
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(1280, 780);
        setMinimumSize(new Dimension(1120, 680));
        setLocationRelativeTo(null);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                serial.disconnect();
                dispose();
                System.exit(0);
            }
        });

        // Build Dashboard Home Panel
        recentBookingsModel = new DefaultTableModel(
                new String[]{"Booking ID", "Customer", "Movie", "Show Time", "Seats", "RFID UID", "Status", "Amount (Rs)", "Date"}, 0) {
            @Override
            public boolean isCellEditable(int r, int c) {
                return false;
            }
        };
        JPanel homePanel = buildDashboardHome();

        // Build Sub-modules
        ticketPanel = new TicketGenerator();
        reportPanel = new ReportManager();
        moviePanel = new MovieManagement(this::refreshAllModules);
        rfidPanel = new RFIDManager(serial, this::refreshAllModules);
        bookingPanel = new Booking(serial, this::refreshAllModules, bookingId -> {
            ticketPanel.loadBookings(bookingId);
            switchPage("TICKETS");
        });

        contentArea.add(homePanel, "HOME");
        contentArea.add(moviePanel, "MOVIES");
        contentArea.add(bookingPanel, "BOOKING");
        contentArea.add(rfidPanel, "RFID");
        contentArea.add(ticketPanel, "TICKETS");
        contentArea.add(reportPanel, "REPORTS");

        JPanel root = new JPanel(new BorderLayout());
        root.add(buildSidebar(), BorderLayout.WEST);

        JPanel rightWrapper = new JPanel(new BorderLayout());
        rightWrapper.add(buildTopBar(), BorderLayout.NORTH);
        rightWrapper.add(contentArea, BorderLayout.CENTER);
        root.add(rightWrapper, BorderLayout.CENTER);

        setContentPane(root);
        switchPage("HOME");
        loadDashboardOverview();

        // Attempt auto-connect to ESP32 on startup if a COM port is present
        SwingUtilities.invokeLater(() -> {
            String detected = SerialCommunication.autoDetectEsp32Port();
            if (detected != null) {
                serial.connect(detected);
            } else {
                lblEsp32Status.setText("ESP32: Not Plugged In (Demo Simulate Available)");
                lblEsp32Status.setForeground(Theme.WARNING_AMBER);
            }
        });
    }

    private JPanel buildSidebar() {
        JPanel sidebar = new JPanel();
        sidebar.setBackground(Theme.SIDEBAR_BG);
        sidebar.setPreferredSize(new Dimension(235, 0));
        sidebar.setLayout(new BoxLayout(sidebar, BoxLayout.Y_AXIS));
        sidebar.setBorder(BorderFactory.createEmptyBorder(20, 14, 20, 14));

        JLabel appBrand = new JLabel("<html><b>SMART CINEMA</b><br><span style='font-size:10px;color:#90CAF9;'>RFID Ticket System</span></html>");
        appBrand.setFont(new Font("Segoe UI", Font.BOLD, 17));
        appBrand.setForeground(Color.WHITE);
        appBrand.setAlignmentX(Component.LEFT_ALIGNMENT);
        appBrand.setBorder(BorderFactory.createEmptyBorder(4, 10, 20, 10));
        sidebar.add(appBrand);

        addNavButton(sidebar, "HOME", "Dashboard");
        addNavButton(sidebar, "MOVIES", "Movie Management");
        addNavButton(sidebar, "BOOKING", "Book Ticket (RFID)");
        addNavButton(sidebar, "RFID", "RFID & ESP32 Setup");
        addNavButton(sidebar, "TICKETS", "Digital Tickets");
        addNavButton(sidebar, "REPORTS", "Reports & Sales");

        sidebar.add(Box.createVerticalGlue());

        JButton logoutBtn = Theme.createDangerButton("Logout");
        logoutBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        logoutBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        logoutBtn.addActionListener(e -> logout());
        sidebar.add(logoutBtn);

        return sidebar;
    }

    private void addNavButton(JPanel sidebar, String key, String label) {
        JButton btn = new JButton(label);
        btn.setFont(Theme.FONT_BODY_BOLD);
        btn.setForeground(Color.WHITE);
        btn.setBackground(Theme.SIDEBAR_BG);
        btn.setHorizontalAlignment(SwingConstants.LEFT);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setOpaque(true);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setBorder(BorderFactory.createEmptyBorder(11, 14, 11, 14));
        btn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        btn.setAlignmentX(Component.LEFT_ALIGNMENT);
        btn.addActionListener(e -> switchPage(key));

        navButtons.put(key, btn);
        sidebar.add(btn);
        sidebar.add(Box.createVerticalStrut(6));
    }

    private JPanel buildTopBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(Color.WHITE);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.CARD_BORDER),
                BorderFactory.createEmptyBorder(10, 18, 10, 18)
        ));

        JLabel welcome = new JLabel("Welcome, " + adminFullName + " (" + adminUsername + ")");
        welcome.setFont(Theme.FONT_BODY_BOLD);
        welcome.setForeground(Theme.TEXT_DARK);
        bar.add(welcome, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        right.setBackground(Color.WHITE);

        lblEsp32Status.setFont(Theme.FONT_BODY_BOLD);
        lblEsp32Status.setForeground(Theme.TEXT_MUTED);
        right.add(lblEsp32Status);

        JButton setupSerialBtn = Theme.createOutlineButton("ESP32 Setup");
        setupSerialBtn.addActionListener(e -> switchPage("RFID"));
        right.add(setupSerialBtn);

        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private JPanel buildDashboardHome() {
        JPanel home = new JPanel(new BorderLayout(16, 16));
        home.setBackground(Theme.LIGHT_BLUE_BG);
        home.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setOpaque(false);
        JLabel title = new JLabel("Dashboard Overview");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.TEXT_DARK);
        hdr.add(title, BorderLayout.WEST);

        JButton refreshBtn = Theme.createOutlineButton("Refresh Stats");
        refreshBtn.addActionListener(e -> loadDashboardOverview());
        hdr.add(refreshBtn, BorderLayout.EAST);
        home.add(hdr, BorderLayout.NORTH);

        // 4 KPI Cards
        JPanel kpiRow = new JPanel(new GridLayout(1, 4, 14, 14));
        kpiRow.setOpaque(false);
        kpiRow.add(createKpiCard("Total Movies", lblTotalMovies, Theme.PRIMARY_BLUE));
        kpiRow.add(createKpiCard("Total Bookings", lblTotalBookings, Theme.SUCCESS_GREEN));
        kpiRow.add(createKpiCard("Available Seats", lblAvailableSeats, Theme.ACCENT_BLUE));
        kpiRow.add(createKpiCard("Registered RFID Cards", lblRegisteredCards, new Color(106, 27, 154)));

        // Quick Start Banner
        JPanel quickInfo = Theme.createCardPanel();
        quickInfo.setLayout(new BorderLayout(12, 6));
        JLabel infoTitle = new JLabel("Quick Workflow Guide (Laptop Screen Output)");
        infoTitle.setFont(Theme.FONT_SUBTITLE);
        infoTitle.setForeground(Theme.PRIMARY_BLUE);
        JLabel infoBody = new JLabel("<html>1. Manage movies in <b>Movie Management</b>. &nbsp; "
                + "2. Register/link RFID cards (<code>09 AF 00 07</code> / <code>A2 30 24 07</code>) in <b>RFID &amp; ESP32 Setup</b>. &nbsp; "
                + "3. Select seats &amp; tap RFID card in <b>Book Ticket (RFID)</b> to confirm and print/save PDF!</html>");
        infoBody.setFont(Theme.FONT_BODY);
        infoBody.setForeground(Theme.TEXT_DARK);
        quickInfo.add(infoTitle, BorderLayout.NORTH);
        quickInfo.add(infoBody, BorderLayout.CENTER);

        // Recent Bookings Table Card
        JPanel tableCard = Theme.createCardPanel();
        tableCard.setLayout(new BorderLayout(10, 10));
        JLabel tblLbl = new JLabel("Recent Bookings");
        tblLbl.setFont(Theme.FONT_SUBTITLE);
        tblLbl.setForeground(Theme.TEXT_DARK);
        tableCard.add(tblLbl, BorderLayout.NORTH);

        JTable recentTable = new JTable(recentBookingsModel);
        Theme.styleTable(recentTable);
        tableCard.add(new JScrollPane(recentTable), BorderLayout.CENTER);

        JPanel center = new JPanel(new BorderLayout(14, 14));
        center.setOpaque(false);
        JPanel topGroup = new JPanel(new BorderLayout(14, 14));
        topGroup.setOpaque(false);
        topGroup.add(kpiRow, BorderLayout.NORTH);
        topGroup.add(quickInfo, BorderLayout.SOUTH);

        center.add(topGroup, BorderLayout.NORTH);
        center.add(tableCard, BorderLayout.CENTER);
        home.add(center, BorderLayout.CENTER);

        return home;
    }

    private JPanel createKpiCard(String title, JLabel valLabel, Color accent) {
        JPanel card = Theme.createCardPanel();
        card.setLayout(new BorderLayout(6, 8));
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 4, 0, 0, accent),
                BorderFactory.createEmptyBorder(14, 16, 14, 16)
        ));
        JLabel t = new JLabel(title);
        t.setFont(Theme.FONT_BODY_BOLD);
        t.setForeground(Theme.TEXT_MUTED);
        valLabel.setFont(Theme.FONT_KPI);
        valLabel.setForeground(Theme.TEXT_DARK);
        card.add(t, BorderLayout.NORTH);
        card.add(valLabel, BorderLayout.CENTER);
        return card;
    }

    public void switchPage(String key) {
        for (Map.Entry<String, JButton> entry : navButtons.entrySet()) {
            boolean active = entry.getKey().equals(key);
            entry.getValue().setBackground(active ? Theme.SIDEBAR_ACTIVE : Theme.SIDEBAR_BG);
        }
        cardLayout.show(contentArea, key);

        if ("HOME".equals(key)) loadDashboardOverview();
        else if ("MOVIES".equals(key)) moviePanel.loadMovies();
        else if ("BOOKING".equals(key)) bookingPanel.reloadAll();
        else if ("RFID".equals(key)) rfidPanel.loadData();
        else if ("TICKETS".equals(key)) ticketPanel.loadBookings(null);
        else if ("REPORTS".equals(key)) reportPanel.loadAllReports();
    }

    private void refreshAllModules() {
        loadDashboardOverview();
        bookingPanel.reloadAll();
        rfidPanel.loadData();
        ticketPanel.loadBookings(null);
        reportPanel.loadAllReports();
    }

    public void loadDashboardOverview() {
        try (Connection conn = DatabaseConnection.getConnection()) {
            lblTotalMovies.setText(String.valueOf(queryCount(conn, "SELECT COUNT(*) FROM movies WHERE is_active = 1")));
            lblTotalBookings.setText(String.valueOf(queryCount(conn, "SELECT COUNT(*) FROM bookings WHERE booking_status = 'CONFIRMED'")));
            lblAvailableSeats.setText(String.valueOf(queryCount(conn, "SELECT COUNT(*) FROM seats WHERE status = 'AVAILABLE'")));
            lblRegisteredCards.setText(String.valueOf(queryCount(conn, "SELECT COUNT(*) FROM rfid_cards")));

            recentBookingsModel.setRowCount(0);
            String sql = "SELECT b.booking_id, c.full_name, m.movie_name, s.show_time, b.seat_numbers, "
                    + "b.rfid_uid, b.booking_status, b.total_amount, b.booking_date "
                    + "FROM bookings b "
                    + "JOIN customers c ON b.customer_id = c.customer_id "
                    + "JOIN movies m ON b.movie_id = m.movie_id "
                    + "JOIN shows s ON b.show_id = s.show_id "
                    + "ORDER BY b.booking_date DESC LIMIT 15";
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(sql)) {
                while (rs.next()) {
                    recentBookingsModel.addRow(new Object[]{
                            rs.getString("booking_id"),
                            rs.getString("full_name"),
                            rs.getString("movie_name"),
                            rs.getString("show_time"),
                            rs.getString("seat_numbers"),
                            rs.getString("rfid_uid") != null ? rs.getString("rfid_uid") : "-",
                            rs.getString("booking_status"),
                            String.format("%.2f", rs.getDouble("total_amount")),
                            rs.getTimestamp("booking_date")
                    });
                }
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error refreshing dashboard: " + ex.getMessage());
        }
    }

    private int queryCount(Connection conn, String sql) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private void logout() {
        int res = JOptionPane.showConfirmDialog(this, "Are you sure you want to logout?",
                "Confirm Logout", JOptionPane.YES_NO_OPTION);
        if (res == JOptionPane.YES_OPTION) {
            serial.disconnect();
            dispose();
            SwingUtilities.invokeLater(() -> new Login().setVisible(true));
        }
    }

    @Override
    public void onUidScanned(String uid, boolean simulated) {
        // Optional subtle status update in top bar when any card is scanned
        lblEsp32Status.setText((simulated ? "Demo Scan: " : "ESP32 Scan: ") + uid);
        lblEsp32Status.setForeground(Theme.PRIMARY_BLUE);
    }

    @Override
    public void onConnectionChanged(boolean connected, String portName, String message) {
        if (connected) {
            lblEsp32Status.setText("ESP32: Connected (" + portName + ")");
            lblEsp32Status.setForeground(Theme.SUCCESS_GREEN);
        } else {
            lblEsp32Status.setText("ESP32: Disconnected");
            lblEsp32Status.setForeground(Theme.DANGER_RED);
        }
    }

    @Override
    public void onSerialLog(String message) {
    }
}
