import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.*;
import java.util.List;

/**
 * RFID & Serial Port Manager:
 * - Detects and connects to ESP32 COM port using SerialCommunication
 * - Displays live scanned UIDs and Serial Monitor logs
 * - Registers, updates, blocks/unblocks configurable RFID cards in MySQL
 * - Manages customer profiles and optional secondary PIN verification
 */
public class RFIDManager extends JPanel implements SerialCommunication.SerialListener {

    private final SerialCommunication serial;
    private final Runnable onDataChanged;

    // Serial controls
    private final JComboBox<String> portCombo = new JComboBox<>();
    private final JLabel lblSerialStatus = new JLabel("Disconnected");
    private final JLabel lblLastScannedUid = new JLabel("Waiting for RFID scan...");
    private final JTextArea serialLogArea = new JTextArea(6, 30);

    // Card registration form
    private final JTextField txtCardUid = new JTextField();
    private final JTextField txtCardLabel = new JTextField();
    private final JComboBox<CustomerItem> customerCombo = new JComboBox<>();
    private final JComboBox<String> statusCombo = new JComboBox<>(new String[]{"ACTIVE", "BLOCKED", "UNASSIGNED"});
    private final JPasswordField txtCardPin = new JPasswordField();
    private final JCheckBox chkCaptureNextScan = new JCheckBox("Auto-fill UID from next RFID scan", true);
    private final JCheckBox chkRequirePin = new JCheckBox("Require secondary Card PIN during ticket confirmation");

    private final DefaultTableModel cardTableModel;
    private final JTable cardTable;

