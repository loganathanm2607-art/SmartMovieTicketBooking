# Hardware Wiring & ESP32 Arduino Setup Guide

## 1. Required Components
1. **ESP32 Dev Module**
2. **RC522 RFID Reader (MFRC522)**
3. **White RFID Card** (UID: `09 AF 00 07`)
4. **Blue RFID Keychain** (UID: `A2 30 24 07`)
5. **Breadboard**
6. **Jumper Wires (Male-to-Male / Male-to-Female)**
7. **Micro-USB / USB-C Data Cable** (must support data, not charge-only)

---

## 2. Critical Safety & Assembly Checks (Read Before Wiring!)
- **VOLTAGE WARNING:** The RC522 module is a **3.3V** device. **NEVER connect RC522 VCC to ESP32 5V / VIN!** Connecting 5V can permanently damage the MFRC522 chip. Always use **3.3V**.
- **SOLDERING CHECK:** Most RC522 boards ship with unsoldered header pins. Ensure the 8-pin header is properly soldered onto the RC522 PCB before placing it into the breadboard; loose pins cause intermittent SPI communication failures.
- **BOARD PIN LABEL CHECK:** Verify the exact silkscreen labels on your specific ESP32 Dev Module (30-pin vs 38-pin DevKit) before connecting jumper wires.

---

## 3. ESP32 to RC522 SPI Wiring Table

| RC522 Pin | ESP32 Pin | Function |
| :--- | :--- | :--- |
| **SDA (SS)** | **GPIO 5** | SPI Chip Select |
| **SCK** | **GPIO 18** | SPI Clock |
| **MOSI** | **GPIO 23** | Master Out Slave In |
| **MISO** | **GPIO 19** | Master In Slave Out |
| **IRQ** | *Not Connected* | Interrupt (Unused) |
| **GND** | **GND** | Ground |
| **RST** | **GPIO 22** | Reset |
| **3.3V** | **3.3V** | 3.3V Power Supply |

---

## 4. Flashing ESP32 Firmware via Arduino IDE

1. Open **Arduino IDE**.
2. Install ESP32 Board Support (if not already installed):
   - Go to **File → Preferences**
   - Add to *Additional Boards Manager URLs*:
     `https://espressif.github.io/arduino-esp32/package_esp32_index.json`
   - Go to **Tools → Board → Boards Manager**, search **esp32**, and install **esp32 by Espressif Systems**.
3. Install the RC522 Library:
   - Go to **Sketch → Include Library → Manage Libraries...**
   - Search **MFRC522** and install **MFRC522 by GithubCommunity**.
4. Open the firmware file:
   `hardware/SmartMovieRFID/SmartMovieRFID.ino`
5. Select your board and COM port:
   - **Tools → Board → ESP32 Arduino → ESP32 Dev Module**
   - **Tools → Port → COMx** (check Windows Device Manager → Ports (COM & LPT) if unsure)
6. Click **Upload**. (If upload stalls at `Connecting...`, hold the **BOOT** button on the ESP32 for 2 seconds when `Connecting...` appears).
7. Open **Tools → Serial Monitor** at **115200 baud** to test:
   - You should see `STATUS:ESP32_RFID_READY`
   - Tap your White Card (`UID:09 AF 00 07`) and Blue Keychain (`UID:A2 30 24 07`).
8. **IMPORTANT:** Close the Arduino Serial Monitor before clicking **Connect ESP32** in the Java application! Only one program can hold a Windows COM port at a time.

---

## 5. Security Note About RFID UIDs
An RFID card's UID (like `09 AF 00 07`) is a read-only public identifier and can be cloned on special magic cards. Therefore, this application **never treats UID alone as complete authentication**. Instead:
- The UID is verified against registered `ACTIVE` records in MySQL (`rfid_cards`).
- Booking confirmation requires an active Admin session, seat lock transaction, and customer/booking matching.
- You can also enable **Require secondary Card PIN during ticket confirmation** in the **RFID & ESP32 Setup** tab (default demo PIN for seeded cards: `1234`).
