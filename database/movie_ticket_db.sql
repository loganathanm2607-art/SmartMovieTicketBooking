-- ============================================================================
-- Smart Movie Ticket Booking System Using RFID
-- MySQL Database Schema & Sample Data
-- Database: movie_ticket_db
-- ============================================================================

CREATE DATABASE IF NOT EXISTS movie_ticket_db
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE movie_ticket_db;

-- ----------------------------------------------------------------------------
-- 1. Admin Table (stores PBKDF2-HMAC-SHA256 password hashes, never plain text)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS admin (
    admin_id INT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    role VARCHAR(30) NOT NULL DEFAULT 'ADMIN',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 2. Customers Table
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS customers (
    customer_id INT AUTO_INCREMENT PRIMARY KEY,
    full_name VARCHAR(100) NOT NULL,
    email VARCHAR(120) UNIQUE,
    phone VARCHAR(20) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 3. Movies Table
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS movies (
    movie_id INT AUTO_INCREMENT PRIMARY KEY,
    movie_name VARCHAR(150) NOT NULL,
    language VARCHAR(50) NOT NULL,
    duration_minutes INT NOT NULL,
    genre VARCHAR(60) NOT NULL DEFAULT 'Action',
    show_time VARCHAR(50) NOT NULL,
    ticket_price DECIMAL(10, 2) NOT NULL,
    poster_path VARCHAR(255) DEFAULT NULL,
    is_active TINYINT(1) NOT NULL DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 4. Shows Table (each movie can have multiple show timings/screens)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS shows (
    show_id INT AUTO_INCREMENT PRIMARY KEY,
    movie_id INT NOT NULL,
    show_date DATE NOT NULL,
    show_time VARCHAR(30) NOT NULL,
    screen_name VARCHAR(50) NOT NULL DEFAULT 'Screen 1',
    total_seats INT NOT NULL DEFAULT 40,
    ticket_price DECIMAL(10, 2) NOT NULL,
    CONSTRAINT fk_shows_movie FOREIGN KEY (movie_id)
        REFERENCES movies(movie_id) ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT uq_movie_show UNIQUE (movie_id, show_date, show_time, screen_name)
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 5. RFID Cards Table
--    Note: An RFID UID alone is only a hardware identifier, NOT secure auth.
--    We pair UID matching with database status, customer link, and optional PIN.
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rfid_cards (
    card_id INT AUTO_INCREMENT PRIMARY KEY,
    card_uid VARCHAR(32) NOT NULL UNIQUE,
    card_label VARCHAR(80) NOT NULL,
    customer_id INT DEFAULT NULL,
    pin_hash VARCHAR(255) DEFAULT NULL,
    status ENUM('ACTIVE', 'BLOCKED', 'UNASSIGNED') NOT NULL DEFAULT 'ACTIVE',
    last_scanned_at TIMESTAMP NULL DEFAULT NULL,
    registered_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_rfid_customer FOREIGN KEY (customer_id)
        REFERENCES customers(customer_id) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 6. Bookings Table
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS bookings (
    booking_id VARCHAR(24) PRIMARY KEY,
    customer_id INT NOT NULL,
    movie_id INT NOT NULL,
    show_id INT NOT NULL,
    seat_numbers VARCHAR(255) NOT NULL,
    seat_count INT NOT NULL,
    total_amount DECIMAL(10, 2) NOT NULL,
    rfid_card_id INT DEFAULT NULL,
    rfid_uid VARCHAR(32) DEFAULT NULL,
    rfid_verified TINYINT(1) NOT NULL DEFAULT 0,
    booking_status ENUM('PENDING_RFID', 'CONFIRMED', 'CANCELLED', 'FAILED') NOT NULL DEFAULT 'PENDING_RFID',
    booking_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    verified_at TIMESTAMP NULL DEFAULT NULL,
    CONSTRAINT fk_bookings_customer FOREIGN KEY (customer_id)
        REFERENCES customers(customer_id) ON DELETE RESTRICT ON UPDATE CASCADE,
    CONSTRAINT fk_bookings_movie FOREIGN KEY (movie_id)
        REFERENCES movies(movie_id) ON DELETE RESTRICT ON UPDATE CASCADE,
    CONSTRAINT fk_bookings_show FOREIGN KEY (show_id)
        REFERENCES shows(show_id) ON DELETE RESTRICT ON UPDATE CASCADE,
    CONSTRAINT fk_bookings_rfid FOREIGN KEY (rfid_card_id)
        REFERENCES rfid_cards(card_id) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 7. Seats Table (per-show seat inventory to prevent duplicate seat bookings)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS seats (
    seat_id INT AUTO_INCREMENT PRIMARY KEY,
    show_id INT NOT NULL,
    seat_number VARCHAR(10) NOT NULL,
    seat_row CHAR(1) NOT NULL,
    seat_col INT NOT NULL,
    status ENUM('AVAILABLE', 'BOOKED') NOT NULL DEFAULT 'AVAILABLE',
    booking_id VARCHAR(24) DEFAULT NULL,
    CONSTRAINT fk_seats_show FOREIGN KEY (show_id)
        REFERENCES shows(show_id) ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT fk_seats_booking FOREIGN KEY (booking_id)
        REFERENCES bookings(booking_id) ON DELETE SET NULL ON UPDATE CASCADE,
    CONSTRAINT uq_show_seat UNIQUE (show_id, seat_number)
) ENGINE=InnoDB;

-- ----------------------------------------------------------------------------
-- 8. Payments Table
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payments (
    payment_id INT AUTO_INCREMENT PRIMARY KEY,
    booking_id VARCHAR(24) NOT NULL,
    customer_id INT NOT NULL,
    amount DECIMAL(10, 2) NOT NULL,
    payment_method ENUM('RFID_WALLET', 'CARD', 'CASH', 'UPI') NOT NULL DEFAULT 'RFID_WALLET',
    payment_status ENUM('PENDING', 'PAID', 'FAILED', 'REFUNDED') NOT NULL DEFAULT 'PENDING',
    transaction_ref VARCHAR(64) NOT NULL UNIQUE,
    payment_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_payments_booking FOREIGN KEY (booking_id)
        REFERENCES bookings(booking_id) ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT fk_payments_customer FOREIGN KEY (customer_id)
        REFERENCES customers(customer_id) ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB;

-- ============================================================================
-- Sample Seed Data (Safe for re-running with INSERT IGNORE)
-- Note: The Java application (DatabaseConnection.java) also automatically
-- creates these tables, generates the PBKDF2 admin password hash, seeds shows
-- and 40 seats per show on first startup.
-- ============================================================================

INSERT IGNORE INTO customers (customer_id, full_name, email, phone) VALUES
(1, 'Aarav Sharma', 'aarav.sharma@example.com', '9876543210'),
(2, 'Priya Nair', 'priya.nair@example.com', '9876501234'),
(3, 'Rahul Verma', 'rahul.verma@example.com', '9845011223');

INSERT IGNORE INTO movies (movie_id, movie_name, language, duration_minutes, genre, show_time, ticket_price, poster_path, is_active) VALUES
(1, 'Interstellar Horizons', 'English', 165, 'Sci-Fi', '10:30 AM', 250.00, 'images/poster_interstellar.png', 1),
(2, 'Vikramaditya: The Shield', 'Hindi', 148, 'Action', '02:00 PM', 220.00, 'images/poster_vikramaditya.png', 1),
(3, 'Kaveri Dreams', 'Tamil', 135, 'Drama', '06:15 PM', 180.00, 'images/poster_kaveri.png', 1),
(4, 'Cyber Pulse 2099', 'English', 142, 'Thriller', '09:30 PM', 280.00, 'images/poster_cyberpulse.png', 1);

INSERT IGNORE INTO shows (show_id, movie_id, show_date, show_time, screen_name, total_seats, ticket_price) VALUES
(1, 1, CURDATE(), '10:30 AM', 'Screen 1', 40, 250.00),
(2, 1, CURDATE(), '04:30 PM', 'Screen 2', 40, 250.00),
(3, 2, CURDATE(), '02:00 PM', 'Screen 1', 40, 220.00),
(4, 3, CURDATE(), '06:15 PM', 'Screen 2', 40, 180.00),
(5, 4, CURDATE(), '09:30 PM', 'IMAX Screen', 40, 280.00);

INSERT IGNORE INTO rfid_cards (card_id, card_uid, card_label, customer_id, status) VALUES
(1, '09 AF 00 07', 'White RFID Card', 1, 'ACTIVE'),
(2, 'A2 30 24 07', 'Blue RFID Keychain', 2, 'ACTIVE');