    public RFIDManager(SerialCommunication serial, Runnable onDataChanged) {
        this.serial = serial;
        this.onDataChanged = onDataChanged;
        this.serial.addListener(this);

        setLayout(new BorderLayout(14, 14));
        setBackground(Theme.LIGHT_BLUE_BG);
        setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));

        // Top Header
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JLabel title = new JLabel("RFID Card & ESP32 Serial Manager");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.TEXT_DARK);
        header.add(title, BorderLayout.WEST);

        JLabel securityNote = new JLabel("Security Note: UID alone is not secure auth; combine with DB verification & optional PIN.");
        securityNote.setFont(Theme.FONT_SMALL);
        securityNote.setForeground(Theme.WARNING_AMBER);
        header.add(securityNote, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // Upper Section: ESP32 Serial Connection + Live Monitor
        JPanel serialCard = Theme.createCardPanel();
        serialCard.setLayout(new BorderLayout(12, 10));

        JPanel serialControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        serialControls.setBackground(Color.WHITE);
        serialControls.add(new JLabel("ESP32 COM Port:"));
        portCombo.setPreferredSize(new Dimension(240, 30));
        serialControls.add(portCombo);

        JButton refreshPortsBtn = Theme.createOutlineButton("Refresh Ports");
        refreshPortsBtn.addActionListener(e -> refreshPorts());
        JButton connectBtn = Theme.createPrimaryButton("Connect ESP32");
        connectBtn.addActionListener(e -> serial.connect((String) portCombo.getSelectedItem()));
        JButton disconnectBtn = Theme.createDangerButton("Disconnect");
        disconnectBtn.addActionListener(e -> serial.disconnect());

        serialControls.add(refreshPortsBtn);
        serialControls.add(connectBtn);
        serialControls.add(disconnectBtn);

        lblSerialStatus.setFont(Theme.FONT_BODY_BOLD);
        lblSerialStatus.setForeground(Theme.DANGER_RED);
        serialControls.add(lblSerialStatus);

        // Quick simulate buttons for testing even without physical ESP32 plugged in
        JPanel simRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        simRow.setBackground(new Color(245, 249, 255));
        simRow.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        simRow.add(new JLabel("Hardware / Demo Test:"));

        String whiteUid = AppConfig.get("rfid.white_card_uid", "09 AF 00 07");
        String blueUid = AppConfig.get("rfid.blue_keychain_uid", "A2 30 24 07");

        JButton simWhiteBtn = Theme.createOutlineButton("Simulate White Card (" + whiteUid + ")");
        simWhiteBtn.addActionListener(e -> serial.simulateScan(AppConfig.get("rfid.white_card_uid", "09 AF 00 07")));
        JButton simBlueBtn = Theme.createOutlineButton("Simulate Blue Keychain (" + blueUid + ")");
        simBlueBtn.addActionListener(e -> serial.simulateScan(AppConfig.get("rfid.blue_keychain_uid", "A2 30 24 07")));

        lblLastScannedUid.setFont(Theme.FONT_BODY_BOLD);
        lblLastScannedUid.setForeground(Theme.PRIMARY_BLUE);

        simRow.add(simWhiteBtn);
        simRow.add(simBlueBtn);
        simRow.add(Box.createHorizontalStrut(10));
        simRow.add(lblLastScannedUid);

        serialLogArea.setEditable(false);
        serialLogArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        serialLogArea.setBackground(new Color(248, 250, 252));

        JPanel serialTopWrap = new JPanel(new BorderLayout(4, 6));
        serialTopWrap.setBackground(Color.WHITE);
        serialTopWrap.add(serialControls, BorderLayout.NORTH);
        serialTopWrap.add(simRow, BorderLayout.SOUTH);

        serialCard.add(serialTopWrap, BorderLayout.NORTH);
        serialCard.add(new JScrollPane(serialLogArea), BorderLayout.CENTER);

        // Lower Section: Left = Register RFID Card, Right = Registered Cards Table
        JPanel lowerPanel = new JPanel(new BorderLayout(14, 14));
        lowerPanel.setOpaque(false);

        JPanel formCard = Theme.createCardPanel();
        formCard.setLayout(new BorderLayout(8, 10));
        formCard.setPreferredSize(new Dimension(390, 0));

        JLabel formHdr = new JLabel("Register / Configure RFID Card");
        formHdr.setFont(Theme.FONT_SUBTITLE);
        formHdr.setForeground(Theme.TEXT_DARK);
        formCard.add(formHdr, BorderLayout.NORTH);

        JPanel formGrid = new JPanel(new GridBagLayout());
        formGrid.setBackground(Color.WHITE);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 4, 5, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        addRow(formGrid, gbc, 0, "RFID Card UID:", txtCardUid);
        addRow(formGrid, gbc, 1, "Card Label:", txtCardLabel);

        // Customer dropdown + New Customer button
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0.35;
        formGrid.add(new JLabel("Customer:"), gbc);
        JPanel custRow = new JPanel(new BorderLayout(4, 0));
        custRow.setBackground(Color.WHITE);
        custRow.add(customerCombo, BorderLayout.CENTER);
        JButton addCustBtn = Theme.createOutlineButton("+ New");
        addCustBtn.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        addCustBtn.addActionListener(e -> showAddCustomerDialog());
        custRow.add(addCustBtn, BorderLayout.EAST);
        gbc.gridx = 1; gbc.weightx = 0.65;
        formGrid.add(custRow, gbc);

        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0.35;
        formGrid.add(new JLabel("Card Status:"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.65;
        formGrid.add(statusCombo, gbc);

        addRow(formGrid, gbc, 4, "Card PIN (Optional):", txtCardPin);

        chkCaptureNextScan.setBackground(Color.WHITE);
        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 2;
        formGrid.add(chkCaptureNextScan, gbc);

        chkRequirePin.setBackground(Color.WHITE);
        chkRequirePin.setSelected(AppConfig.getBoolean("rfid.require_pin", false));
        chkRequirePin.addActionListener(e -> {
            AppConfig.set("rfid.require_pin", String.valueOf(chkRequirePin.isSelected()));
            AppConfig.save();
        });
        gbc.gridy = 6;
        formGrid.add(chkRequirePin, gbc);

        formCard.add(formGrid, BorderLayout.CENTER);

        JPanel formBtns = new JPanel(new GridLayout(1, 3, 8, 8));
        formBtns.setBackground(Color.WHITE);
        JButton saveCardBtn = Theme.createPrimaryButton("Save / Register");
        JButton toggleStatusBtn = Theme.createOutlineButton("Block / Unblock");
        JButton deleteCardBtn = Theme.createDangerButton("Delete Card");
        saveCardBtn.addActionListener(e -> saveOrUpdateCard());
        toggleStatusBtn.addActionListener(e -> toggleSelectedCardStatus());
        deleteCardBtn.addActionListener(e -> deleteSelectedCard());
        formBtns.add(saveCardBtn);
        formBtns.add(toggleStatusBtn);
        formBtns.add(deleteCardBtn);
        formCard.add(formBtns, BorderLayout.SOUTH);

        // Registered cards table
        String[] cols = {"Card ID", "RFID UID", "Label", "Customer", "Phone", "Status", "Last Scanned"};
        cardTableModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int r, int c) {
                return false;
            }
        };
        cardTable = new JTable(cardTableModel);
        Theme.styleTable(cardTable);
        cardTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                populateCardForm();
            }
        });

        JPanel tableCard = Theme.createCardPanel();
        tableCard.setLayout(new BorderLayout(8, 8));
        JPanel tableTop = new JPanel(new BorderLayout());
        tableTop.setBackground(Color.WHITE);
        JLabel tblHdr = new JLabel("Registered RFID Cards (Configurable UIDs)");
        tblHdr.setFont(Theme.FONT_SUBTITLE);
        tblHdr.setForeground(Theme.TEXT_DARK);
        tableTop.add(tblHdr, BorderLayout.WEST);
        JButton refreshCardsBtn = Theme.createOutlineButton("Refresh");
        refreshCardsBtn.addActionListener(e -> loadData());
        tableTop.add(refreshCardsBtn, BorderLayout.EAST);

        tableCard.add(tableTop, BorderLayout.NORTH);
        tableCard.add(new JScrollPane(cardTable), BorderLayout.CENTER);

        lowerPanel.add(formCard, BorderLayout.WEST);
        lowerPanel.add(tableCard, BorderLayout.CENTER);

        JSplitPane mainSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, serialCard, lowerPanel);
        mainSplit.setResizeWeight(0.32);
        mainSplit.setDividerSize(8);
        mainSplit.setBorder(null);
        mainSplit.setOpaque(false);
        add(mainSplit, BorderLayout.CENTER);

        refreshPorts();
        loadData();
    }

    private void addRow(JPanel panel, GridBagConstraints gbc, int row, String label, JTextField field) {
        gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0.35; gbc.gridwidth = 1;
        JLabel lbl = new JLabel(label);
        lbl.setFont(Theme.FONT_BODY_BOLD);
        panel.add(lbl, gbc);
        gbc.gridx = 1; gbc.weightx = 0.65;
        field.setPreferredSize(new Dimension(180, 30));
        panel.add(field, gbc);
    }

    public void refreshPorts() {
        portCombo.removeAllItems();
        portCombo.addItem("AUTO - Auto-detect ESP32");
        List<String> ports = SerialCommunication.getAvailablePorts();
        for (String p : ports) {
            portCombo.addItem(p);
        }
        if (ports.isEmpty()) {
            appendLog("No COM ports currently detected. Plug in ESP32 USB cable and click 'Refresh Ports'.");
        }
    }

    public void loadData() {
        loadCustomers();
        loadCards();
    }

    private void loadCustomers() {
        customerCombo.removeAllItems();
        customerCombo.addItem(new CustomerItem(0, "-- Unassigned --"));
        try (Connection conn = DatabaseConnection.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT customer_id, full_name, phone FROM customers ORDER BY full_name ASC")) {
            while (rs.next()) {
                customerCombo.addItem(new CustomerItem(
                        rs.getInt("customer_id"),
                        rs.getString("full_name") + " (" + rs.getString("phone") + ")"
                ));
            }
        } catch (SQLException ex) {
            appendLog("Error loading customers: " + ex.getMessage());
        }
    }

    private void loadCards() {
        cardTableModel.setRowCount(0);
        String sql = "SELECT r.card_id, r.card_uid, r.card_label, c.full_name, c.phone, r.status, r.last_scanned_at "
                + "FROM rfid_cards r LEFT JOIN customers c ON r.customer_id = c.customer_id ORDER BY r.card_id ASC";
        try (Connection conn = DatabaseConnection.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                Timestamp ts = rs.getTimestamp("last_scanned_at");
                cardTableModel.addRow(new Object[]{
                        rs.getInt("card_id"),
                        rs.getString("card_uid"),
                        rs.getString("card_label"),
                        rs.getString("full_name") != null ? rs.getString("full_name") : "Unassigned",
                        rs.getString("phone") != null ? rs.getString("phone") : "-",
                        rs.getString("status"),
                        ts != null ? ts.toString() : "Never"
                });
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error loading RFID cards: " + ex.getMessage(),
                    "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void populateCardForm() {
        int row = cardTable.getSelectedRow();
        if (row < 0) return;
        txtCardUid.setText(String.valueOf(cardTableModel.getValueAt(row, 1)));
        txtCardLabel.setText(String.valueOf(cardTableModel.getValueAt(row, 2)));
        String status = String.valueOf(cardTableModel.getValueAt(row, 5));
        statusCombo.setSelectedItem(status);
        String customerName = String.valueOf(cardTableModel.getValueAt(row, 3));
        for (int i = 0; i < customerCombo.getItemCount(); i++) {
            if (customerCombo.getItemAt(i).label.startsWith(customerName)) {
                customerCombo.setSelectedIndex(i);
                break;
            }
        }
    }

    private void saveOrUpdateCard() {
        String uid = DatabaseConnection.normalizeUid(txtCardUid.getText());
        String label = txtCardLabel.getText().trim();
        String status = (String) statusCombo.getSelectedItem();
        CustomerItem selectedCust = (CustomerItem) customerCombo.getSelectedItem();
        Integer customerId = (selectedCust != null && selectedCust.id > 0) ? selectedCust.id : null;
        String pinRaw = new String(txtCardPin.getPassword()).trim();

        if (uid.isEmpty() || label.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Card UID and Card Label are required.");
            return;
        }

        try (Connection conn = DatabaseConnection.getConnection()) {
            // Check if UID already exists (upsert)
            Integer existingId = null;
            try (PreparedStatement check = conn.prepareStatement("SELECT card_id FROM rfid_cards WHERE card_uid = ?")) {
                check.setString(1, uid);
                try (ResultSet rs = check.executeQuery()) {
                    if (rs.next()) existingId = rs.getInt("card_id");
                }
            }

            if (existingId != null) {
                String sql = pinRaw.isEmpty()
                        ? "UPDATE rfid_cards SET card_label=?, customer_id=?, status=? WHERE card_id=?"
                        : "UPDATE rfid_cards SET card_label=?, customer_id=?, status=?, pin_hash=? WHERE card_id=?";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, label);
                    if (customerId != null) ps.setInt(2, customerId); else ps.setNull(2, Types.INTEGER);
                    ps.setString(3, status);
                    if (pinRaw.isEmpty()) {
                        ps.setInt(4, existingId);
                    } else {
                        ps.setString(4, PasswordUtil.hashPassword(pinRaw));
                        ps.setInt(5, existingId);
                    }
                    ps.executeUpdate();
                }
                JOptionPane.showMessageDialog(this, "RFID card " + uid + " updated!");
            } else {
                String sql = "INSERT INTO rfid_cards (card_uid, card_label, customer_id, pin_hash, status) VALUES (?, ?, ?, ?, ?)";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, uid);
                    ps.setString(2, label);
                    if (customerId != null) ps.setInt(3, customerId); else ps.setNull(3, Types.INTEGER);
                    ps.setString(4, pinRaw.isEmpty() ? null : PasswordUtil.hashPassword(pinRaw));
                    ps.setString(5, status);
                    ps.executeUpdate();
                }
                JOptionPane.showMessageDialog(this, "RFID card " + uid + " registered!");
            }

            txtCardPin.setText("");
            loadCards();
            if (onDataChanged != null) onDataChanged.run();
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error saving RFID card: " + ex.getMessage(),
                    "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void toggleSelectedCardStatus() {
        int row = cardTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Select an RFID card first.");
            return;
        }
        int cardId = (int) cardTableModel.getValueAt(row, 0);
        String currentStatus = String.valueOf(cardTableModel.getValueAt(row, 5));
        String nextStatus = "BLOCKED".equals(currentStatus) ? "ACTIVE" : "BLOCKED";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement("UPDATE rfid_cards SET status=? WHERE card_id=?")) {
            ps.setString(1, nextStatus);
            ps.setInt(2, cardId);
            ps.executeUpdate();
            loadCards();
            if (onDataChanged != null) onDataChanged.run();
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error updating card status: " + ex.getMessage());
        }
    }

    private void deleteSelectedCard() {
        int row = cardTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Select an RFID card to delete.");
            return;
        }
        int cardId = (int) cardTableModel.getValueAt(row, 0);
        String uid = String.valueOf(cardTableModel.getValueAt(row, 1));
        if (JOptionPane.showConfirmDialog(this, "Delete RFID card " + uid + "?", "Confirm",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM rfid_cards WHERE card_id=?")) {
            ps.setInt(1, cardId);
            ps.executeUpdate();
            loadCards();
            if (onDataChanged != null) onDataChanged.run();
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Cannot delete card: " + ex.getMessage());
        }
    }

    private void showAddCustomerDialog() {
        JTextField nameF = new JTextField(18);
        JTextField emailF = new JTextField(18);
        JTextField phoneF = new JTextField(18);
        JPanel p = new JPanel(new GridLayout(3, 2, 8, 8));
        p.add(new JLabel("Customer Full Name:")); p.add(nameF);
        p.add(new JLabel("Email:")); p.add(emailF);
        p.add(new JLabel("Phone Number:")); p.add(phoneF);

        if (JOptionPane.showConfirmDialog(this, p, "Add New Customer",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            if (nameF.getText().trim().isEmpty() || phoneF.getText().trim().isEmpty()) {
                JOptionPane.showMessageDialog(this, "Name and Phone are required.");
                return;
            }
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "INSERT INTO customers (full_name, email, phone) VALUES (?, ?, ?)")) {
                ps.setString(1, nameF.getText().trim());
                String email = emailF.getText().trim();
                if (email.isEmpty()) ps.setNull(2, Types.VARCHAR); else ps.setString(2, email);
                ps.setString(3, phoneF.getText().trim());
                ps.executeUpdate();
                loadCustomers();
                if (onDataChanged != null) onDataChanged.run();
                JOptionPane.showMessageDialog(this, "Customer added!");
            } catch (SQLException ex) {
                JOptionPane.showMessageDialog(this, "Failed to add customer: " + ex.getMessage());
            }
        }
    }

    private void appendLog(String line) {
        serialLogArea.append(line + "\n");
        serialLogArea.setCaretPosition(serialLogArea.getDocument().getLength());
    }

    @Override
    public void onUidScanned(String uid, boolean simulated) {
        lblLastScannedUid.setText((simulated ? "[Simulated] " : "[ESP32] ") + "Detected UID: " + uid);
        if (chkCaptureNextScan.isSelected()) {
            txtCardUid.setText(uid);
        }
    }

    @Override
    public void onConnectionChanged(boolean connected, String portName, String message) {
        lblSerialStatus.setText(connected ? "Connected (" + portName + ")" : "Disconnected");
        lblSerialStatus.setForeground(connected ? Theme.SUCCESS_GREEN : Theme.DANGER_RED);
        appendLog(message);
    }

    @Override
    public void onSerialLog(String message) {
        appendLog(message);
    }

    public static class CustomerItem {
        public final int id;
        public final String label;

        public CustomerItem(int id, String label) {
            this.id = id;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
