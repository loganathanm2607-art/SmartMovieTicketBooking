import java.sql.*;

/**
 * Handles MySQL JDBC connections, automatic database & schema creation,
 * and initial demo data seeding.
 */
public class DatabaseConnection {

    private static String jdbcParams() {
        boolean useSsl = Boolean.parseBoolean(AppConfig.get("db.ssl", "false").trim());
        return "?useSSL=" + useSsl + "&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    }

    public static String getServerUrl() {
        String host = AppConfig.get("db.host", "localhost");
        String port = AppConfig.get("db.port", "3306");
        return "jdbc:mysql://" + host + ":" + port + "/" + jdbcParams();
    }

    public static String getDatabaseUrl() {
        String host = AppConfig.get("db.host", "localhost");
        String port = AppConfig.get("db.port", "3306");
        String dbName = AppConfig.get("db.name", "movie_ticket_db");
        return "jdbc:mysql://" + host + ":" + port + "/" + dbName + jdbcParams();
    }

    public static Connection getConnection() throws SQLException {
        String user = AppConfig.get("db.user", "root");
        String password = AppConfig.get("db.password", "");
        return DriverManager.getConnection(getDatabaseUrl(), user, password);
    }

    /**
     * Tests server connectivity, creates movie_ticket_db if missing,
     * creates all 8 required tables, and seeds sample records on first run.
     */
    public static void initializeDatabase() throws SQLException {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("MySQL JDBC driver not found in libraries/. Ensure mysql-connector-j JAR is on classpath.", e);
        }

        String user = AppConfig.get("db.user", "root");
        String password = AppConfig.get("db.password", "");
        String dbName = AppConfig.get("db.name", "movie_ticket_db");

        // 1. Create database if it does not exist (skip gracefully if cloud DB user lacks CREATE DATABASE privilege)
        try (Connection serverConn = DriverManager.getConnection(getServerUrl(), user, password);
             Statement st = serverConn.createStatement()) {
            st.executeUpdate("CREATE DATABASE IF NOT EXISTS `" + dbName + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        } catch (SQLException ignored) {
            // Managed cloud MySQL providers (e.g., Aiven/Clever Cloud) often pre-create the schema
        }

        // 2. Create all 8 tables inside movie_ticket_db
        try (Connection conn = getConnection(); Statement st = conn.createStatement()) {
            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS admin ("
                    + "admin_id INT AUTO_INCREMENT PRIMARY KEY, "
                    + "username VARCHAR(50) NOT NULL UNIQUE, "
                    + "password_hash VARCHAR(255) NOT NULL, "
                    + "full_name VARCHAR(100) NOT NULL, "
                    + "role VARCHAR(30) NOT NULL DEFAULT 'ADMIN', "
                    + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP"
                    + ") ENGINE=InnoDB"
            );

            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS customers ("
                    + "customer_id INT AUTO_INCREMENT PRIMARY KEY, "
                    + "full_name VARCHAR(100) NOT NULL, "
                    + "email VARCHAR(120) UNIQUE, "
                    + "phone VARCHAR(20) NOT NULL, "
                    + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP"
                    + ") ENGINE=InnoDB"
            );

            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS movies ("
                    + "movie_id INT AUTO_INCREMENT PRIMARY KEY, "
                    + "movie_name VARCHAR(150) NOT NULL, "
                    + "language VARCHAR(50) NOT NULL, "
                    + "duration_minutes INT NOT NULL, "
                    + "genre VARCHAR(60) NOT NULL DEFAULT 'Drama', "
                    + "show_time VARCHAR(50) NOT NULL, "
                    + "ticket_price DECIMAL(10, 2) NOT NULL, "
                    + "poster_path VARCHAR(255) DEFAULT NULL, "
                    + "is_active TINYINT(1) NOT NULL DEFAULT 1, "
                    + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP"
                    + ") ENGINE=InnoDB"
            );

            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS shows ("
                    + "show_id INT AUTO_INCREMENT PRIMARY KEY, "
                    + "movie_id INT NOT NULL, "
                    + "show_date DATE NOT NULL, "
                    + "show_time VARCHAR(30) NOT NULL, "
                    + "screen_name VARCHAR(50) NOT NULL DEFAULT 'Screen 1', "
                    + "total_seats INT NOT NULL DEFAULT 40, "
                    + "ticket_price DECIMAL(10, 2) NOT NULL, "
                    + "CONSTRAINT fk_shows_movie FOREIGN KEY (movie_id) REFERENCES movies(movie_id) ON DELETE CASCADE ON UPDATE CASCADE, "
                    + "CONSTRAINT uq_movie_show UNIQUE (movie_id, show_date, show_time, screen_name)"
                    + ") ENGINE=InnoDB"
            );

            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS rfid_cards ("
                    + "card_id INT AUTO_INCREMENT PRIMARY KEY, "
                    + "card_uid VARCHAR(32) NOT NULL UNIQUE, "
                    + "card_label VARCHAR(80) NOT NULL, "
                    + "customer_id INT DEFAULT NULL, "
                    + "pin_hash VARCHAR(255) DEFAULT NULL, "
                    + "status ENUM('ACTIVE', 'BLOCKED', 'UNASSIGNED') NOT NULL DEFAULT 'ACTIVE', "
                    + "last_scanned_at TIMESTAMP NULL DEFAULT NULL, "
                    + "registered_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT fk_rfid_customer FOREIGN KEY (customer_id) REFERENCES customers(customer_id) ON DELETE SET NULL ON UPDATE CASCADE"
                    + ") ENGINE=InnoDB"
            );

            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS bookings ("
                    + "booking_id VARCHAR(24) PRIMARY KEY, "
                    + "customer_id INT NOT NULL, "
                    + "movie_id INT NOT NULL, "
                    + "show_id INT NOT NULL, "
                    + "seat_numbers VARCHAR(255) NOT NULL, "
                    + "seat_count INT NOT NULL, "
                    + "total_amount DECIMAL(10, 2) NOT NULL, "
                    + "rfid_card_id INT DEFAULT NULL, "
                    + "rfid_uid VARCHAR(32) DEFAULT NULL, "
                    + "rfid_verified TINYINT(1) NOT NULL DEFAULT 0, "
                    + "booking_status ENUM('PENDING_RFID', 'CONFIRMED', 'CANCELLED', 'FAILED') NOT NULL DEFAULT 'PENDING_RFID', "
                    + "booking_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                    + "verified_at TIMESTAMP NULL DEFAULT NULL, "
                    + "CONSTRAINT fk_bookings_customer FOREIGN KEY (customer_id) REFERENCES customers(customer_id) ON DELETE RESTRICT ON UPDATE CASCADE, "
                    + "CONSTRAINT fk_bookings_movie FOREIGN KEY (movie_id) REFERENCES movies(movie_id) ON DELETE RESTRICT ON UPDATE CASCADE, "
                    + "CONSTRAINT fk_bookings_show FOREIGN KEY (show_id) REFERENCES shows(show_id) ON DELETE RESTRICT ON UPDATE CASCADE, "
                    + "CONSTRAINT fk_bookings_rfid FOREIGN KEY (rfid_card_id) REFERENCES rfid_cards(card_id) ON DELETE SET NULL ON UPDATE CASCADE"
                    + ") ENGINE=InnoDB"
            );

            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS seats ("
                    + "seat_id INT AUTO_INCREMENT PRIMARY KEY, "
                    + "show_id INT NOT NULL, "
                    + "seat_number VARCHAR(10) NOT NULL, "
                    + "seat_row CHAR(1) NOT NULL, "
                    + "seat_col INT NOT NULL, "
                    + "status ENUM('AVAILABLE', 'BOOKED') NOT NULL DEFAULT 'AVAILABLE', "
                    + "booking_id VARCHAR(24) DEFAULT NULL, "
                    + "CONSTRAINT fk_seats_show FOREIGN KEY (show_id) REFERENCES shows(show_id) ON DELETE CASCADE ON UPDATE CASCADE, "
                    + "CONSTRAINT fk_seats_booking FOREIGN KEY (booking_id) REFERENCES bookings(booking_id) ON DELETE SET NULL ON UPDATE CASCADE, "
                    + "CONSTRAINT uq_show_seat UNIQUE (show_id, seat_number)"
                    + ") ENGINE=InnoDB"
            );

            st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS payments ("
                    + "payment_id INT AUTO_INCREMENT PRIMARY KEY, "
                    + "booking_id VARCHAR(24) NOT NULL, "
                    + "customer_id INT NOT NULL, "
                    + "amount DECIMAL(10, 2) NOT NULL, "
                    + "payment_method ENUM('RFID_WALLET', 'CARD', 'CASH', 'UPI') NOT NULL DEFAULT 'RFID_WALLET', "
                    + "payment_status ENUM('PENDING', 'PAID', 'FAILED', 'REFUNDED') NOT NULL DEFAULT 'PENDING', "
                    + "transaction_ref VARCHAR(64) NOT NULL UNIQUE, "
                    + "payment_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT fk_payments_booking FOREIGN KEY (booking_id) REFERENCES bookings(booking_id) ON DELETE CASCADE ON UPDATE CASCADE, "
                    + "CONSTRAINT fk_payments_customer FOREIGN KEY (customer_id) REFERENCES customers(customer_id) ON DELETE RESTRICT ON UPDATE CASCADE"
                    + ") ENGINE=InnoDB"
            );

            seedInitialData(conn);
        }
    }

    private static void seedInitialData(Connection conn) throws SQLException {
        // Seed default admin if admin table is empty
        if (isTableEmpty(conn, "admin")) {
            String sql = "INSERT INTO admin (username, password_hash, full_name, role) VALUES (?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, "admin");
                ps.setString(2, PasswordUtil.hashPassword("admin123"));
                ps.setString(3, "System Administrator");
                ps.setString(4, "ADMIN");
                ps.executeUpdate();
            }
        }

        // Seed sample customers
        if (isTableEmpty(conn, "customers")) {
            try (Statement st = conn.createStatement()) {
                st.executeUpdate(
                        "INSERT INTO customers (full_name, email, phone) VALUES "
                        + "('Aarav Sharma', 'aarav.sharma@example.com', '9876543210'),"
                        + "('Priya Nair', 'priya.nair@example.com', '9876501234'),"
                        + "('Rahul Verma', 'rahul.verma@example.com', '9845011223')"
                );
            }
        }

        // Seed configurable hardware RFID cards (White card & Blue keychain)
        if (isTableEmpty(conn, "rfid_cards")) {
            String whiteUid = normalizeUid(AppConfig.get("rfid.white_card_uid", "09 AF 00 07"));
            String blueUid = normalizeUid(AppConfig.get("rfid.blue_keychain_uid", "A2 30 24 07"));
            String defaultPinHash = PasswordUtil.hashPassword("1234");

            String sql = "INSERT IGNORE INTO rfid_cards (card_uid, card_label, customer_id, pin_hash, status) VALUES (?, ?, ?, ?, 'ACTIVE')";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, whiteUid);
                ps.setString(2, "White RFID Card");
                ps.setInt(3, 1);
                ps.setString(4, defaultPinHash);
                ps.executeUpdate();

                ps.setString(1, blueUid);
                ps.setString(2, "Blue RFID Keychain");
                ps.setInt(3, 2);
                ps.setString(4, defaultPinHash);
                ps.executeUpdate();
            }
        }

        // Seed sample movies, shows, and 40 seats per show
        if (isTableEmpty(conn, "movies")) {
            Object[][] sampleMovies = {
                    {"Interstellar Horizons", "English", 165, "Sci-Fi", "10:30 AM", 250.00, "images/poster_interstellar.png"},
                    {"Vikramaditya: The Shield", "Hindi", 148, "Action", "02:00 PM", 220.00, "images/poster_vikramaditya.png"},
                    {"Kaveri Dreams", "Tamil", 135, "Drama", "06:15 PM", 180.00, "images/poster_kaveri.png"},
                    {"Cyber Pulse 2099", "English", 142, "Thriller", "09:30 PM", 280.00, "images/poster_cyberpulse.png"}
            };

            String insertMovie = "INSERT INTO movies (movie_name, language, duration_minutes, genre, show_time, ticket_price, poster_path) VALUES (?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(insertMovie, Statement.RETURN_GENERATED_KEYS)) {
                for (int i = 0; i < sampleMovies.length; i++) {
                    Object[] m = sampleMovies[i];
                    ps.setString(1, (String) m[0]);
                    ps.setString(2, (String) m[1]);
                    ps.setInt(3, (Integer) m[2]);
                    ps.setString(4, (String) m[3]);
                    ps.setString(5, (String) m[4]);
                    ps.setDouble(6, (Double) m[5]);
                    ps.setString(7, (String) m[6]);
                    ps.executeUpdate();

                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            int movieId = rs.getInt(1);
                            String screen = "Screen " + ((i % 2) + 1);
                            createShowAndSeats(conn, movieId, (String) m[4], screen, (Double) m[5]);
                            if (i == 0) {
                                // Add an evening show for the first movie as well
                                createShowAndSeats(conn, movieId, "04:30 PM", "Screen 2", (Double) m[5]);
                            }
                        }
                    }
                }
            }
        }

        // Seed one sample confirmed booking so Dashboard & Reports show live data immediately
        if (isTableEmpty(conn, "bookings")) {
            seedSampleBooking(conn);
        }
    }

    public static int createShowAndSeats(Connection conn, int movieId, String showTime, String screenName, double price) throws SQLException {
        String insertShow = "INSERT INTO shows (movie_id, show_date, show_time, screen_name, total_seats, ticket_price) VALUES (?, CURDATE(), ?, ?, 40, ?)";
        int showId = -1;
        try (PreparedStatement ps = conn.prepareStatement(insertShow, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, movieId);
            ps.setString(2, showTime);
            ps.setString(3, screenName);
            ps.setDouble(4, price);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    showId = rs.getInt(1);
                }
            }
        }
        if (showId > 0) {
            generateSeatsForShow(conn, showId);
        }
        return showId;
    }

    public static void generateSeatsForShow(Connection conn, int showId) throws SQLException {
        String insertSeat = "INSERT IGNORE INTO seats (show_id, seat_number, seat_row, seat_col, status) VALUES (?, ?, ?, ?, 'AVAILABLE')";
        char[] rows = {'A', 'B', 'C', 'D', 'E'};
        try (PreparedStatement ps = conn.prepareStatement(insertSeat)) {
            for (char row : rows) {
                for (int col = 1; col <= 8; col++) {
                    ps.setInt(1, showId);
                    ps.setString(2, row + String.valueOf(col));
                    ps.setString(3, String.valueOf(row));
                    ps.setInt(4, col);
                    ps.addBatch();
                }
            }
            ps.executeBatch();
        }
    }

    private static void seedSampleBooking(Connection conn) throws SQLException {
        Integer showId = null;
        Integer movieId = null;
        double price = 250.0;
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT show_id, movie_id, ticket_price FROM shows ORDER BY show_id ASC LIMIT 1")) {
            if (rs.next()) {
                showId = rs.getInt("show_id");
                movieId = rs.getInt("movie_id");
                price = rs.getDouble("ticket_price");
            }
        }
        if (showId == null) return;

        Integer cardId = null;
        String cardUid = null;
        Integer customerId = 1;
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT card_id, card_uid, customer_id FROM rfid_cards ORDER BY card_id ASC LIMIT 1")) {
            if (rs.next()) {
                cardId = rs.getInt("card_id");
                cardUid = rs.getString("card_uid");
                if (rs.getObject("customer_id") != null) {
                    customerId = rs.getInt("customer_id");
                }
            }
        }

        String bookingId = "BK-DEMO-1001";
        double total = price * 2;
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT IGNORE INTO bookings (booking_id, customer_id, movie_id, show_id, seat_numbers, seat_count, total_amount, rfid_card_id, rfid_uid, rfid_verified, booking_status, verified_at) "
                + "VALUES (?, ?, ?, ?, 'A1, A2', 2, ?, ?, ?, 1, 'CONFIRMED', NOW())")) {
            ps.setString(1, bookingId);
            ps.setInt(2, customerId);
            ps.setInt(3, movieId);
            ps.setInt(4, showId);
            ps.setDouble(5, total);
            if (cardId != null) ps.setInt(6, cardId); else ps.setNull(6, Types.INTEGER);
            ps.setString(7, cardUid);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE seats SET status = 'BOOKED', booking_id = ? WHERE show_id = ? AND seat_number IN ('A1', 'A2')")) {
            ps.setString(1, bookingId);
            ps.setInt(2, showId);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT IGNORE INTO payments (booking_id, customer_id, amount, payment_method, payment_status, transaction_ref) "
                + "VALUES (?, ?, ?, 'RFID_WALLET', 'PAID', 'TXN-DEMO-1001')")) {
            ps.setString(1, bookingId);
            ps.setInt(2, customerId);
            ps.setDouble(3, total);
            ps.executeUpdate();
        }
    }

    private static boolean isTableEmpty(Connection conn, String tableName) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + tableName)) {
            return rs.next() && rs.getInt(1) == 0;
        }
    }

    /**
     * Normalizes an RFID UID string such as "09af0007", "09-AF-00-07", or "9 AF 0 7" into "09 AF 00 07".
     */
    public static String normalizeUid(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim().toUpperCase();
        if (trimmed.isEmpty()) return "";

        // Handle space/colon/hyphen-separated byte tokens (including single-digit hex from Serial.print(b, HEX))
        if (trimmed.matches("^[0-9A-F]{1,2}([\\s:-]+[0-9A-F]{1,2})+$")) {
            String[] parts = trimmed.split("[\\s:-]+");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) sb.append(" ");
                if (parts[i].length() == 1) sb.append('0');
                sb.append(parts[i]);
            }
            return sb.toString();
        }

        String hex = trimmed.replaceAll("[^0-9A-F]", "");
        if (hex.isEmpty()) return trimmed;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hex.length(); i += 2) {
            if (i > 0) sb.append(" ");
            sb.append(hex, i, Math.min(i + 2, hex.length()));
        }
        return sb.toString();
    }
}
