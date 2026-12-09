import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.sql.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * Built-in Java HTTP Web Server for deploying the Smart Movie Ticket Booking System
 * as a full-stack web application (Java + JDBC + MySQL + Browser Web Serial / jSerialComm).
 *
 * Run locally:  java -cp "build;libraries/*" WebServer
 * Cloud / Docker: honors PORT, DB_HOST, DB_PORT, DB_NAME, DB_USER, DB_PASSWORD env vars.
 */
public class WebServer {

    private static final Map<String, AdminSession> SESSIONS = new ConcurrentHashMap<>();
    private static final SerialCommunication SERVER_SERIAL = new SerialCommunication();
    private static volatile String lastServerScannedUid = "";
    private static volatile long lastServerScanEpoch = 0L;
    private static volatile String lastSerialLog = "Idle";

    public static void main(String[] args) throws Exception {
        AppConfig.load();

        try {
            DatabaseConnection.initializeDatabase();
            System.out.println("[WebServer] MySQL database movie_ticket_db initialized and ready.");
        } catch (SQLException ex) {
            System.err.println("[WebServer] Warning: Initial DB setup failed (check MySQL): " + ex.getMessage());
        }

        // Optional server-side serial listener (useful for local browser fallback on non-Chromium browsers)
        SERVER_SERIAL.addListener(new SerialCommunication.SerialListener() {
            @Override
            public void onUidScanned(String uid, boolean simulated) {
                lastServerScannedUid = uid;
                lastServerScanEpoch = System.currentTimeMillis();
                lastSerialLog = (simulated ? "[Simulated] " : "[ESP32] ") + "UID:" + uid;
            }

            @Override
            public void onConnectionChanged(boolean connected, String portName, String message) {
                lastSerialLog = message;
            }

            @Override
            public void onSerialLog(String message) {
                lastSerialLog = message;
            }
        });

        int port = resolvePort();
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.setExecutor(Executors.newFixedThreadPool(10));

        server.createContext("/api/health", ex -> handleSafe(ex, WebServer::handleHealth));
        server.createContext("/api/login", ex -> handleSafe(ex, WebServer::handleLogin));
        server.createContext("/api/logout", ex -> handleSafe(ex, WebServer::handleLogout));
        server.createContext("/api/dashboard", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleDashboard)));
        server.createContext("/api/movies", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleMovies)));
        server.createContext("/api/shows", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleShows)));
        server.createContext("/api/seats", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleSeats)));
        server.createContext("/api/customers", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleCustomers)));
        server.createContext("/api/rfid-cards", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleRfidCards)));
        server.createContext("/api/bookings/confirm", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleBookingConfirm)));
        server.createContext("/api/bookings", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleBookingsList)));
        server.createContext("/api/tickets/pdf", ex -> handleSafe(ex, WebServer::handleTicketPdf));
        server.createContext("/api/reports", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleReports)));
        server.createContext("/api/serial", ex -> handleSafe(ex, req -> requireAuth(req, WebServer::handleSerial)));
        server.createContext("/images", ex -> handleStaticDir(ex, "images", "/images"));
        server.createContext("/", ex -> handleStaticDir(ex, "web", ""));

        server.start();
        System.out.println("====================================================================");
        System.out.println("Smart Movie Ticket Booking Web App running at: http://localhost:" + port);
        System.out.println("Demo Admin Login: admin / admin123");
        System.out.println("====================================================================");
    }

    private static int resolvePort() {
        String envPort = System.getenv("PORT");
        if (envPort != null && !envPort.trim().isEmpty()) {
            try {
                return Integer.parseInt(envPort.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return AppConfig.getInt("web.port", 8080);
    }

    @FunctionalInterface
    interface RouteHandler {
        void handle(HttpExchange ex) throws Exception;
    }

    private static void handleSafe(HttpExchange ex, RouteHandler handler) throws IOException {
        addCorsHeaders(ex);
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(204, -1);
            return;
        }
        try {
            handler.handle(ex);
        } catch (IllegalArgumentException badReq) {
            sendJson(ex, 400, mapOf("error", badReq.getMessage()));
        } catch (SQLException sqlEx) {
            sendJson(ex, 500, mapOf("error", "Database error: " + sqlEx.getMessage()));
        } catch (Exception e) {
            e.printStackTrace();
            sendJson(ex, 500, mapOf("error", e.getMessage() != null ? e.getMessage() : "Internal Server Error"));
        }
    }

    private static void requireAuth(HttpExchange ex, RouteHandler next) throws Exception {
        String token = ex.getRequestHeaders().getFirst("X-Auth-Token");
        if (token == null || !SESSIONS.containsKey(token)) {
            sendJson(ex, 401, mapOf("error", "Unauthorized. Please sign in."));
            return;
        }
        next.handle(ex);
    }

    private static void handleHealth(HttpExchange ex) throws IOException {
        boolean dbOk = false;
        String dbError = null;
        try (Connection conn = DatabaseConnection.getConnection()) {
            dbOk = conn.isValid(2);
        } catch (SQLException e) {
            dbError = e.getMessage();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", dbOk ? "UP" : "DEGRADED");
        out.put("databaseConnected", dbOk);
        if (dbError != null) out.put("databaseError", dbError);
        out.put("whiteCardUid", AppConfig.get("rfid.white_card_uid", "09 AF 00 07"));
        out.put("blueKeychainUid", AppConfig.get("rfid.blue_keychain_uid", "A2 30 24 07"));
        sendJson(ex, 200, out);
    }

    private static void handleLogin(HttpExchange ex) throws Exception {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, mapOf("error", "Use POST"));
            return;
        }
        Map<String, Object> body = JsonUtil.parseObject(readBody(ex));
        String username = str(body.get("username")).trim();
        String password = str(body.get("password"));

        if (username.isEmpty() || password.isEmpty()) {
            sendJson(ex, 400, mapOf("error", "Username and password are required."));
            return;
        }

        // Ensure DB tables exist if MySQL just started
        DatabaseConnection.initializeDatabase();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT admin_id, full_name, password_hash, role FROM admin WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && PasswordUtil.verifyPassword(password, rs.getString("password_hash"))) {
                    byte[] rand = new byte[24];
                    new SecureRandom().nextBytes(rand);
                    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(rand);
                    String fullName = rs.getString("full_name");
                    SESSIONS.put(token, new AdminSession(username, fullName));

                    Map<String, Object> res = new LinkedHashMap<>();
                    res.put("token", token);
                    res.put("username", username);
                    res.put("fullName", fullName);
                    res.put("requirePin", AppConfig.getBoolean("rfid.require_pin", false));
                    sendJson(ex, 200, res);
                    return;
                }
            }
        }
        sendJson(ex, 401, mapOf("error", "Invalid username or password."));
    }

    private static void handleLogout(HttpExchange ex) throws IOException {
        String token = ex.getRequestHeaders().getFirst("X-Auth-Token");
        if (token != null) SESSIONS.remove(token);
        sendJson(ex, 200, mapOf("message", "Logged out"));
    }

    private static void handleDashboard(HttpExchange ex) throws SQLException, IOException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("totalMovies", queryCount(conn, "SELECT COUNT(*) FROM movies WHERE is_active = 1"));
            data.put("totalBookings", queryCount(conn, "SELECT COUNT(*) FROM bookings WHERE booking_status = 'CONFIRMED'"));
            data.put("availableSeats", queryCount(conn, "SELECT COUNT(*) FROM seats WHERE status = 'AVAILABLE'"));
            data.put("registeredCards", queryCount(conn, "SELECT COUNT(*) FROM rfid_cards"));

            List<Map<String, Object>> recent = new ArrayList<>();
            String sql = "SELECT b.booking_id, c.full_name, m.movie_name, s.show_time, b.seat_numbers, "
                    + "b.rfid_uid, b.booking_status, b.total_amount, b.booking_date "
                    + "FROM bookings b "
                    + "JOIN customers c ON b.customer_id = c.customer_id "
                    + "JOIN movies m ON b.movie_id = m.movie_id "
                    + "JOIN shows s ON b.show_id = s.show_id "
                    + "ORDER BY b.booking_date DESC LIMIT 12";
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("bookingId", rs.getString("booking_id"));
                    row.put("customerName", rs.getString("full_name"));
                    row.put("movieName", rs.getString("movie_name"));
                    row.put("showTime", rs.getString("show_time"));
                    row.put("seatNumbers", rs.getString("seat_numbers"));
                    row.put("rfidUid", rs.getString("rfid_uid"));
                    row.put("status", rs.getString("booking_status"));
                    row.put("totalAmount", rs.getDouble("total_amount"));
                    row.put("bookingDate", String.valueOf(rs.getTimestamp("booking_date")));
                    recent.add(row);
                }
            }
            data.put("recentBookings", recent);
            sendJson(ex, 200, data);
        }
    }

    private static void handleMovies(HttpExchange ex) throws Exception {
        String method = ex.getRequestMethod().toUpperCase();
        if ("GET".equals(method)) {
            List<Map<String, Object>> list = new ArrayList<>();
            try (Connection conn = DatabaseConnection.getConnection();
                 Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT movie_id, movie_name, language, duration_minutes, genre, show_time, ticket_price, poster_path "
                         + "FROM movies WHERE is_active = 1 ORDER BY movie_id ASC")) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("movieId", rs.getInt("movie_id"));
                    m.put("movieName", rs.getString("movie_name"));
                    m.put("language", rs.getString("language"));
                    m.put("durationMinutes", rs.getInt("duration_minutes"));
                    m.put("genre", rs.getString("genre"));
                    m.put("showTime", rs.getString("show_time"));
                    m.put("ticketPrice", rs.getDouble("ticket_price"));
                    m.put("posterPath", rs.getString("poster_path"));
                    list.add(m);
                }
            }
            sendJson(ex, 200, mapOf("movies", list));
        } else if ("POST".equals(method)) {
            Map<String, Object> b = JsonUtil.parseObject(readBody(ex));
            String name = str(b.get("movieName")).trim();
            String lang = str(b.get("language")).trim();
            int dur = toInt(b.get("durationMinutes"), 120);
            String genre = str(b.get("genre")).trim();
            if (genre.isEmpty()) genre = "Drama";
            String showTime = str(b.get("showTime")).trim();
            double price = toDouble(b.get("ticketPrice"), 200.0);
            String poster = str(b.get("posterPath")).trim();
            if (poster.isEmpty()) poster = "images/poster_default.png";

            if (name.isEmpty() || lang.isEmpty() || showTime.isEmpty() || dur <= 0 || price <= 0) {
                throw new IllegalArgumentException("Valid movieName, language, showTime, durationMinutes, and ticketPrice are required.");
            }

            try (Connection conn = DatabaseConnection.getConnection()) {
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO movies (movie_name, language, duration_minutes, genre, show_time, ticket_price, poster_path) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, name);
                    ps.setString(2, lang);
                    ps.setInt(3, dur);
                    ps.setString(4, genre);
                    ps.setString(5, showTime);
                    ps.setDouble(6, price);
                    ps.setString(7, poster);
                    ps.executeUpdate();
                    int movieId = -1;
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) movieId = keys.getInt(1);
                    }
                    if (movieId > 0) {
                        DatabaseConnection.createShowAndSeats(conn, movieId, showTime, "Screen 1", price);
                    }
                    conn.commit();
                    sendJson(ex, 201, mapOf("message", "Movie created with Screen 1 & 40 seats", "movieId", movieId));
                } catch (SQLException sqlEx) {
                    conn.rollback();
                    throw sqlEx;
                }
            }
        } else if ("PUT".equals(method)) {
            Map<String, Object> b = JsonUtil.parseObject(readBody(ex));
            int id = toInt(b.get("movieId"), -1);
            if (id <= 0) throw new IllegalArgumentException("movieId is required");
            String name = str(b.get("movieName")).trim();
            String lang = str(b.get("language")).trim();
            int dur = toInt(b.get("durationMinutes"), 120);
            String genre = str(b.get("genre")).trim();
            String showTime = str(b.get("showTime")).trim();
            double price = toDouble(b.get("ticketPrice"), 200.0);
            String poster = str(b.get("posterPath")).trim();
            if (poster.isEmpty()) poster = "images/poster_default.png";

            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "UPDATE movies SET movie_name=?, language=?, duration_minutes=?, genre=?, show_time=?, ticket_price=?, poster_path=? WHERE movie_id=?")) {
                ps.setString(1, name);
                ps.setString(2, lang);
                ps.setInt(3, dur);
                ps.setString(4, genre);
                ps.setString(5, showTime);
                ps.setDouble(6, price);
                ps.setString(7, poster);
                ps.setInt(8, id);
                ps.executeUpdate();
                try (PreparedStatement sps = conn.prepareStatement("UPDATE shows SET ticket_price=? WHERE movie_id=?")) {
                    sps.setDouble(1, price);
                    sps.setInt(2, id);
                    sps.executeUpdate();
                }
                sendJson(ex, 200, mapOf("message", "Movie updated"));
            }
        } else if ("DELETE".equals(method)) {
            Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
            int id = toInt(q.get("id"), -1);
            if (id <= 0) throw new IllegalArgumentException("id query param is required");
            try (Connection conn = DatabaseConnection.getConnection()) {
                try (PreparedStatement check = conn.prepareStatement("SELECT COUNT(*) FROM bookings WHERE movie_id=?")) {
                    check.setInt(1, id);
                    try (ResultSet rs = check.executeQuery()) {
                        if (rs.next() && rs.getInt(1) > 0) {
                            try (PreparedStatement arc = conn.prepareStatement("UPDATE movies SET is_active=0 WHERE movie_id=?")) {
                                arc.setInt(1, id);
                                arc.executeUpdate();
                            }
                            sendJson(ex, 200, mapOf("message", "Movie archived to preserve existing bookings"));
                            return;
                        }
                    }
                }
                try (PreparedStatement del = conn.prepareStatement("DELETE FROM movies WHERE movie_id=?")) {
                    del.setInt(1, id);
                    del.executeUpdate();
                }
                sendJson(ex, 200, mapOf("message", "Movie deleted"));
            }
        } else {
            sendJson(ex, 405, mapOf("error", "Method not allowed"));
        }
    }

    private static void handleShows(HttpExchange ex) throws SQLException, IOException {
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        int movieId = toInt(q.get("movieId"), -1);
        List<Map<String, Object>> shows = new ArrayList<>();
        String sql = movieId > 0
                ? "SELECT show_id, movie_id, show_date, show_time, screen_name, total_seats, ticket_price FROM shows WHERE movie_id = ? ORDER BY show_id ASC"
                : "SELECT show_id, movie_id, show_date, show_time, screen_name, total_seats, ticket_price FROM shows ORDER BY show_id ASC";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (movieId > 0) ps.setInt(1, movieId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> s = new LinkedHashMap<>();
                    s.put("showId", rs.getInt("show_id"));
                    s.put("movieId", rs.getInt("movie_id"));
                    s.put("showDate", String.valueOf(rs.getDate("show_date")));
                    s.put("showTime", rs.getString("show_time"));
                    s.put("screenName", rs.getString("screen_name"));
                    s.put("totalSeats", rs.getInt("total_seats"));
                    s.put("ticketPrice", rs.getDouble("ticket_price"));
                    shows.add(s);
                }
            }
        }
        sendJson(ex, 200, mapOf("shows", shows));
    }

    private static void handleSeats(HttpExchange ex) throws SQLException, IOException {
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        int showId = toInt(q.get("showId"), -1);
        if (showId <= 0) throw new IllegalArgumentException("showId is required");
        List<Map<String, Object>> seats = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT seat_id, seat_number, seat_row, seat_col, status FROM seats WHERE show_id = ? ORDER BY seat_row ASC, seat_col ASC")) {
            ps.setInt(1, showId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> seat = new LinkedHashMap<>();
                    seat.put("seatId", rs.getInt("seat_id"));
                    seat.put("seatNumber", rs.getString("seat_number"));
                    seat.put("seatRow", rs.getString("seat_row"));
                    seat.put("seatCol", rs.getInt("seat_col"));
                    seat.put("status", rs.getString("status"));
                    seats.add(seat);
                }
            }
        }
        sendJson(ex, 200, mapOf("seats", seats));
    }

    private static void handleCustomers(HttpExchange ex) throws Exception {
        String method = ex.getRequestMethod().toUpperCase();
        if ("GET".equals(method)) {
            List<Map<String, Object>> list = new ArrayList<>();
            try (Connection conn = DatabaseConnection.getConnection();
                 Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT customer_id, full_name, email, phone FROM customers ORDER BY full_name ASC")) {
                while (rs.next()) {
                    Map<String, Object> c = new LinkedHashMap<>();
                    c.put("customerId", rs.getInt("customer_id"));
                    c.put("fullName", rs.getString("full_name"));
                    c.put("email", rs.getString("email"));
                    c.put("phone", rs.getString("phone"));
                    list.add(c);
                }
            }
            sendJson(ex, 200, mapOf("customers", list));
        } else if ("POST".equals(method)) {
            Map<String, Object> b = JsonUtil.parseObject(readBody(ex));
            String fullName = str(b.get("fullName")).trim();
            String email = str(b.get("email")).trim();
            String phone = str(b.get("phone")).trim();
            if (fullName.isEmpty() || phone.isEmpty()) {
                throw new IllegalArgumentException("fullName and phone are required");
            }
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "INSERT INTO customers (full_name, email, phone) VALUES (?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, fullName);
                if (email.isEmpty()) ps.setNull(2, Types.VARCHAR); else ps.setString(2, email);
                ps.setString(3, phone);
                ps.executeUpdate();
                int id = -1;
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) id = keys.getInt(1);
                }
                sendJson(ex, 201, mapOf("message", "Customer added", "customerId", id));
            }
        } else {
            sendJson(ex, 405, mapOf("error", "Method not allowed"));
        }
    }

    private static void handleRfidCards(HttpExchange ex) throws Exception {
        String method = ex.getRequestMethod().toUpperCase();
        if ("GET".equals(method)) {
            List<Map<String, Object>> list = new ArrayList<>();
            String sql = "SELECT r.card_id, r.card_uid, r.card_label, r.customer_id, c.full_name, c.phone, r.status, r.last_scanned_at "
                    + "FROM rfid_cards r LEFT JOIN customers c ON r.customer_id = c.customer_id ORDER BY r.card_id ASC";
            try (Connection conn = DatabaseConnection.getConnection();
                 Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(sql)) {
                while (rs.next()) {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("cardId", rs.getInt("card_id"));
                    r.put("cardUid", rs.getString("card_uid"));
                    r.put("cardLabel", rs.getString("card_label"));
                    r.put("customerId", rs.getObject("customer_id"));
                    r.put("customerName", rs.getString("full_name"));
                    r.put("phone", rs.getString("phone"));
                    r.put("status", rs.getString("status"));
                    Timestamp ts = rs.getTimestamp("last_scanned_at");
                    r.put("lastScannedAt", ts != null ? ts.toString() : "Never");
                    list.add(r);
                }
            }
            sendJson(ex, 200, mapOf("cards", list, "requirePin", AppConfig.getBoolean("rfid.require_pin", false)));
        } else if ("POST".equals(method)) {
            Map<String, Object> b = JsonUtil.parseObject(readBody(ex));
            if (b.containsKey("requirePin") && b.size() == 1) {
                boolean reqPin = Boolean.TRUE.equals(b.get("requirePin"));
                AppConfig.set("rfid.require_pin", String.valueOf(reqPin));
                AppConfig.save();
                sendJson(ex, 200, mapOf("message", "PIN setting updated", "requirePin", reqPin));
                return;
            }
            String uid = DatabaseConnection.normalizeUid(str(b.get("cardUid")));
            String label = str(b.get("cardLabel")).trim();
            String status = str(b.get("status")).trim();
            if (status.isEmpty()) status = "ACTIVE";
            int customerId = toInt(b.get("customerId"), 0);
            String pin = str(b.get("pin")).trim();

            if (uid.isEmpty() || label.isEmpty()) {
                throw new IllegalArgumentException("cardUid and cardLabel are required.");
            }
            try (Connection conn = DatabaseConnection.getConnection()) {
                Integer existingId = null;
                try (PreparedStatement check = conn.prepareStatement("SELECT card_id FROM rfid_cards WHERE card_uid = ?")) {
                    check.setString(1, uid);
                    try (ResultSet rs = check.executeQuery()) {
                        if (rs.next()) existingId = rs.getInt("card_id");
                    }
                }
                if (existingId != null) {
                    String sql = pin.isEmpty()
                            ? "UPDATE rfid_cards SET card_label=?, customer_id=?, status=? WHERE card_id=?"
                            : "UPDATE rfid_cards SET card_label=?, customer_id=?, status=?, pin_hash=? WHERE card_id=?";
                    try (PreparedStatement ps = conn.prepareStatement(sql)) {
                        ps.setString(1, label);
                        if (customerId > 0) ps.setInt(2, customerId); else ps.setNull(2, Types.INTEGER);
                        ps.setString(3, status);
                        if (pin.isEmpty()) {
                            ps.setInt(4, existingId);
                        } else {
                            ps.setString(4, PasswordUtil.hashPassword(pin));
                            ps.setInt(5, existingId);
                        }
                        ps.executeUpdate();
                    }
                    sendJson(ex, 200, mapOf("message", "RFID card " + uid + " updated"));
                } else {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "INSERT INTO rfid_cards (card_uid, card_label, customer_id, pin_hash, status) VALUES (?, ?, ?, ?, ?)")) {
                        ps.setString(1, uid);
                        ps.setString(2, label);
                        if (customerId > 0) ps.setInt(3, customerId); else ps.setNull(3, Types.INTEGER);
                        ps.setString(4, pin.isEmpty() ? null : PasswordUtil.hashPassword(pin));
                        ps.setString(5, status);
                        ps.executeUpdate();
                    }
                    sendJson(ex, 201, mapOf("message", "RFID card " + uid + " registered"));
                }
            }
        } else if ("DELETE".equals(method)) {
            Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
            int cardId = toInt(q.get("id"), -1);
            if (cardId <= 0) throw new IllegalArgumentException("id query param is required");
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM rfid_cards WHERE card_id=?")) {
                ps.setInt(1, cardId);
                ps.executeUpdate();
            }
            sendJson(ex, 200, mapOf("message", "RFID card deleted"));
        } else {
            sendJson(ex, 405, mapOf("error", "Method not allowed"));
        }
    }

    @SuppressWarnings("unchecked")
    private static void handleBookingConfirm(HttpExchange ex) throws Exception {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, mapOf("error", "Use POST"));
            return;
        }
        Map<String, Object> b = JsonUtil.parseObject(readBody(ex));
        int movieId = toInt(b.get("movieId"), -1);
        int showId = toInt(b.get("showId"), -1);
        int explicitCustomerId = toInt(b.get("customerId"), 0);
        String paymentMethod = str(b.get("paymentMethod")).trim();
        if (paymentMethod.isEmpty()) paymentMethod = "RFID_WALLET";
        String rfidUid = DatabaseConnection.normalizeUid(str(b.get("rfidUid")));
        String pin = str(b.get("pin"));

        List<String> seats = new ArrayList<>();
        Object rawSeats = b.get("seats");
        if (rawSeats instanceof List<?>) {
            for (Object s : (List<?>) rawSeats) {
                String sn = str(s).trim().toUpperCase();
                if (!sn.isEmpty()) seats.add(sn);
            }
        }
        Collections.sort(seats);

        if (movieId <= 0 || showId <= 0 || seats.isEmpty() || rfidUid.isEmpty()) {
            throw new IllegalArgumentException("movieId, showId, seats, and rfidUid are required.");
        }

        try (Connection conn = DatabaseConnection.getConnection()) {
            // 1. Validate RFID card in MySQL
            Integer cardId = null;
            String cardLabel = null;
            String cardStatus = null;
            Integer cardCustomerId = null;
            String pinHash = null;
            String cardCustomerName = null;

            String rfidSql = "SELECT r.card_id, r.card_label, r.status, r.customer_id, r.pin_hash, c.full_name "
                    + "FROM rfid_cards r LEFT JOIN customers c ON r.customer_id = c.customer_id WHERE r.card_uid = ?";
            try (PreparedStatement ps = conn.prepareStatement(rfidSql)) {
                ps.setString(1, rfidUid);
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
                sendJson(ex, 404, mapOf("error", "Unregistered RFID card (" + rfidUid + "). Register it in RFID & COM Port tab first."));
                return;
            }
            if (!"ACTIVE".equalsIgnoreCase(cardStatus)) {
                sendJson(ex, 403, mapOf("error", "RFID Card '" + cardLabel + "' is " + cardStatus + " and cannot confirm bookings."));
                return;
            }
            if (AppConfig.getBoolean("rfid.require_pin", false) && pinHash != null && !pinHash.isEmpty()) {
                if (pin.isEmpty() || !PasswordUtil.verifyPassword(pin, pinHash)) {
                    sendJson(ex, 403, mapOf("error", "Invalid or missing secondary Card PIN.", "requirePin", true));
                    return;
                }
            }

            Integer customerId = explicitCustomerId > 0 ? explicitCustomerId : cardCustomerId;
            if (customerId == null) {
                sendJson(ex, 400, mapOf("error", "No customer linked to this RFID card. Select a customer or link one in RFID Manager."));
                return;
            }

            // Look up customer name, movie name, show time & price
            String customerName = cardCustomerName;
            try (PreparedStatement cps = conn.prepareStatement("SELECT full_name FROM customers WHERE customer_id = ?")) {
                cps.setInt(1, customerId);
                try (ResultSet crs = cps.executeQuery()) {
                    if (crs.next()) customerName = crs.getString("full_name");
                }
            }
            String movieName = "";
            String showTime = "";
            double unitPrice = 0;
            try (PreparedStatement sps = conn.prepareStatement(
                    "SELECT m.movie_name, s.show_time, s.screen_name, s.ticket_price "
                    + "FROM shows s JOIN movies m ON s.movie_id = m.movie_id WHERE s.show_id = ? AND m.movie_id = ?")) {
                sps.setInt(1, showId);
                sps.setInt(2, movieId);
                try (ResultSet srs = sps.executeQuery()) {
                    if (!srs.next()) {
                        sendJson(ex, 404, mapOf("error", "Show/Movie not found"));
                        return;
                    }
                    movieName = srs.getString("movie_name");
                    showTime = srs.getString("show_time") + " (" + srs.getString("screen_name") + ")";
                    unitPrice = srs.getDouble("ticket_price");
                }
            }

            double totalAmount = unitPrice * seats.size();
            String bookingId = "BK-" + new SimpleDateFormat("yyyyMMdd").format(new java.util.Date())
                    + "-" + (1000 + new Random().nextInt(9000));
            String seatCsv = String.join(", ", seats);

            // 2. Atomic MySQL Transaction for seat locking + booking + payment
            conn.setAutoCommit(false);
            try {
                String placeholders = String.join(",", Collections.nCopies(seats.size(), "?"));
                String lockSql = "SELECT seat_number, status FROM seats WHERE show_id = ? AND seat_number IN (" + placeholders + ") FOR UPDATE";
                List<String> taken = new ArrayList<>();
                try (PreparedStatement lockPs = conn.prepareStatement(lockSql)) {
                    lockPs.setInt(1, showId);
                    for (int i = 0; i < seats.size(); i++) lockPs.setString(i + 2, seats.get(i));
                    try (ResultSet rs = lockPs.executeQuery()) {
                        int count = 0;
                        while (rs.next()) {
                            count++;
                            if (!"AVAILABLE".equalsIgnoreCase(rs.getString("status"))) {
                                taken.add(rs.getString("seat_number"));
                            }
                        }
                        if (count != seats.size()) {
                            conn.rollback();
                            sendJson(ex, 400, mapOf("error", "One or more seats do not exist for this show."));
                            return;
                        }
                    }
                }

                if (!taken.isEmpty()) {
                    conn.rollback();
                    sendJson(ex, 409, mapOf("error", "Seat(s) already booked: " + String.join(", ", taken)));
                    return;
                }

                try (PreparedStatement bookPs = conn.prepareStatement(
                        "INSERT INTO bookings (booking_id, customer_id, movie_id, show_id, seat_numbers, seat_count, total_amount, rfid_card_id, rfid_uid, rfid_verified, booking_status, verified_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 'CONFIRMED', NOW())")) {
                    bookPs.setString(1, bookingId);
                    bookPs.setInt(2, customerId);
                    bookPs.setInt(3, movieId);
                    bookPs.setInt(4, showId);
                    bookPs.setString(5, seatCsv);
                    bookPs.setInt(6, seats.size());
                    bookPs.setDouble(7, totalAmount);
                    bookPs.setInt(8, cardId);
                    bookPs.setString(9, rfidUid);
                    bookPs.executeUpdate();
                }

                String updSql = "UPDATE seats SET status = 'BOOKED', booking_id = ? WHERE show_id = ? AND seat_number IN (" + placeholders + ")";
                try (PreparedStatement updPs = conn.prepareStatement(updSql)) {
                    updPs.setString(1, bookingId);
                    updPs.setInt(2, showId);
                    for (int i = 0; i < seats.size(); i++) updPs.setString(i + 3, seats.get(i));
                    updPs.executeUpdate();
                }

                try (PreparedStatement payPs = conn.prepareStatement(
                        "INSERT INTO payments (booking_id, customer_id, amount, payment_method, payment_status, transaction_ref) "
                        + "VALUES (?, ?, ?, ?, 'PAID', ?)")) {
                    payPs.setString(1, bookingId);
                    payPs.setInt(2, customerId);
                    payPs.setDouble(3, totalAmount);
                    payPs.setString(4, paymentMethod);
                    payPs.setString(5, "TXN-" + System.currentTimeMillis());
                    payPs.executeUpdate();
                }

                try (PreparedStatement cardUpd = conn.prepareStatement(
                        "UPDATE rfid_cards SET last_scanned_at = NOW() WHERE card_id = ?")) {
                    cardUpd.setInt(1, cardId);
                    cardUpd.executeUpdate();
                }

                conn.commit();

                Map<String, Object> out = new LinkedHashMap<>();
                out.put("bookingId", bookingId);
                out.put("rfidDetected", "YES - " + cardLabel);
                out.put("rfidUid", rfidUid);
                out.put("customerName", customerName);
                out.put("bookingStatus", "CONFIRMED");
                out.put("movieName", movieName);
                out.put("showTime", showTime);
                out.put("seatNumbers", seatCsv);
                out.put("totalAmount", totalAmount);
                out.put("bookingDate", new SimpleDateFormat("dd MMM yyyy, hh:mm a").format(new java.util.Date()));
                sendJson(ex, 200, out);
            } catch (SQLException txEx) {
                conn.rollback();
                throw txEx;
            }
        }
    }

    private static void handleBookingsList(HttpExchange ex) throws SQLException, IOException {
        List<Map<String, Object>> list = new ArrayList<>();
        String sql = "SELECT b.booking_id, c.full_name, m.movie_name, s.show_time, s.screen_name, "
                + "b.seat_numbers, b.total_amount, b.booking_date, b.rfid_verified, b.rfid_uid, b.booking_status "
                + "FROM bookings b "
                + "JOIN customers c ON b.customer_id = c.customer_id "
                + "JOIN movies m ON b.movie_id = m.movie_id "
                + "JOIN shows s ON b.show_id = s.show_id "
                + "ORDER BY b.booking_date DESC";
        try (Connection conn = DatabaseConnection.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("bookingId", rs.getString("booking_id"));
                row.put("customerName", rs.getString("full_name"));
                row.put("movieName", rs.getString("movie_name"));
                row.put("showTime", rs.getString("show_time") + " (" + rs.getString("screen_name") + ")");
                row.put("seatNumbers", rs.getString("seat_numbers"));
                row.put("totalAmount", rs.getDouble("total_amount"));
                Timestamp ts = rs.getTimestamp("booking_date");
                row.put("bookingDate", ts != null ? new SimpleDateFormat("dd MMM yyyy, hh:mm a").format(ts) : "-");
                row.put("rfidVerified", rs.getInt("rfid_verified") == 1);
                row.put("rfidUid", rs.getString("rfid_uid"));
                row.put("bookingStatus", rs.getString("booking_status"));
                list.add(row);
            }
        }
        sendJson(ex, 200, mapOf("bookings", list));
    }

    private static void handleTicketPdf(HttpExchange ex) throws Exception {
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        String bookingId = q.get("bookingId");
        String token = q.get("token");
        if (token == null) token = ex.getRequestHeaders().getFirst("X-Auth-Token");
        if (token == null || !SESSIONS.containsKey(token)) {
            sendJson(ex, 401, mapOf("error", "Unauthorized"));
            return;
        }
        if (bookingId == null || bookingId.trim().isEmpty()) {
            sendJson(ex, 400, mapOf("error", "bookingId required"));
            return;
        }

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
                if (!rs.next()) {
                    sendJson(ex, 404, mapOf("error", "Booking not found"));
                    return;
                }
                File tmp = File.createTempFile("ticket_", ".pdf");
                try {
                    Timestamp ts = rs.getTimestamp("booking_date");
                    String dateStr = ts != null ? new SimpleDateFormat("dd MMM yyyy, hh:mm a").format(ts) : "-";
                    boolean verified = rs.getInt("rfid_verified") == 1;
                    String status = (verified ? "VERIFIED (" : "NOT VERIFIED (") + rs.getString("booking_status") + ")";
                    SimplePdfWriter.writeTicketPdf(
                            tmp,
                            rs.getString("booking_id"),
                            rs.getString("full_name"),
                            rs.getString("movie_name"),
                            rs.getString("show_time") + " (" + rs.getString("screen_name") + ")",
                            rs.getString("seat_numbers"),
                            String.format("Rs. %.2f", rs.getDouble("total_amount")),
                            dateStr,
                            status,
                            rs.getString("rfid_uid")
                    );
                    byte[] bytes = Files.readAllBytes(tmp.toPath());
                    ex.getResponseHeaders().set("Content-Type", "application/pdf");
                    ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"Ticket_" + bookingId + ".pdf\"");
                    ex.sendResponseHeaders(200, bytes.length);
                    try (OutputStream os = ex.getResponseBody()) {
                        os.write(bytes);
                    }
                } finally {
                    tmp.delete();
                }
            }
        }
    }

    private static void handleReports(HttpExchange ex) throws SQLException, IOException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            Map<String, Object> out = new LinkedHashMap<>();

            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT COUNT(*) AS cnt, COALESCE(SUM(seat_count),0) AS seats, COALESCE(SUM(total_amount),0) AS sales "
                         + "FROM bookings WHERE booking_status = 'CONFIRMED'")) {
                if (rs.next()) {
                    out.put("confirmedBookings", rs.getInt("cnt"));
                    out.put("seatsSold", rs.getInt("seats"));
                    out.put("totalSales", rs.getDouble("sales"));
                }
            }

            List<Map<String, Object>> daily = new ArrayList<>();
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT DATE(booking_date) AS bdate, COUNT(*) AS cnt, SUM(seat_count) AS seats, SUM(total_amount) AS rev "
                         + "FROM bookings WHERE booking_status = 'CONFIRMED' GROUP BY DATE(booking_date) ORDER BY bdate DESC")) {
                while (rs.next()) {
                    daily.add(mapOf("date", rs.getString("bdate"), "bookings", rs.getInt("cnt"),
                            "seats", rs.getInt("seats"), "revenue", rs.getDouble("rev")));
                }
            }
            out.put("daily", daily);

            List<Map<String, Object>> movieWise = new ArrayList<>();
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT m.movie_name, m.language, COUNT(b.booking_id) AS cnt, COALESCE(SUM(b.seat_count),0) AS seats, "
                         + "COALESCE(SUM(b.total_amount),0) AS rev "
                         + "FROM movies m LEFT JOIN bookings b ON m.movie_id = b.movie_id AND b.booking_status = 'CONFIRMED' "
                         + "GROUP BY m.movie_id, m.movie_name, m.language ORDER BY rev DESC")) {
                while (rs.next()) {
                    movieWise.add(mapOf("movieName", rs.getString("movie_name"), "language", rs.getString("language"),
                            "bookings", rs.getInt("cnt"), "seats", rs.getInt("seats"), "revenue", rs.getDouble("rev")));
                }
            }
            out.put("movieWise", movieWise);

            List<Map<String, Object>> payments = new ArrayList<>();
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT p.payment_id, p.booking_id, c.full_name, p.payment_method, p.payment_status, "
                         + "p.transaction_ref, p.amount, p.payment_date "
                         + "FROM payments p JOIN customers c ON p.customer_id = c.customer_id ORDER BY p.payment_date DESC")) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("paymentId", rs.getInt("payment_id"));
                    row.put("bookingId", rs.getString("booking_id"));
                    row.put("customerName", rs.getString("full_name"));
                    row.put("method", rs.getString("payment_method"));
                    row.put("status", rs.getString("payment_status"));
                    row.put("transactionRef", rs.getString("transaction_ref"));
                    row.put("amount", rs.getDouble("amount"));
                    row.put("paymentDate", String.valueOf(rs.getTimestamp("payment_date")));
                    payments.add(row);
                }
            }
            out.put("payments", payments);
            sendJson(ex, 200, out);
        }
    }

    private static void handleSerial(HttpExchange ex) throws Exception {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod().toUpperCase();
        if (path.endsWith("/ports") && "GET".equals(method)) {
            sendJson(ex, 200, mapOf(
                    "ports", SerialCommunication.getAvailablePorts(),
                    "connected", SERVER_SERIAL.isConnected(),
                    "activePort", SERVER_SERIAL.getConnectedPortName()
            ));
        } else if (path.endsWith("/connect") && "POST".equals(method)) {
            Map<String, Object> b = JsonUtil.parseObject(readBody(ex));
            String port = str(b.get("port"));
            boolean ok = SERVER_SERIAL.connect(port);
            sendJson(ex, ok ? 200 : 400, mapOf(
                    "connected", ok,
                    "activePort", SERVER_SERIAL.getConnectedPortName(),
                    "message", lastSerialLog
            ));
        } else if (path.endsWith("/disconnect") && "POST".equals(method)) {
            SERVER_SERIAL.disconnect();
            sendJson(ex, 200, mapOf("connected", false, "message", "Disconnected"));
        } else if (path.endsWith("/status") && "GET".equals(method)) {
            sendJson(ex, 200, mapOf(
                    "connected", SERVER_SERIAL.isConnected(),
                    "activePort", SERVER_SERIAL.getConnectedPortName(),
                    "lastUid", lastServerScannedUid,
                    "lastScanEpoch", lastServerScanEpoch,
                    "lastLog", lastSerialLog
            ));
        } else if (path.endsWith("/simulate") && "POST".equals(method)) {
            Map<String, Object> b = JsonUtil.parseObject(readBody(ex));
            String uid = str(b.get("uid"));
            SERVER_SERIAL.simulateScan(uid);
            sendJson(ex, 200, mapOf("uid", DatabaseConnection.normalizeUid(uid)));
        } else {
            sendJson(ex, 404, mapOf("error", "Unknown serial endpoint"));
        }
    }

    private static void handleStaticDir(HttpExchange ex, String dirName, String prefix) throws IOException {
        String rawPath = ex.getRequestURI().getPath();
        String relPath = prefix.isEmpty() ? rawPath : rawPath.substring(prefix.length());
        if (relPath.isEmpty() || "/".equals(relPath)) relPath = "/index.html";
        if (relPath.contains("..")) {
            ex.sendResponseHeaders(403, -1);
            return;
        }
        File base = new File(dirName).getCanonicalFile();
        File target = new File(base, relPath.startsWith("/") ? relPath.substring(1) : relPath).getCanonicalFile();
        if (!target.getPath().startsWith(base.getPath()) || !target.exists() || target.isDirectory()) {
            ex.sendResponseHeaders(404, -1);
            return;
        }
        String ct = "application/octet-stream";
        String n = target.getName().toLowerCase();
        if (n.endsWith(".html")) ct = "text/html; charset=utf-8";
        else if (n.endsWith(".css")) ct = "text/css; charset=utf-8";
        else if (n.endsWith(".js")) ct = "application/javascript; charset=utf-8";
        else if (n.endsWith(".png")) ct = "image/png";
        else if (n.endsWith(".jpg") || n.endsWith(".jpeg")) ct = "image/jpeg";

        byte[] bytes = Files.readAllBytes(target.toPath());
        ex.getResponseHeaders().set("Content-Type", ct);
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static int queryCount(Connection conn, String sql) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static void addCorsHeaders(HttpExchange ex) {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, X-Auth-Token");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
    }

    private static void sendJson(HttpExchange ex, int status, Object payload) throws IOException {
        byte[] bytes = JsonUtil.toJson(payload).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> map = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return map;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        return map;
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static int toInt(Object o, int fallback) {
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(str(o).trim()); } catch (Exception e) { return fallback; }
    }

    private static double toDouble(Object o, double fallback) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        try { return Double.parseDouble(str(o).trim()); } catch (Exception e) { return fallback; }
    }

    private static final class AdminSession {
        final String username;
        final String fullName;

        AdminSession(String username, String fullName) {
            this.username = username;
            this.fullName = fullName;
        }
    }
}
