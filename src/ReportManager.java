import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.sql.*;

/**
 * Reports Module:
 * Displays Daily Bookings, Movie-wise Bookings, Customer Booking History,
 * Payment Reports, and Total Ticket Sales, with CSV export to reports/.
 */
public class ReportManager extends JPanel {

    private final JLabel lblTotalSales = new JLabel("Rs. 0.00");
    private final JLabel lblConfirmedCount = new JLabel("0");
    private final JLabel lblTicketsSold = new JLabel("0");

    private final DefaultTableModel dailyModel;
    private final DefaultTableModel movieModel;
    private final DefaultTableModel customerModel;
    private final DefaultTableModel paymentModel;
    private final JTabbedPane tabbedPane = new JTabbedPane();

    public ReportManager() {
        setLayout(new BorderLayout(16, 16));
        setBackground(Theme.LIGHT_BLUE_BG);
        setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));

        // Header
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        JLabel title = new JLabel("Booking & Sales Reports");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.TEXT_DARK);
        top.add(title, BorderLayout.WEST);

        JPanel btnGroup = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btnGroup.setOpaque(false);
        JButton exportBtn = Theme.createPrimaryButton("Export Current Tab to CSV");
        exportBtn.addActionListener(e -> exportActiveTabCsv());
        JButton refreshBtn = Theme.createOutlineButton("Refresh Reports");
        refreshBtn.addActionListener(e -> loadAllReports());
        btnGroup.add(exportBtn);
        btnGroup.add(refreshBtn);
        top.add(btnGroup, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        // Summary KPI strip
        JPanel kpiStrip = new JPanel(new GridLayout(1, 3, 14, 14));
        kpiStrip.setOpaque(false);
        kpiStrip.add(makeKpiCard("Total Ticket Sales (Paid)", lblTotalSales, Theme.SUCCESS_GREEN));
        kpiStrip.add(makeKpiCard("Total Confirmed Bookings", lblConfirmedCount, Theme.PRIMARY_BLUE));
        kpiStrip.add(makeKpiCard("Total Seats Sold", lblTicketsSold, Theme.ACCENT_BLUE));

        // Tables for 4 report views
        dailyModel = nonEditableModel(new String[]{"Booking Date", "Total Bookings", "Seats Sold", "Total Revenue (Rs)"});
        movieModel = nonEditableModel(new String[]{"Movie Name", "Language", "Bookings", "Seats Sold", "Total Revenue (Rs)"});
        customerModel = nonEditableModel(new String[]{"Booking ID", "Customer Name", "Phone", "Movie", "Seats", "RFID UID", "Status", "Amount (Rs)", "Date"});
        paymentModel = nonEditableModel(new String[]{"Payment ID", "Booking ID", "Customer", "Method", "Status", "Transaction Ref", "Amount (Rs)", "Payment Date"});

        tabbedPane.setFont(Theme.FONT_BODY_BOLD);
        tabbedPane.addTab("Daily Bookings", wrapTable(dailyModel));
        tabbedPane.addTab("Movie-wise Bookings", wrapTable(movieModel));
        tabbedPane.addTab("Customer Booking History", wrapTable(customerModel));
        tabbedPane.addTab("Payment Reports", wrapTable(paymentModel));

        JPanel centerWrap = new JPanel(new BorderLayout(14, 14));
        centerWrap.setOpaque(false);
        centerWrap.add(kpiStrip, BorderLayout.NORTH);
        centerWrap.add(tabbedPane, BorderLayout.CENTER);
        add(centerWrap, BorderLayout.CENTER);

        loadAllReports();
    }

    private JPanel makeKpiCard(String label, JLabel valueLbl, Color accent) {
        JPanel card = Theme.createCardPanel();
        card.setLayout(new BorderLayout(6, 6));
        JLabel title = new JLabel(label);
        title.setFont(Theme.FONT_BODY_BOLD);
        title.setForeground(Theme.TEXT_MUTED);
        valueLbl.setFont(Theme.FONT_KPI);
        valueLbl.setForeground(accent);
        card.add(title, BorderLayout.NORTH);
        card.add(valueLbl, BorderLayout.CENTER);
        return card;
    }

    private DefaultTableModel nonEditableModel(String[] cols) {
        return new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
    }

    private JScrollPane wrapTable(DefaultTableModel model) {
        JTable t = new JTable(model);
        Theme.styleTable(t);
        return new JScrollPane(t);
    }

    public void loadAllReports() {
        dailyModel.setRowCount(0);
        movieModel.setRowCount(0);
        customerModel.setRowCount(0);
        paymentModel.setRowCount(0);

        try (Connection conn = DatabaseConnection.getConnection()) {
            // Summary KPIs
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT COUNT(*) AS cnt, COALESCE(SUM(seat_count),0) AS seats, COALESCE(SUM(total_amount),0) AS sales "
                         + "FROM bookings WHERE booking_status = 'CONFIRMED'")) {
                if (rs.next()) {
                    lblConfirmedCount.setText(String.valueOf(rs.getInt("cnt")));
                    lblTicketsSold.setText(String.valueOf(rs.getInt("seats")));
                    lblTotalSales.setText(String.format("Rs. %.2f", rs.getDouble("sales")));
                }
            }

            // 1. Daily Bookings
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT DATE(booking_date) AS bdate, COUNT(*) AS cnt, SUM(seat_count) AS seats, SUM(total_amount) AS rev "
                         + "FROM bookings WHERE booking_status = 'CONFIRMED' GROUP BY DATE(booking_date) ORDER BY bdate DESC")) {
                while (rs.next()) {
                    dailyModel.addRow(new Object[]{
                            rs.getString("bdate"),
                            rs.getInt("cnt"),
                            rs.getInt("seats"),
                            String.format("%.2f", rs.getDouble("rev"))
                    });
                }
            }

            // 2. Movie-wise Bookings
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT m.movie_name, m.language, COUNT(b.booking_id) AS cnt, COALESCE(SUM(b.seat_count),0) AS seats, "
                         + "COALESCE(SUM(b.total_amount),0) AS rev "
                         + "FROM movies m LEFT JOIN bookings b ON m.movie_id = b.movie_id AND b.booking_status = 'CONFIRMED' "
                         + "GROUP BY m.movie_id, m.movie_name, m.language ORDER BY rev DESC")) {
                while (rs.next()) {
                    movieModel.addRow(new Object[]{
                            rs.getString("movie_name"),
                            rs.getString("language"),
                            rs.getInt("cnt"),
                            rs.getInt("seats"),
                            String.format("%.2f", rs.getDouble("rev"))
                    });
                }
            }

            // 3. Customer Booking History
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT b.booking_id, c.full_name, c.phone, m.movie_name, b.seat_numbers, b.rfid_uid, "
                         + "b.booking_status, b.total_amount, b.booking_date "
                         + "FROM bookings b "
                         + "JOIN customers c ON b.customer_id = c.customer_id "
                         + "JOIN movies m ON b.movie_id = m.movie_id "
                         + "ORDER BY b.booking_date DESC")) {
                while (rs.next()) {
                    customerModel.addRow(new Object[]{
                            rs.getString("booking_id"),
                            rs.getString("full_name"),
                            rs.getString("phone"),
                            rs.getString("movie_name"),
                            rs.getString("seat_numbers"),
                            rs.getString("rfid_uid") != null ? rs.getString("rfid_uid") : "-",
                            rs.getString("booking_status"),
                            String.format("%.2f", rs.getDouble("total_amount")),
                            rs.getTimestamp("booking_date")
                    });
                }
            }

            // 4. Payment Reports
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT p.payment_id, p.booking_id, c.full_name, p.payment_method, p.payment_status, "
                         + "p.transaction_ref, p.amount, p.payment_date "
                         + "FROM payments p JOIN customers c ON p.customer_id = c.customer_id ORDER BY p.payment_date DESC")) {
                while (rs.next()) {
                    paymentModel.addRow(new Object[]{
                            rs.getInt("payment_id"),
                            rs.getString("booking_id"),
                            rs.getString("full_name"),
                            rs.getString("payment_method"),
                            rs.getString("payment_status"),
                            rs.getString("transaction_ref"),
                            String.format("%.2f", rs.getDouble("amount")),
                            rs.getTimestamp("payment_date")
                    });
                }
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error loading reports: " + ex.getMessage(),
                    "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void exportActiveTabCsv() {
        int idx = tabbedPane.getSelectedIndex();
        String tabName = tabbedPane.getTitleAt(idx).replaceAll("\\s+", "_");
        DefaultTableModel[] models = {dailyModel, movieModel, customerModel, paymentModel};
        DefaultTableModel model = models[idx];

        File reportsDir = new File("reports");
        if (!reportsDir.exists()) reportsDir.mkdirs();

        File out = new File(reportsDir, tabName + "_" + System.currentTimeMillis() + ".csv");
        try (PrintWriter pw = new PrintWriter(new FileWriter(out, StandardCharsets.UTF_8))) {
            for (int c = 0; c < model.getColumnCount(); c++) {
                if (c > 0) pw.print(",");
                pw.print("\"" + model.getColumnName(c).replace("\"", "\"\"") + "\"");
            }
            pw.println();
            for (int r = 0; r < model.getRowCount(); r++) {
                for (int c = 0; c < model.getColumnCount(); c++) {
                    if (c > 0) pw.print(",");
                    Object val = model.getValueAt(r, c);
                    String str = val == null ? "" : val.toString();
                    pw.print("\"" + str.replace("\"", "\"\"") + "\"");
                }
                pw.println();
            }
            JOptionPane.showMessageDialog(this, "Report exported to:\n" + out.getAbsolutePath(),
                    "CSV Exported", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex.getMessage(),
                    "Export Error", JOptionPane.ERROR_MESSAGE);
        }
    }
}
