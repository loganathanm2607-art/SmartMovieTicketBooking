import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.sql.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * Movie Ticket Booking & RFID Verification Module:
 * - Movie & Show Time selection with Poster preview
 * - Interactive 40-seat (A1..E8) theatre seat map
 * - Atomic MySQL transaction to prevent duplicate seat bookings
 * - Real-time ESP32 + RC522 RFID card detection and verification
 */
public class Booking extends JPanel implements SerialCommunication.SerialListener {

    private final SerialCommunication serial;
    private final Runnable onDataChanged;
    private final Consumer<String> onOpenTicket;

    private final JComboBox<MovieItem> movieCombo = new JComboBox<>();
    private final JComboBox<ShowItem> showCombo = new JComboBox<>();
    private final JComboBox<RFIDManager.CustomerItem> customerCombo = new JComboBox<>();
    private final JComboBox<String> paymentMethodCombo = new JComboBox<>(new String[]{"RFID_WALLET", "CARD", "CASH", "UPI"});

    private final JLabel lblPoster = new JLabel("Poster", SwingConstants.CENTER);
    private final JLabel lblUnitPrice = new JLabel("Rs. 0.00");
    private final JLabel lblSelectedSeats = new JLabel("None");
    private final JLabel lblSeatCount = new JLabel("0");
    private final JLabel lblTotalPrice = new JLabel("Rs. 0.00");
    private final JLabel lblAvailableCount = new JLabel("40 / 40");

    private final JPanel seatGridPanel = new JPanel(new GridLayout(5, 8, 8, 8));
    private final Set<String> selectedSeats = new TreeSet<>();
    private final Map<String, JToggleButton> seatButtons = new LinkedHashMap<>();

    // RFID Verification Panel labels (displayed on laptop screen)
    private final JLabel lblRfidDetected = new JLabel("Idle - Select seats and click Confirm");
    private final JLabel lblCardUid = new JLabel("-");
    private final JLabel lblCustomerName = new JLabel("-");
    private final JLabel lblBookingStatus = new JLabel("-");
    private final JLabel lblVerifiedMovie = new JLabel("-");
    private final JLabel lblVerifiedSeats = new JLabel("-");
    private final JLabel lblBookingIdOut = new JLabel("-");

    private final JButton confirmBtn = Theme.createPrimaryButton("Confirm Booking & Scan RFID");
    private final JButton cancelWaitBtn = Theme.createOutlineButton("Cancel Scan");
    private final JButton viewTicketBtn = Theme.createSuccessButton("View / Print / Save PDF Ticket");

    private volatile boolean awaitingRfidScan = false;
    private String pendingBookingId = null;
    private String lastConfirmedBookingId = null;

