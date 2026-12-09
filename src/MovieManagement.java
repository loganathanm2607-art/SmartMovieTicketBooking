import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.sql.*;

/**
 * Movie Management Module:
 * Allows admin to Add, Update, Delete, and View movies (with poster previews)
 * and automatically creates show timings & 40 seats in MySQL.
 */
public class MovieManagement extends JPanel {

    private final Runnable onDataChanged;
    private final DefaultTableModel tableModel;
    private final JTable movieTable;

    private final JTextField txtId = new JTextField();
    private final JTextField txtName = new JTextField();
    private final JTextField txtLanguage = new JTextField();
    private final JTextField txtDuration = new JTextField();
    private final JTextField txtGenre = new JTextField();
    private final JTextField txtShowTime = new JTextField();
    private final JTextField txtPrice = new JTextField();
    private final JTextField txtPosterPath = new JTextField();
    private final JLabel lblPosterPreview = new JLabel("No Poster", SwingConstants.CENTER);

    public MovieManagement(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
        setLayout(new BorderLayout(16, 16));
        setBackground(Theme.LIGHT_BLUE_BG);
        setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));

        // Top Header
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        JLabel title = new JLabel("Movie Management");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.TEXT_DARK);
        top.add(title, BorderLayout.WEST);

        JButton refreshBtn = Theme.createOutlineButton("Refresh List");
        refreshBtn.addActionListener(e -> loadMovies());
        top.add(refreshBtn, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        // Form Card (Left)
        JPanel formCard = Theme.createCardPanel();
        formCard.setLayout(new BorderLayout(12, 12));
        formCard.setPreferredSize(new Dimension(380, 0));

        JLabel formTitle = new JLabel("Movie Details");
        formTitle.setFont(Theme.FONT_SUBTITLE);
        formTitle.setForeground(Theme.TEXT_DARK);
        formCard.add(formTitle, BorderLayout.NORTH);

        JPanel fields = new JPanel(new GridBagLayout());
        fields.setBackground(Color.WHITE);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 4, 5, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        txtId.setEditable(false);
        txtId.setBackground(new Color(245, 247, 250));

        addFormRow(fields, gbc, 0, "Movie ID:", txtId);
        addFormRow(fields, gbc, 1, "Movie Name:", txtName);
        addFormRow(fields, gbc, 2, "Language:", txtLanguage);
        addFormRow(fields, gbc, 3, "Duration (min):", txtDuration);
        addFormRow(fields, gbc, 4, "Genre:", txtGenre);
        addFormRow(fields, gbc, 5, "Show Time:", txtShowTime);
        addFormRow(fields, gbc, 6, "Ticket Price (Rs):", txtPrice);

        // Poster chooser row
        gbc.gridx = 0; gbc.gridy = 7; gbc.weightx = 0.35;
        fields.add(new JLabel("Poster Path:"), gbc);
        JPanel posterRow = new JPanel(new BorderLayout(4, 0));
        posterRow.setBackground(Color.WHITE);
        posterRow.add(txtPosterPath, BorderLayout.CENTER);
        JButton browseBtn = Theme.createOutlineButton("...");
        browseBtn.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        browseBtn.addActionListener(e -> choosePoster());
        posterRow.add(browseBtn, BorderLayout.EAST);
        gbc.gridx = 1; gbc.weightx = 0.65;
        fields.add(posterRow, gbc);

        // Poster preview box
        lblPosterPreview.setPreferredSize(new Dimension(140, 140));
        lblPosterPreview.setBorder(BorderFactory.createLineBorder(Theme.CARD_BORDER));
        lblPosterPreview.setForeground(Theme.TEXT_MUTED);
        gbc.gridx = 0; gbc.gridy = 8; gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.NONE;
        gbc.anchor = GridBagConstraints.CENTER;
        gbc.insets = new Insets(10, 4, 4, 4);
        fields.add(lblPosterPreview, gbc);

        formCard.add(new JScrollPane(fields), BorderLayout.CENTER);

        // Buttons
        JPanel btnPanel = new JPanel(new GridLayout(2, 2, 8, 8));
        btnPanel.setBackground(Color.WHITE);
        JButton addBtn = Theme.createPrimaryButton("Add Movie");
        JButton updateBtn = Theme.createSuccessButton("Update Movie");
        JButton deleteBtn = Theme.createDangerButton("Delete Movie");
        JButton clearBtn = Theme.createOutlineButton("Clear Form");

        addBtn.addActionListener(e -> addMovie());
        updateBtn.addActionListener(e -> updateMovie());
        deleteBtn.addActionListener(e -> deleteMovie());
        clearBtn.addActionListener(e -> clearForm());

        btnPanel.add(addBtn);
        btnPanel.add(updateBtn);
        btnPanel.add(deleteBtn);
        btnPanel.add(clearBtn);
        formCard.add(btnPanel, BorderLayout.SOUTH);

        // Table Card (Right)
        String[] cols = {"Movie ID", "Movie Name", "Language", "Duration (min)", "Genre", "Show Time", "Ticket Price", "Poster"};
        tableModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
        movieTable = new JTable(tableModel);
        Theme.styleTable(movieTable);
        movieTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        movieTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                populateFormFromSelection();
            }
        });

        JPanel tableCard = Theme.createCardPanel();
        tableCard.setLayout(new BorderLayout(8, 8));
        JLabel tblTitle = new JLabel("All Movies (Select a row to edit or delete)");
        tblTitle.setFont(Theme.FONT_SUBTITLE);
        tblTitle.setForeground(Theme.TEXT_DARK);
        tableCard.add(tblTitle, BorderLayout.NORTH);
        tableCard.add(new JScrollPane(movieTable), BorderLayout.CENTER);

        add(formCard, BorderLayout.WEST);
        add(tableCard, BorderLayout.CENTER);

        loadMovies();
    }

    private void addFormRow(JPanel panel, GridBagConstraints gbc, int row, String label, JTextField field) {
        gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0.35;
        JLabel lbl = new JLabel(label);
        lbl.setFont(Theme.FONT_BODY_BOLD);
        lbl.setForeground(Theme.TEXT_DARK);
        panel.add(lbl, gbc);

        gbc.gridx = 1; gbc.weightx = 0.65;
        field.setPreferredSize(new Dimension(180, 30));
        panel.add(field, gbc);
    }

    private void choosePoster() {
        JFileChooser chooser = new JFileChooser(new File("images"));
        chooser.setFileFilter(new FileNameExtensionFilter("Image Files (PNG, JPG)", "png", "jpg", "jpeg"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File file = chooser.getSelectedFile();
            txtPosterPath.setText(file.getPath());
            updatePosterPreview(file.getPath());
        }
    }

    private void updatePosterPreview(String path) {
        if (path == null || path.trim().isEmpty()) {
            lblPosterPreview.setIcon(null);
            lblPosterPreview.setText("No Poster");
            return;
        }
        File f = new File(path.trim());
        if (!f.exists()) {
            lblPosterPreview.setIcon(null);
            lblPosterPreview.setText("Poster Not Found");
            return;
        }
        ImageIcon icon = new ImageIcon(f.getAbsolutePath());
        Image scaled = icon.getImage().getScaledInstance(130, 130, Image.SCALE_SMOOTH);
        lblPosterPreview.setText("");
        lblPosterPreview.setIcon(new ImageIcon(scaled));
    }

    public void loadMovies() {
        tableModel.setRowCount(0);
        String sql = "SELECT movie_id, movie_name, language, duration_minutes, genre, show_time, ticket_price, poster_path "
                + "FROM movies WHERE is_active = 1 ORDER BY movie_id ASC";
        try (Connection conn = DatabaseConnection.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                tableModel.addRow(new Object[]{
                        rs.getInt("movie_id"),
                        rs.getString("movie_name"),
                        rs.getString("language"),
                        rs.getInt("duration_minutes"),
                        rs.getString("genre"),
                        rs.getString("show_time"),
                        String.format("%.2f", rs.getDouble("ticket_price")),
                        rs.getString("poster_path")
                });
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error loading movies: " + ex.getMessage(),
                    "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void populateFormFromSelection() {
        int row = movieTable.getSelectedRow();
        if (row < 0) return;
        txtId.setText(String.valueOf(tableModel.getValueAt(row, 0)));
        txtName.setText(String.valueOf(tableModel.getValueAt(row, 1)));
        txtLanguage.setText(String.valueOf(tableModel.getValueAt(row, 2)));
        txtDuration.setText(String.valueOf(tableModel.getValueAt(row, 3)));
        txtGenre.setText(String.valueOf(tableModel.getValueAt(row, 4)));
        txtShowTime.setText(String.valueOf(tableModel.getValueAt(row, 5)));
        txtPrice.setText(String.valueOf(tableModel.getValueAt(row, 6)));
        Object poster = tableModel.getValueAt(row, 7);
        String posterStr = poster == null ? "" : poster.toString();
        txtPosterPath.setText(posterStr);
        updatePosterPreview(posterStr);
    }

    private void addMovie() {
        if (!validateInputs()) return;
        String name = txtName.getText().trim();
        String lang = txtLanguage.getText().trim();
        int duration = Integer.parseInt(txtDuration.getText().trim());
        String genre = txtGenre.getText().trim().isEmpty() ? "Drama" : txtGenre.getText().trim();
        String showTime = txtShowTime.getText().trim();
        double price = Double.parseDouble(txtPrice.getText().trim());
        String poster = txtPosterPath.getText().trim().isEmpty() ? "images/poster_default.png" : txtPosterPath.getText().trim();

        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO movies (movie_name, language, duration_minutes, genre, show_time, ticket_price, poster_path) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, name);
                ps.setString(2, lang);
                ps.setInt(3, duration);
                ps.setString(4, genre);
                ps.setString(5, showTime);
                ps.setDouble(6, price);
                ps.setString(7, poster);
                ps.executeUpdate();

                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        int movieId = keys.getInt(1);
                        DatabaseConnection.createShowAndSeats(conn, movieId, showTime, "Screen 1", price);
                    }
                }
                conn.commit();
                JOptionPane.showMessageDialog(this, "Movie added along with Screen 1 show & 40 seats!");
                clearForm();
                loadMovies();
                if (onDataChanged != null) onDataChanged.run();
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            }
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Failed to add movie: " + ex.getMessage(),
                    "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void updateMovie() {
        if (txtId.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Select a movie from the table to update.");
            return;
        }
        if (!validateInputs()) return;

        int id = Integer.parseInt(txtId.getText().trim());
        String name = txtName.getText().trim();
        String lang = txtLanguage.getText().trim();
        int duration = Integer.parseInt(txtDuration.getText().trim());
        String genre = txtGenre.getText().trim().isEmpty() ? "Drama" : txtGenre.getText().trim();
        String showTime = txtShowTime.getText().trim();
        double price = Double.parseDouble(txtPrice.getText().trim());
        String poster = txtPosterPath.getText().trim();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE movies SET movie_name=?, language=?, duration_minutes=?, genre=?, show_time=?, ticket_price=?, poster_path=? WHERE movie_id=?")) {
            ps.setString(1, name);
            ps.setString(2, lang);
            ps.setInt(3, duration);
            ps.setString(4, genre);
            ps.setString(5, showTime);
            ps.setDouble(6, price);
            ps.setString(7, poster);
            ps.setInt(8, id);
            ps.executeUpdate();

            try (PreparedStatement showPs = conn.prepareStatement(
                    "UPDATE shows SET ticket_price=? WHERE movie_id=?")) {
                showPs.setDouble(1, price);
                showPs.setInt(2, id);
                showPs.executeUpdate();
            }

            JOptionPane.showMessageDialog(this, "Movie updated successfully!");
            loadMovies();
            if (onDataChanged != null) onDataChanged.run();
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Failed to update movie: " + ex.getMessage(),
                    "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void deleteMovie() {
        if (txtId.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Select a movie from the table to delete.");
            return;
        }
        int id = Integer.parseInt(txtId.getText().trim());
        int confirm = JOptionPane.showConfirmDialog(this,
                "Delete movie '" + txtName.getText() + "'?\n(Movies with existing bookings will be archived instead of hard-deleted.)",
                "Confirm Delete", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) return;

        try (Connection conn = DatabaseConnection.getConnection()) {
            // Check if bookings exist for this movie
            try (PreparedStatement check = conn.prepareStatement("SELECT COUNT(*) FROM bookings WHERE movie_id = ?")) {
                check.setInt(1, id);
                try (ResultSet rs = check.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) {
                        try (PreparedStatement archive = conn.prepareStatement("UPDATE movies SET is_active = 0 WHERE movie_id = ?")) {
                            archive.setInt(1, id);
                            archive.executeUpdate();
                        }
                        JOptionPane.showMessageDialog(this,
                                "Movie had past bookings, so it was archived (hidden from new bookings) to preserve booking history.");
                    } else {
                        try (PreparedStatement del = conn.prepareStatement("DELETE FROM movies WHERE movie_id = ?")) {
                            del.setInt(1, id);
                            del.executeUpdate();
                        }
                        JOptionPane.showMessageDialog(this, "Movie deleted successfully!");
                    }
                }
            }
            clearForm();
            loadMovies();
            if (onDataChanged != null) onDataChanged.run();
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this, "Error deleting movie: " + ex.getMessage(),
                    "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private boolean validateInputs() {
        if (txtName.getText().trim().isEmpty() || txtLanguage.getText().trim().isEmpty()
                || txtShowTime.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Movie Name, Language, and Show Time are required.");
            return false;
        }
        try {
            int dur = Integer.parseInt(txtDuration.getText().trim());
            double price = Double.parseDouble(txtPrice.getText().trim());
            if (dur <= 0 || price <= 0) {
                JOptionPane.showMessageDialog(this, "Duration and Ticket Price must be positive numbers.");
                return false;
            }
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Please enter valid numeric values for Duration and Ticket Price.");
            return false;
        }
        return true;
    }

    private void clearForm() {
        txtId.setText("");
        txtName.setText("");
        txtLanguage.setText("");
        txtDuration.setText("");
        txtGenre.setText("");
        txtShowTime.setText("");
        txtPrice.setText("");
        txtPosterPath.setText("");
        updatePosterPreview("");
        movieTable.clearSelection();
    }
}
