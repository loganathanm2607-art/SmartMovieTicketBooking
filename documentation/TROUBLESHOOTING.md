# Troubleshooting Guide

## 1. MySQL Connection Errors
- **Symptom:** `Communications link failure` or `Connection refused` on port `3306`.
  - **Fix 1:** Make sure MySQL Server 8.0 is configured and running. Open **Services** (`services.msc`) and verify `MySQL80` is **Running**, OR start MySQL Server via MySQL Workbench / MySQL Installer.
  - **Fix 2:** If your MySQL `root` user has a password, click **Database Connection Settings** on the Login screen and enter your MySQL password (or edit `config.properties`).
- **Symptom:** `Access denied for user 'root'@'localhost'`
  - **Fix:** Update `db.user` and `db.password` in **Database Connection Settings** or `config.properties`.

## 2. ESP32 COM Port / Serial Errors
- **Symptom:** `No COM ports detected` in Java app.
  - **Fix 1:** Use a USB **data** cable (many powerbank cables only have charging wires).
  - **Fix 2:** Install the USB-to-UART driver for your ESP32 board (CP210x from Silicon Labs or CH340 from WCH) and check **Device Manager → Ports (COM & LPT)**.
- **Symptom:** `Failed to open COMx`
  - **Fix:** Close **Arduino IDE Serial Monitor** (or any other terminal app). Only one application can open a COM port at a time.
- **Symptom:** USB cable gets unplugged mid-session.
  - **Fix:** The Java app detects the disconnection, updates the status to **Disconnected**, and logs the event. Plug the ESP32 back in, click **Refresh Ports**, and click **Connect ESP32**.

## 3. RC522 Not Reading Cards
- **Symptom:** ESP32 prints `STATUS:ESP32_RFID_READY`, but tapping cards shows nothing.
  - **Fix 1:** Check that RC522 is powered from **3.3V** (NOT 5V) and `GND` is shared with ESP32.
  - **Fix 2:** Double-check `SDA -> GPIO 5`, `SCK -> GPIO 18`, `MOSI -> GPIO 23`, `MISO -> GPIO 19`, `RST -> GPIO 22`.
  - **Fix 3:** Verify header pins on the RC522 board are soldered cleanly with no cold joints.

## 4. Duplicate Seat or Repeated RFID Scan Issues
- **Duplicate Seats:** Handled at two levels: booked seats are disabled in the seat map, and MySQL uses `SELECT ... FOR UPDATE` inside a database transaction plus a `UNIQUE(show_id, seat_number)` constraint.
- **Repeated RFID Scans:** Both the ESP32 firmware (`SCAN_COOLDOWN_MS = 2000`) and Java (`serial.cooldown_ms = 2500` + `awaitingRfidScan` lock) ignore rapid duplicate reads so one card tap never creates two bookings.

## 5. Java Compilation or Runtime Errors
- **Symptom:** `'javac' is not recognized`
  - **Fix:** Use the included `build.bat` and `run.bat` scripts, which automatically check both system `PATH` and `%LOCALAPPDATA%\Programs\EclipseAdoptium`.
