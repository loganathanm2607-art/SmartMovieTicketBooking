# Smart Movie Ticket Booking System Using RFID (ESP32 + Java + MySQL)

A complete college final-year desktop & IoT application built with **Java Swing**, **JDBC**, **MySQL**, **jSerialComm**, and **ESP32 + RC522 RFID**. All booking details, RFID detections, payment confirmations, tickets, and reports are displayed directly on your **laptop screen** (no LCD required).

---

## Project Folder Structure

```text
SmartMovieTicketBooking/
├── src/
│   ├── Main.java                  # Application entry point & DB bootstrap
│   ├── Login.java                 # Admin login (PBKDF2 password hashing)
│   ├── Dashboard.java             # Blue/White sidebar shell & KPI dashboard
│   ├── MovieManagement.java       # Add / Update / Delete / View movies & posters
│   ├── Booking.java               # Movie/Show/Seat map + RFID booking confirmation
│   ├── RFIDManager.java           # Configurable RFID UIDs, customers, COM port setup
│   ├── SerialCommunication.java   # jSerialComm ESP32 serial listener & debounce
│   ├── DatabaseConnection.java    # JDBC helper, auto schema & sample data seeder
│   ├── TicketGenerator.java       # Digital ticket preview, print & PDF export
│   ├── ReportManager.java         # Daily, Movie, Customer, Payment reports + CSV
│   ├── AppConfig.java             # config.properties reader/writer
│   ├── PasswordUtil.java          # PBKDF2-HMAC-SHA256 password/PIN hashing
│   ├── SimplePdfWriter.java       # Pure Java PDF ticket exporter
│   └── Theme.java                 # Blue & White Swing UI styling helpers
├── database/
│   └── movie_ticket_db.sql        # Complete 8-table MySQL schema & sample data
├── hardware/
│   └── SmartMovieRFID/
│       └── SmartMovieRFID.ino   # ESP32 Arduino IDE firmware (SPI.h + MFRC522.h)
├── libraries/
│   ├── jSerialComm-2.11.0.jar     # Serial communication library
│   └── mysql-connector-j-8.4.0.jar# MySQL JDBC driver
├── images/                        # Movie poster PNG assets
├── reports/                       # Exported CSV reports
├── tickets/                       # Exported PDF tickets
├── documentation/
│   ├── HARDWARE_WIRING_AND_SETUP.md
│   └── TROUBLESHOOTING.md
├── config.properties              # Database, serial & configurable UID settings
├── build.bat                      # One-click compile script
└── run.bat                        # One-click run script
```

---

## Quick Start (Windows Laptop)

### Step 1: Ensure MySQL Server 8.0 is Running
- Make sure MySQL Server 8.0 is running on `localhost:3306`.
- Optional: Run `database/movie_ticket_db.sql` in MySQL Workbench, **or let the Java app create `movie_ticket_db` and all 8 tables automatically on startup**.
- If your MySQL `root` user has a password, update `db.password` in `config.properties` (or use **Database Connection Settings** on the Login window).

### Step 2: Upload ESP32 Firmware (Arduino IDE)
- Wire RC522 to ESP32 using 3.3V SPI pins documented in `documentation/HARDWARE_WIRING_AND_SETUP.md`.
- Open `hardware/SmartMovieRFID/SmartMovieRFID.ino` in Arduino IDE, install **MFRC522**, and upload at **115200 baud**.
- Close the Arduino Serial Monitor before opening the COM port in Java.

### Step 3: Build & Run the Java Application
Double-click `build.bat` (or run in terminal), then double-click `run.bat`:
```bat
build.bat
run.bat
```

### Step 4: Demo Credentials & Configurable RFID Cards
- **Admin Login:** Username `admin` | Password `admin123`
- **White RFID Card UID:** `09 AF 00 07` (linked to Aarav Sharma, demo PIN `1234`)
- **Blue RFID Keychain UID:** `A2 30 24 07` (linked to Priya Nair, demo PIN `1234`)
- You can edit or add new RFID UIDs anytime in the **RFID & ESP32 Setup** tab or `config.properties`.
- If hardware is not connected yet, use the **Simulate White / Blue Card** buttons in the app to test the complete MySQL transaction and PDF ticket workflow.

---

## Web App & Cloud Deployment (Browser COM Port Support)

This project also includes a **Java HTTP Web Server (`WebServer.java`)** + **Web UI (`web/`)** supporting the browser **Web Serial API** (Chrome / Edge) so you can plug in your ESP32 via USB and pick your available COM port (`COM3`) directly from the web browser!

### Run Web App Locally
1. Start MySQL (`database\start-local-mysql.bat`).
2. Double-click `run-web.bat` (or run `java -cp "build;libraries\*" WebServer`).
3. Open **http://localhost:8080** in **Google Chrome** or **Microsoft Edge**.
4. Click **Connect COM Port (USB)** in the top bar and select your ESP32 (`USB-SERIAL CH340 (COM3)`).

### Deploy to Cloud (Render / Railway via Docker)
1. Provision a free managed MySQL database (e.g., Aiven / Railway / Clever Cloud).
2. Connect this GitHub repo to **Render** or **Railway** using the included `Dockerfile`.
3. Set environment variables: `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`.
4. Open the deployed `https://...` URL in Chrome/Edge and click **Connect COM Port (USB)** to link your laptop's ESP32 over Web Serial!
