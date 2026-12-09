import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.print.PageFormat;
import java.awt.print.Printable;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.io.File;
import java.sql.*;
import java.text.SimpleDateFormat;

/**
 * Generates, displays, prints, and exports PDF digital movie tickets.
 */
public class TicketGenerator extends JPanel {

    private final DefaultTableModel bookingsModel;
    private final JTable bookingsTable;

    // Ticket preview labels
    private final JLabel lblBookingId = new JLabel("-");
    private final JLabel lblCustomer = new JLabel("-");
    private final JLabel lblMovie = new JLabel("-");
    private final JLabel lblShowTime = new JLabel("-");
    private final JLabel lblSeats = new JLabel("-");
    private final JLabel lblPrice = new JLabel("-");
    private final JLabel lblDate = new JLabel("-");
    private final JLabel lblRfidStatus = new JLabel("-");
    private final JLabel lblRfidUid = new JLabel("-");

    private final JPanel ticketCardPanel = new JPanel();

    public TicketGenerator() {
        setLayout(new BorderLayout(16, 16));
        setBackground(Theme.LIGHT_BLUE_BG);
        setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));

        // Header
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        JLabel title = new JLabel("Digital Ticket Generator & PDF Export");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.TEXT_DARK);
        top.add(title, BorderLayout.WEST);

        JButton refreshBtn = Theme.createOutlineButton("Refresh Bookings");
        refreshBtn.addActionListener(e -> loadBookings(null));
        top.add(refreshBtn, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        // Left: Bookings list
        String[] cols = {"Booking ID", "Customer", "Movie", "Seats", "Amount", "Status"};
        bookingsModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
        bookingsTable = new JTable(bookingsModel);
        Theme.styleTable(bookingsTable);
        bookingsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        bookingsTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = bookingsTable.getSelectedRow();
                if (row >= 0) {
                    loadTicketDetails((String) bookingsModel.getValueAt(row, 0));
                }
            }
        });

        JPanel leftCard = Theme.createCardPanel();
        leftCard.setLayout(new BorderLayout(8, 8));
        JLabel listLbl = new JLabel("Select a Booking to Preview Ticket");
        listLbl.setFont(Theme.FONT_SUBTITLE);
        listLbl.setForeground(Theme.TEXT_DARK);
        leftCard.add(listLbl, BorderLayout.NORTH);
        leftCard.add(new JScrollPane(bookingsTable), BorderLayout.CENTER);

        // Right: Visual Ticket Card + Actions
        JPanel rightContainer = new JPanel(new BorderLayout(12, 12));
        rightContainer.setOpaque(false);

        ticketCardPanel.setLayout(new BorderLayout());
        ticketCardPanel.setBackground(Color.WHITE);
        ticketCardPanel.setBorder(BorderFactory.createLineBorder(Theme.PRIMARY_BLUE, 2));

        JPanel ticketHeader = new JPanel(new BorderLayout());
        ticketHeader.setBackground(Theme.PRIMARY_BLUE);
        ticketHeader.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));
        JLabel cinemaName = new JLabel("SMART CINEMA E-TICKET");
        cinemaName.setFont(new Font("Segoe UI", Font.BOLD, 18));
        cinemaName.setForeground(Color.WHITE);
        JLabel subHdr = new JLabel("RFID Verified Entry Pass");
        subHdr.setFont(Theme.FONT_SMALL);
        subHdr.setForeground(new Color(210, 232, 255));
        ticketHeader.add(cinemaName, BorderLayout.WEST);
        ticketHeader.add(subHdr, BorderLayout.EAST);

        JPanel ticketBody = new JPanel(new GridLayout(9, 2, 12, 10));
        ticketBody.setBackground(Color.WHITE);
        ticketBody.setBorder(BorderFactory.createEmptyBorder(18, 22, 18, 22));

        addTicketField(ticketBody, "Booking ID:", lblBookingId, true);
        addTicketField(ticketBody, "Customer Name:", lblCustomer, false);
        addTicketField(ticketBody, "Movie Name:", lblMovie, true);
        addTicketField(ticketBody, "Show Time:", lblShowTime, false);
        addTicketField(ticketBody, "Seat Number(s):", lblSeats, true);
        addTicketField(ticketBody, "Ticket Price:", lblPrice, true);
        addTicketField(ticketBody, "Booking Date:", lblDate, false);
        addTicketField(ticketBody, "RFID Verification Status:", lblRfidStatus, true);
        addTicketField(ticketBody, "RFID Card UID:", lblRfidUid, false);

        JPanel ticketFooter = new JPanel(new BorderLayout());
        ticketFooter.setBackground(new Color(243, 248, 255));
        ticketFooter.setBorder(BorderFactory.createEmptyBorder(10, 18, 10, 18));
        JLabel footerNote = new JLabel("Display on laptop screen or present printed/PDF ticket at theater gate.");
        footerNote.setFont(Theme.FONT_SMALL);
        footerNote.setForeground(Theme.TEXT_MUTED);
        ticketFooter.add(footerNote, BorderLayout.CENTER);

        ticketCardPanel.add(ticketHeader, BorderLayout.NORTH);
        ticketCardPanel.add(ticketBody, BorderLayout.CENTER);
        ticketCardPanel.add(ticketFooter, BorderLayout.SOUTH);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        actions.setOpaque(false);
        JButton printBtn = Theme.createOutlineButton("Print Ticket");
        printBtn.addActionListener(e -> printCurrentTicket());
        JButton pdfBtn = Theme.createPrimaryButton("Save Ticket as PDF");
        pdfBtn.addActionListener(e -> saveCurrentTicketAsPdf());
        actions.add(printBtn);
        actions.add(pdfBtn);

        rightContainer.add(ticketCardPanel, BorderLayout.CENTER);
        rightContainer.add(actions, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftCard, rightContainer);
        split.setResizeWeight(0.46);
        split.setDividerSize(8);
        split.setBorder(null);
        split.setOpaque(false);

        add(split, BorderLayout.CENTER);
        loadBookings(null);
    }

    private void addTicketField(JPanel panel, String labelText, JLabel valueLabel, boolean boldValue) {
        JLabel k = new JLabel(labelText);
        k.setFont(Theme.FONT_BODY_BOLD);
        k.setForeground(Theme.TEXT_MUTED);
        valueLabel.setFont(boldValue ? Theme.FONT_BODY_BOLD : Theme.FONT_BODY);
        valueLabel.setForeground(Theme.TEXT_DARK);
        panel.add(k);
        panel.add(valueLabel);
    }

    public void loadBookings(String selectBookingId) {
        bookingsModel.setRowCount(0);
        String sql = "SELECT b.booking_id, c.full_name, m.movie_name, b.seat_numbers, b.total_amount, b.booking_status "
                + "FROM bookings b "
                + "JOIN customers c ON b.customer_id = c.customer_id "
                + "JOIN movies m ON b.movie_id = m.movie_id "
                + "ORDER BY b.booking_date DESC";
        try (Connection conn = DatabaseConnection.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            int rowToSelect = -1;
            int idx = 0;
            while (rs.next()) {
                String id = rs.getString("booking_id");
                bookingsModel.addRow(new Object[]{
                        id,
                        rs.getString("full_name"),
                        rs.getString("movie_name"),
                        rs.getString("seat_numbers"),
                        String.format("Rs. %.2f", rs.getDouble("total_amount")),
                        rs.getString("booking_status")
                });
                if (selectBookingId != null && selectBookingId.equals(id)) {
                    rowToSelect = idx;
                }
                idx++;
            }
            if (rowToSelect >= 0) {
                bookingsTable.setRowSelectionInterval(rowToSelect, rowToSelect);
            } else if (bookingsModel.getRowCount() > 0) {
                bookingsTable.setRowSelectionInterval(0, 0);
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Failed to load bookings: " + ex.getMessage(),
                    "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    public void loadTicketDetails(String bookingId) {
        String sql = "SELECT b.booking_id, c.full_name, m.movie_name, s.show_time, s.screen_name, "
                + "b.seat_numbers, b.total_amount, b.booking_date, b.rfid_verified, b.rfid_uid, b.booking_status "
                + "FROM bookings b "
                + "JOIN customers c ON b.customer_id = c.customer_id "
                + "JOIN movies m ON b.movie_id = m.movie_id "
                + "JOIN shows s ON b.show_id = s.show_id "
                + "WHERE b.booking_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, bookingId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    lblBookingId.setText(rs.getString("booking_id"));
                    lblCustomer.setText(rs.getString("full_name"));
                    lblMovie.setText(rs.getString("movie_name"));
                    lblShowTime.setText(rs.getString("show_time") + " (" + rs.getString("screen_name") + ")");
                    lblSeats.setText(rs.getString("seat_numbers"));
                    lblPrice.setText(String.format("Rs. %.2f", rs.getDouble("total_amount")));
                    Timestamp ts = rs.getTimestamp("booking_date");
                    lblDate.setText(ts != null ? new SimpleDateFormat("dd MMM yyyy, hh:mm a").format(ts) : "-");
                    boolean verified = rs.getInt("rfid_verified") == 1;
                    String status = verified ? "VERIFIED (" + rs.getString("booking_status") + ")" : "NOT VERIFIED (" + rs.getString("booking_status") + ")";
                    lblRfidStatus.setText(status);
                    lblRfidStatus.setForeground(verified ? Theme.SUCCESS_GREEN : Theme.WARNING_AMBER);
                    String uid = rs.getString("rfid_uid");
                    lblRfidUid.setText(uid != null && !uid.isEmpty() ? uid : "N/A");
                }
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error loading ticket details: " + ex.getMessage(),
                    "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void printCurrentTicket() {
        if ("-".equals(lblBookingId.getText())) {
            JOptionPane.showMessageDialog(this, "Please select a booking first.");
            return;
        }
        PrinterJob job = PrinterJob.getPrinterJob();
        job.setJobName("Ticket_" + lblBookingId.getText());
        job.setPrintable((graphics, pageFormat, pageIndex) -> {
            if (pageIndex > 0) return Printable.NO_SUCH_PAGE;
            Graphics2D g2 = (Graphics2D) graphics;
            g2.translate(pageFormat.getImageableX(), pageFormat.getImageableY());
            double scaleX = pageFormat.getImageableWidth() / ticketCardPanel.getWidth();
            double scaleY = pageFormat.getImageableHeight() / ticketCardPanel.getHeight();
            double scale = Math.min(1.0, Math.min(scaleX, scaleY));
            g2.scale(scale, scale);
            ticketCardPanel.printAll(g2);
            return Printable.PAGE_EXISTS;
        });
        if (job.printDialog()) {
            try {
                job.print();
                JOptionPane.showMessageDialog(this, "Ticket sent to printer successfully!");
            } catch (PrinterException ex) {
                JOptionPane.showMessageDialog(this, "Printing failed: " + ex.getMessage(),
                        "Print Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void saveCurrentTicketAsPdf() {
        String bookingId = lblBookingId.getText();
        if ("-".equals(bookingId)) {
            JOptionPane.showMessageDialog(this, "Please select a booking first.");
            return;
        }
        File defaultDir = new File("tickets");
        if (!defaultDir.exists()) defaultDir.mkdirs();

        JFileChooser chooser = new JFileChooser(defaultDir);
        chooser.setSelectedFile(new File(defaultDir, "Ticket_" + bookingId + ".pdf"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File out = chooser.getSelectedFile();
            if (!out.getName().toLowerCase().endsWith(".pdf")) {
                out = new File(out.getParentFile(), out.getName() + ".pdf");
            }
            try {
                SimplePdfWriter.writeTicketPdf(
                        out,
                        bookingId,
                        lblCustomer.getText(),
                        lblMovie.getText(),
                        lblShowTime.getText(),
                        lblSeats.getText(),
                        lblPrice.getText(),
                        lblDate.getText(),
                        lblRfidStatus.getText(),
                        lblRfidUid.getText()
                );
                JOptionPane.showMessageDialog(this,
                        "PDF Ticket saved successfully to:\n" + out.getAbsolutePath(),
                        "PDF Saved", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Could not save PDF: " + ex.getMessage(),
                        "PDF Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }
}