    public Booking(SerialCommunication serial, Runnable onDataChanged, Consumer<String> onOpenTicket) {
        this.serial = serial;
        this.onDataChanged = onDataChanged;
        this.onOpenTicket = onOpenTicket;
        this.serial.addListener(this);

        setLayout(new BorderLayout(16, 16));
        setBackground(Theme.LIGHT_BLUE_BG);
        setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));

        // Top Bar
        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setOpaque(false);
        JLabel title = new JLabel("Movie Ticket Booking & RFID Verification");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.TEXT_DARK);
        topBar.add(title, BorderLayout.WEST);

        JButton refreshBtn = Theme.createOutlineButton("Refresh Movies & Seats");
        refreshBtn.addActionListener(e -> reloadAll());
        topBar.add(refreshBtn, BorderLayout.EAST);
        add(topBar, BorderLayout.NORTH);

        // Left Column: Movie / Show / Customer / Price Summary
        JPanel leftCard = Theme.createCardPanel();
        leftCard.setLayout(new BorderLayout(10, 12));
        leftCard.setPreferredSize(new Dimension(380, 0));

        JPanel posterWrap = new JPanel(new BorderLayout(10, 8));
        posterWrap.setBackground(Color.WHITE);
        lblPoster.setPreferredSize(new Dimension(110, 145));
        lblPoster.setBorder(BorderFactory.createLineBorder(Theme.CARD_BORDER));
        posterWrap.add(lblPoster, BorderLayout.WEST);

        JPanel selectionPanel = new JPanel(new GridLayout(6, 1, 4, 4));
        selectionPanel.setBackground(Color.WHITE);
        selectionPanel.add(makeBoldLabel("Select Movie:"));
        selectionPanel.add(movieCombo);
        selectionPanel.add(makeBoldLabel("Select Show Time:"));
        selectionPanel.add(showCombo);
        selectionPanel.add(makeBoldLabel("Customer (optional if paying via registered RFID):"));
        selectionPanel.add(customerCombo);
        posterWrap.add(selectionPanel, BorderLayout.CENTER);

        movieCombo.addActionListener(e -> onMovieSelected());
        showCombo.addActionListener(e -> loadSeatsForSelectedShow());

        JPanel summaryGrid = new JPanel(new GridLayout(6, 2, 8, 8));
        summaryGrid.setBackground(new Color(245, 249, 255));
        summaryGrid.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.CARD_BORDER),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)
        ));
        summaryGrid.add(makeBoldLabel("Payment Method:")); summaryGrid.add(paymentMethodCombo);
        summaryGrid.add(makeBoldLabel("Ticket Price (1 Seat):")); summaryGrid.add(lblUnitPrice);
        summaryGrid.add(makeBoldLabel("Available Seats:")); summaryGrid.add(lblAvailableCount);
        summaryGrid.add(makeBoldLabel("Selected Seat(s):")); summaryGrid.add(lblSelectedSeats);
        summaryGrid.add(makeBoldLabel("Number of Seats:")); summaryGrid.add(lblSeatCount);
        summaryGrid.add(makeBoldLabel("Total Payable:")); summaryGrid.add(lblTotalPrice);

        lblTotalPrice.setFont(Theme.FONT_SUBTITLE);
        lblTotalPrice.setForeground(Theme.PRIMARY_BLUE);

        JPanel actionBox = new JPanel(new GridLayout(3, 1, 8, 8));
        actionBox.setBackground(Color.WHITE);
        confirmBtn.setPreferredSize(new Dimension(0, 40));
        confirmBtn.addActionListener(e -> startRfidConfirmation());
        cancelWaitBtn.setEnabled(false);
        cancelWaitBtn.addActionListener(e -> cancelPendingScan());
        viewTicketBtn.setEnabled(false);
        viewTicketBtn.addActionListener(e -> {
            if (lastConfirmedBookingId != null && onOpenTicket != null) {
                onOpenTicket.accept(lastConfirmedBookingId);
            }
        });
        actionBox.add(confirmBtn);
        actionBox.add(cancelWaitBtn);
        actionBox.add(viewTicketBtn);

        leftCard.add(posterWrap, BorderLayout.NORTH);
        leftCard.add(summaryGrid, BorderLayout.CENTER);
        leftCard.add(actionBox, BorderLayout.SOUTH);

        // Right Column: Top = Seat Map, Bottom = Live RFID Scan & Verification Status
        JPanel rightCol = new JPanel(new BorderLayout(14, 14));
        rightCol.setOpaque(false);

        JPanel seatCard = Theme.createCardPanel();
        seatCard.setLayout(new BorderLayout(10, 10));

        JPanel seatHdr = new JPanel(new BorderLayout());
        seatHdr.setBackground(Color.WHITE);
        JLabel seatTitle = new JLabel("Select Seats (Screen This Way)");
        seatTitle.setFont(Theme.FONT_SUBTITLE);
        seatTitle.setForeground(Theme.TEXT_DARK);
        seatHdr.add(seatTitle, BorderLayout.WEST);

        JLabel legend = new JLabel("White = Available   |   Blue = Selected   |   Grey = Booked");
        legend.setFont(Theme.FONT_SMALL);
        legend.setForeground(Theme.TEXT_MUTED);
        seatHdr.add(legend, BorderLayout.EAST);

        JLabel screenBanner = new JLabel("CINEMA SCREEN", SwingConstants.CENTER);
        screenBanner.setOpaque(true);
        screenBanner.setBackground(new Color(225, 237, 252));
        screenBanner.setForeground(Theme.PRIMARY_BLUE);
        screenBanner.setFont(Theme.FONT_BODY_BOLD);
        screenBanner.setBorder(BorderFactory.createEmptyBorder(6, 0, 6, 0));

        seatGridPanel.setBackground(Color.WHITE);
        seatGridPanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel seatTop = new JPanel(new BorderLayout(6, 8));
        seatTop.setBackground(Color.WHITE);
        seatTop.add(seatHdr, BorderLayout.NORTH);
        seatTop.add(screenBanner, BorderLayout.SOUTH);

        seatCard.add(seatTop, BorderLayout.NORTH);
        seatCard.add(seatGridPanel, BorderLayout.CENTER);

        // RFID Verification Status Panel
        JPanel rfidCard = Theme.createCardPanel();
        rfidCard.setLayout(new BorderLayout(10, 10));

        JPanel rfidHdr = new JPanel(new BorderLayout());
        rfidHdr.setBackground(Color.WHITE);
        JLabel rfidTitle = new JLabel("RFID Scan & Booking Verification Output (Laptop Display)");
        rfidTitle.setFont(Theme.FONT_SUBTITLE);
        rfidTitle.setForeground(Theme.TEXT_DARK);
        rfidHdr.add(rfidTitle, BorderLayout.WEST);

        // Quick demo scan button inside Booking panel for convenient testing
        JPanel quickTest = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        quickTest.setBackground(Color.WHITE);
        JButton demoWhite = Theme.createOutlineButton("Scan White (" + AppConfig.get("rfid.white_card_uid", "09 AF 00 07") + ")");
        demoWhite.setFont(Theme.FONT_SMALL);
        demoWhite.addActionListener(e -> serial.simulateScan(AppConfig.get("rfid.white_card_uid", "09 AF 00 07")));
        JButton demoBlue = Theme.createOutlineButton("Scan Blue (" + AppConfig.get("rfid.blue_keychain_uid", "A2 30 24 07") + ")");
        demoBlue.setFont(Theme.FONT_SMALL);
        demoBlue.addActionListener(e -> serial.simulateScan(AppConfig.get("rfid.blue_keychain_uid", "A2 30 24 07")));
        quickTest.add(demoWhite);
        quickTest.add(demoBlue);
        rfidHdr.add(quickTest, BorderLayout.EAST);

        JPanel rfidDetails = new JPanel(new GridLayout(4, 4, 10, 8));
        rfidDetails.setBackground(new Color(248, 251, 255));
        rfidDetails.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        rfidDetails.add(makeBoldLabel("RFID Card Detected:")); rfidDetails.add(lblRfidDetected);
        rfidDetails.add(makeBoldLabel("Card UID:")); rfidDetails.add(lblCardUid);
        rfidDetails.add(makeBoldLabel("Customer Name:")); rfidDetails.add(lblCustomerName);
        rfidDetails.add(makeBoldLabel("Booking Status:")); rfidDetails.add(lblBookingStatus);
        rfidDetails.add(makeBoldLabel("Movie Name:")); rfidDetails.add(lblVerifiedMovie);
        rfidDetails.add(makeBoldLabel("Seat Number:")); rfidDetails.add(lblVerifiedSeats);
        rfidDetails.add(makeBoldLabel("Booking ID:")); rfidDetails.add(lblBookingIdOut);
        rfidDetails.add(makeBoldLabel("Serial Reader:"));
        JLabel portInfo = new JLabel(serial.isConnected() ? serial.getConnectedPortName() : "Ready (Connect ESP32 or Simulate)");
        rfidDetails.add(portInfo);

        rfidCard.add(rfidHdr, BorderLayout.NORTH);
        rfidCard.add(rfidDetails, BorderLayout.CENTER);

        rightCol.add(seatCard, BorderLayout.CENTER);
        rightCol.add(rfidCard, BorderLayout.SOUTH);

        add(leftCard, BorderLayout.WEST);
        add(rightCol, BorderLayout.CENTER);

        reloadAll();
    }

    private JLabel makeBoldLabel(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(Theme.FONT_BODY_BOLD);
        lbl.setForeground(Theme.TEXT_DARK);
        return lbl;
    }

    public void reloadAll() {
        loadMovies();
        loadCustomers();
    }

    private void loadMovies() {
        movieCombo.removeAllItems();
        try (Connection conn = DatabaseConnection.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT movie_id, movie_name, language, ticket_price, poster_path FROM movies WHERE is_active = 1 ORDER BY movie_id ASC")) {
            while (rs.next()) {
                movieCombo.addItem(new MovieItem(
                        rs.getInt("movie_id"),
                        rs.getString("movie_name"),
                        rs.getString("language"),
                        rs.getDouble("ticket_price"),
                        rs.getString("poster_path")
                ));
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error loading movies: " + ex.getMessage());
        }
        onMovieSelected();
    }

    private void loadCustomers() {
        customerCombo.removeAllItems();
        customerCombo.addItem(new RFIDManager.CustomerItem(0, "-- Use RFID Card's Linked Customer --"));
        try (Connection conn = DatabaseConnection.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT customer_id, full_name, phone FROM customers ORDER BY full_name ASC")) {
            while (rs.next()) {
                customerCombo.addItem(new RFIDManager.CustomerItem(
                        rs.getInt("customer_id"),
                        rs.getString("full_name") + " (" + rs.getString("phone") + ")"
                ));
            }
        } catch (SQLException ignored) {
        }
    }

    private void onMovieSelected() {
        MovieItem movie = (MovieItem) movieCombo.getSelectedItem();
        showCombo.removeAllItems();
        selectedSeats.clear();
        updateSummary();

        if (movie == null) {
            lblPoster.setIcon(null);
            lblPoster.setText("No Movie");
            return;
        }

        // Poster thumbnail
        if (movie.posterPath != null && new File(movie.posterPath).exists()) {
            ImageIcon ic = new ImageIcon(movie.posterPath);
            lblPoster.setText("");
            lblPoster.setIcon(new ImageIcon(ic.getImage().getScaledInstance(105, 140, Image.SCALE_SMOOTH)));
        } else {
            lblPoster.setIcon(null);
            lblPoster.setText(movie.name);
        }

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT show_id, show_date, show_time, screen_name, ticket_price FROM shows WHERE movie_id = ? ORDER BY show_id ASC")) {
            ps.setInt(1, movie.id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    showCombo.addItem(new ShowItem(
                            rs.getInt("show_id"),
                            rs.getString("show_time") + " - " + rs.getString("screen_name"),
                            rs.getDouble("ticket_price")
                    ));
                }
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error loading shows: " + ex.getMessage());
        }
        loadSeatsForSelectedShow();
    }

    public void loadSeatsForSelectedShow() {
        seatGridPanel.removeAll();
        seatButtons.clear();
        selectedSeats.clear();

        ShowItem show = (ShowItem) showCombo.getSelectedItem();
        if (show == null) {
            lblUnitPrice.setText("Rs. 0.00");
            lblAvailableCount.setText("0 / 0");
            seatGridPanel.revalidate();
            seatGridPanel.repaint();
            updateSummary();
            return;
        }

        lblUnitPrice.setText(String.format("Rs. %.2f", show.price));

        int available = 0;
        int total = 0;
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT seat_number, status FROM seats WHERE show_id = ? ORDER BY seat_row ASC, seat_col ASC")) {
            ps.setInt(1, show.id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    total++;
                    String seatNo = rs.getString("seat_number");
                    String status = rs.getString("status");
                    boolean isBooked = "BOOKED".equalsIgnoreCase(status);
                    if (!isBooked) available++;

                    JToggleButton btn = new JToggleButton(seatNo);
                    btn.setFont(Theme.FONT_BODY_BOLD);
                    btn.setFocusPainted(false);
                    btn.setOpaque(true);

                    if (isBooked) {
                        btn.setEnabled(false);
                        btn.setBackground(new Color(224, 229, 236));
                        btn.setForeground(new Color(130, 140, 155));
                        btn.setToolTipText("Already Booked");
                    } else {
                        btn.setBackground(Color.WHITE);
                        btn.setForeground(Theme.TEXT_DARK);
                        btn.setBorder(BorderFactory.createLineBorder(Theme.PRIMARY_BLUE, 1));
                        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                        btn.addActionListener(e -> {
                            if (btn.isSelected()) {
                                selectedSeats.add(seatNo);
                                btn.setBackground(Theme.PRIMARY_BLUE);
                                btn.setForeground(Color.WHITE);
                            } else {
                                selectedSeats.remove(seatNo);
                                btn.setBackground(Color.WHITE);
                                btn.setForeground(Theme.TEXT_DARK);
                            }
                            updateSummary();
                        });
                    }
                    seatButtons.put(seatNo, btn);
                    seatGridPanel.add(btn);
                }
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error loading seats: " + ex.getMessage());
        }

        lblAvailableCount.setText(available + " / " + total);
        seatGridPanel.revalidate();
        seatGridPanel.repaint();
        updateSummary();
    }

    private void updateSummary() {
        ShowItem show = (ShowItem) showCombo.getSelectedItem();
        double unitPrice = show != null ? show.price : 0.0;
        int count = selectedSeats.size();
        lblSelectedSeats.setText(selectedSeats.isEmpty() ? "None" : String.join(", ", selectedSeats));
        lblSeatCount.setText(String.valueOf(count));
        lblTotalPrice.setText(String.format("Rs. %.2f", unitPrice * count));
    }

    private void startRfidConfirmation() {
        MovieItem movie = (MovieItem) movieCombo.getSelectedItem();
        ShowItem show = (ShowItem) showCombo.getSelectedItem();
        if (movie == null || show == null) {
            JOptionPane.showMessageDialog(this, "Please select a movie and show time.");
            return;
        }
        if (selectedSeats.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please select at least 1 available seat.");
            return;
        }

        pendingBookingId = generateBookingId();
        awaitingRfidScan = true;
        confirmBtn.setEnabled(false);
        cancelWaitBtn.setEnabled(true);
        viewTicketBtn.setEnabled(false);

        lblRfidDetected.setText("WAITING FOR RFID CARD SCAN...");
        lblRfidDetected.setForeground(Theme.WARNING_AMBER);
        lblCardUid.setText("Tap card on RC522 reader");
        lblCustomerName.setText("-");
        lblBookingStatus.setText("PENDING_RFID");
        lblBookingStatus.setForeground(Theme.WARNING_AMBER);
        lblVerifiedMovie.setText(movie.name);
        lblVerifiedSeats.setText(String.join(", ", selectedSeats));
        lblBookingIdOut.setText(pendingBookingId);

        if (!serial.isConnected()) {
            String autoPort = SerialCommunication.autoDetectEsp32Port();
            if (autoPort != null) {
                serial.connect(autoPort);
            }
        }
    }

    private void cancelPendingScan() {
        awaitingRfidScan = false;
        pendingBookingId = null;
        confirmBtn.setEnabled(true);
        cancelWaitBtn.setEnabled(false);
        lblRfidDetected.setText("Scan cancelled");
        lblRfidDetected.setForeground(Theme.TEXT_MUTED);
        lblBookingStatus.setText("CANCELLED");
    }

    @Override
    public void onUidScanned(String uid, boolean simulated) {
        if (!awaitingRfidScan) {
            return; // Ignore scans when no booking is waiting for confirmation
        }
        // Immediately pause listening to prevent duplicate scans creating duplicate bookings
        awaitingRfidScan = false;
        cancelWaitBtn.setEnabled(false);

        processRfidBookingVerification(uid, simulated);
    }

    private void processRfidBookingVerification(String uid, boolean simulated) {
        MovieItem movie = (MovieItem) movieCombo.getSelectedItem();
        ShowItem show = (ShowItem) showCombo.getSelectedItem();
        if (movie == null || show == null || selectedSeats.isEmpty()) {
            confirmBtn.setEnabled(true);
            return;
        }

        String bookingId = pendingBookingId != null ? pendingBookingId : generateBookingId();
        List<String> seatsToBook = new ArrayList<>(selectedSeats);
        double totalAmount = show.price * seatsToBook.size();
        String paymentMethod = (String) paymentMethodCombo.getSelectedItem();

        lblCardUid.setText(uid + (simulated ? " (Simulated)" : " (ESP32 Hardware)"));

        try (Connection conn = DatabaseConnection.getConnection()) {
            // 1. Verify RFID card registration & status in MySQL
            Integer cardId = null;
            String cardLabel = null;
            String cardStatus = null;
            Integer cardCustomerId = null;
            String pinHash = null;
            String cardCustomerName = null;

            String rfidSql = "SELECT r.card_id, r.card_label, r.status, r.customer_id, r.pin_hash, c.full_name "
                    + "FROM rfid_cards r LEFT JOIN customers c ON r.customer_id = c.customer_id "
                    + "WHERE r.card_uid = ?";
            try (PreparedStatement ps = conn.prepareStatement(rfidSql)) {
                ps.setString(1, uid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        cardId = rs.getInt("card_id");
                        cardLabel = rs.getString("card_label");
                        cardStatus = rs.getString("status");
                        cardCustomerId = rs.getObject("customer_id") != null ? rs.getInt("customer_id") : null;
                        pinHash = rs.getString("pin_hash");
                        cardCustomerName = rs.getString("full_name");
                    }
                }
            }

            if (cardId == null) {
                showVerificationError("Unregistered RFID Card (" + uid + ")",
                        "RFID Card UID '" + uid + "' is not registered in MySQL.\nRegister it in the RFID Manager tab first.");
                return;
            }

            if (!"ACTIVE".equalsIgnoreCase(cardStatus)) {
                showVerificationError("Card Status: " + cardStatus,
                        "RFID Card '" + cardLabel + "' (" + uid + ") is " + cardStatus + " and cannot confirm bookings.");
                return;
            }

            // Optional secondary PIN check (do not assume UID alone is secure auth)
            if (AppConfig.getBoolean("rfid.require_pin", false) && pinHash != null && !pinHash.isEmpty()) {
                JPasswordField pinField = new JPasswordField(10);
                int ok = JOptionPane.showConfirmDialog(this, pinField,
                        "Enter Card Security PIN for " + cardLabel + " (demo PIN: 1234):",
                        JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
                if (ok != JOptionPane.OK_OPTION
                        || !PasswordUtil.verifyPassword(new String(pinField.getPassword()), pinHash)) {
                    showVerificationError("PIN Verification Failed",
                            "Secondary PIN verification failed for card " + uid + ".");
                    return;
                }
            }

            // Determine customer ID (explicit selection overrides, else card's linked customer)
            RFIDManager.CustomerItem selectedCust = (RFIDManager.CustomerItem) customerCombo.getSelectedItem();
            Integer customerId = (selectedCust != null && selectedCust.id > 0) ? selectedCust.id : cardCustomerId;
            if (customerId == null) {
                showVerificationError("No Customer Linked",
                        "Select a customer in the dropdown or link this RFID card to a customer in RFID Manager.");
                return;
            }

            String resolvedCustomerName = cardCustomerName;
            if (selectedCust != null && selectedCust.id > 0) {
                resolvedCustomerName = selectedCust.label.replaceAll("\\s*\\([^)]*\\)$", "");
            }

            // 2. Execute Atomic MySQL Transaction for seat locking, booking, and payment
            conn.setAutoCommit(false);
            try {
                // Lock requested seat rows to prevent duplicate seat bookings
                String placeholders = String.join(",", Collections.nCopies(seatsToBook.size(), "?"));
                String lockSql = "SELECT seat_number, status FROM seats WHERE show_id = ? AND seat_number IN (" + placeholders + ") FOR UPDATE";
                List<String> unavailable = new ArrayList<>();

                try (PreparedStatement lockPs = conn.prepareStatement(lockSql)) {
                    lockPs.setInt(1, show.id);
                    for (int i = 0; i < seatsToBook.size(); i++) {
                        lockPs.setString(i + 2, seatsToBook.get(i));
                    }
                    try (ResultSet rs = lockPs.executeQuery()) {
                        int found = 0;
                        while (rs.next()) {
                            found++;
                            if (!"AVAILABLE".equalsIgnoreCase(rs.getString("status"))) {
                                unavailable.add(rs.getString("seat_number"));
                            }
                        }
                        if (found != seatsToBook.size()) {
                            conn.rollback();
                            showVerificationError("Seat Validation Failed", "One or more selected seats do not exist for this show.");
                            return;
                        }
                    }
                }

                if (!unavailable.isEmpty()) {
                    conn.rollback();
                    loadSeatsForSelectedShow();
                    showVerificationError("Duplicate Seat Blocked",
                            "Seat(s) already booked: " + String.join(", ", unavailable) + ". Transaction rolled back.");
                    return;
                }

                String seatCsv = String.join(", ", seatsToBook);
                // Insert booking
                try (PreparedStatement bookPs = conn.prepareStatement(
                        "INSERT INTO bookings (booking_id, customer_id, movie_id, show_id, seat_numbers, seat_count, total_amount, rfid_card_id, rfid_uid, rfid_verified, booking_status, verified_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 'CONFIRMED', NOW())")) {
                    bookPs.setString(1, bookingId);
                    bookPs.setInt(2, customerId);
                    bookPs.setInt(3, movie.id);
                    bookPs.setInt(4, show.id);
                    bookPs.setString(5, seatCsv);
                    bookPs.setInt(6, seatsToBook.size());
                    bookPs.setDouble(7, totalAmount);
                    bookPs.setInt(8, cardId);
                    bookPs.setString(9, uid);
                    bookPs.executeUpdate();
                }

                // Mark seats as BOOKED
                String updSeatSql = "UPDATE seats SET status = 'BOOKED', booking_id = ? WHERE show_id = ? AND seat_number IN (" + placeholders + ")";
                try (PreparedStatement seatPs = conn.prepareStatement(updSeatSql)) {
                    seatPs.setString(1, bookingId);
                    seatPs.setInt(2, show.id);
                    for (int i = 0; i < seatsToBook.size(); i++) {
                        seatPs.setString(i + 3, seatsToBook.get(i));
                    }
                    seatPs.executeUpdate();
                }

                // Record payment
                String txnRef = "TXN-" + System.currentTimeMillis();
                try (PreparedStatement payPs = conn.prepareStatement(
                        "INSERT INTO payments (booking_id, customer_id, amount, payment_method, payment_status, transaction_ref) "
                        + "VALUES (?, ?, ?, ?, 'PAID', ?)")) {
                    payPs.setString(1, bookingId);
                    payPs.setInt(2, customerId);
                    payPs.setDouble(3, totalAmount);
                    payPs.setString(4, paymentMethod);
                    payPs.setString(5, txnRef);
                    payPs.executeUpdate();
                }

                // Update RFID card last scan time
                try (PreparedStatement rfidUpd = conn.prepareStatement(
                        "UPDATE rfid_cards SET last_scanned_at = NOW() WHERE card_id = ?")) {
                    rfidUpd.setInt(1, cardId);
                    rfidUpd.executeUpdate();
                }

                conn.commit();

                // Update laptop UI output
                lastConfirmedBookingId = bookingId;
                lblRfidDetected.setText("YES - " + cardLabel);
                lblRfidDetected.setForeground(Theme.SUCCESS_GREEN);
                lblCardUid.setText(uid);
                lblCustomerName.setText(resolvedCustomerName != null ? resolvedCustomerName : "Customer #" + customerId);
                lblBookingStatus.setText("CONFIRMED & PAID");
                lblBookingStatus.setForeground(Theme.SUCCESS_GREEN);
                lblVerifiedMovie.setText(movie.name);
                lblVerifiedSeats.setText(seatCsv);
                lblBookingIdOut.setText(bookingId);

                confirmBtn.setEnabled(true);
                viewTicketBtn.setEnabled(true);
                loadSeatsForSelectedShow();
                if (onDataChanged != null) onDataChanged.run();

                JOptionPane.showMessageDialog(this,
                        "Booking Confirmed via RFID!\n\n"
                        + "Booking ID: " + bookingId + "\n"
                        + "Customer: " + lblCustomerName.getText() + "\n"
                        + "Movie: " + movie.name + "\n"
                        + "Seats: " + seatCsv + "\n"
                        + "RFID Card: " + uid + " (" + cardLabel + ")\n"
                        + "Amount Paid: Rs. " + String.format("%.2f", totalAmount),
                        "Booking Confirmed", JOptionPane.INFORMATION_MESSAGE);

            } catch (SQLException txEx) {
                conn.rollback();
                throw txEx;
            }
        } catch (SQLException ex) {
            showVerificationError("Database Transaction Error", ex.getMessage());
        }
    }

    private void showVerificationError(String statusText, String message) {
        lblRfidDetected.setText("INVALID / REJECTED");
        lblRfidDetected.setForeground(Theme.DANGER_RED);
        lblBookingStatus.setText(statusText);
        lblBookingStatus.setForeground(Theme.DANGER_RED);
        confirmBtn.setEnabled(true);
        JOptionPane.showMessageDialog(this, message, "RFID Verification Failed", JOptionPane.ERROR_MESSAGE);
    }

    private String generateBookingId() {
        String datePart = new SimpleDateFormat("yyyyMMdd").format(new java.util.Date());
        int rand = 1000 + new Random().nextInt(9000);
        return "BK-" + datePart + "-" + rand;
    }

    @Override
    public void onConnectionChanged(boolean connected, String portName, String message) {
        // Handled cleanly by Dashboard top badge & RFIDManager
    }

    @Override
    public void onSerialLog(String message) {
    }

    private static class MovieItem {
        final int id;
        final String name;
        final String language;
        final double price;
        final String posterPath;

        MovieItem(int id, String name, String language, double price, String posterPath) {
            this.id = id;
            this.name = name;
            this.language = language;
            this.price = price;
            this.posterPath = posterPath;
        }

        @Override
        public String toString() {
            return name + " (" + language + ")";
        }
    }

    private static class ShowItem {
        final int id;
        final String label;
        final double price;

        ShowItem(int id, String label, double price) {
            this.id = id;
            this.label = label;
            this.price = price;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
