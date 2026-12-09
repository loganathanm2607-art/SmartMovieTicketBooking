/*
 * ============================================================================
 * Smart Movie Ticket Booking System Using RFID
 * ESP32 + RC522 RFID Reader Firmware (Arduino IDE)
 * ============================================================================
 *
 * Wiring (SPI Communication - 3.3V ONLY! DO NOT USE 5V!):
 *   RC522 SDA / SS  -->  ESP32 GPIO 5
 *   RC522 SCK       -->  ESP32 GPIO 18
 *   RC522 MOSI      -->  ESP32 GPIO 23
 *   RC522 MISO      -->  ESP32 GPIO 19
 *   RC522 RST       -->  ESP32 GPIO 22
 *   RC522 GND       -->  ESP32 GND
 *   RC522 3.3V      -->  ESP32 3.3V
 *   RC522 IRQ       -->  Not Connected
 *
 * Required Arduino IDE Library:
 *   - MFRC522 by GithubCommunity (install via Sketch -> Include Library -> Manage Libraries)
 *   - SPI (built into ESP32 Arduino core)
 *
 * Serial Format (115200 baud, one message per line):
 *   STATUS:READY
 *   UID:09 AF 00 07
 * ============================================================================
 */

#include <SPI.h>
#include <MFRC522.h>

// ESP32 VSPI Pins connected to RC522
#define SS_PIN   5
#define RST_PIN  22
#define SCK_PIN  18
#define MISO_PIN 19
#define MOSI_PIN 23

// Optional onboard LED on many ESP32 DevKit boards (GPIO 2)
#define STATUS_LED_PIN 2

// Cooldown in milliseconds to avoid repeated scans from one tap
const unsigned long SCAN_COOLDOWN_MS = 2000;

MFRC522 mfrc522(SS_PIN, RST_PIN);

String lastScannedUid = "";
unsigned long lastScanTime = 0;

void setup() {
  Serial.begin(115200);
  while (!Serial) {
    delay(10);
  }

  pinMode(STATUS_LED_PIN, OUTPUT);
  digitalWrite(STATUS_LED_PIN, LOW);

  // Initialize SPI bus with explicit ESP32 pins
  SPI.begin(SCK_PIN, MISO_PIN, MOSI_PIN, SS_PIN);

  // Initialize RC522 RFID reader
  mfrc522.PCD_Init();
  delay(100);

  // Quick LED blink to show reader booted
  digitalWrite(STATUS_LED_PIN, HIGH);
  delay(150);
  digitalWrite(STATUS_LED_PIN, LOW);

  Serial.println("STATUS:ESP32_RFID_READY");
}

void loop() {
  // Handle optional health check commands from Java
  if (Serial.available() > 0) {
    String cmd = Serial.readStringUntil('\n');
    cmd.trim();
    if (cmd.equalsIgnoreCase("PING")) {
      Serial.println("STATUS:PONG");
    }
  }

  // Check if a new RFID card is present near the RC522 antenna
  if (!mfrc522.PICC_IsNewCardPresent()) {
    delay(40);
    return;
  }

  // Read the card's UID
  if (!mfrc522.PICC_ReadCardSerial()) {
    delay(40);
    return;
  }

  // Format UID bytes as uppercase hex separated by spaces (e.g., "09 AF 00 07")
  String uidString = "";
  for (byte i = 0; i < mfrc522.uid.size; i++) {
    if (mfrc522.uid.uidByte[i] < 0x10) {
      uidString += "0";
    }
    uidString += String(mfrc522.uid.uidByte[i], HEX);
    if (i < mfrc522.uid.size - 1) {
      uidString += " ";
    }
  }
  uidString.toUpperCase();

  unsigned long now = millis();

  // Prevent duplicate serial sends if the same card is held continuously
  if (uidString != lastScannedUid || (now - lastScanTime) >= SCAN_COOLDOWN_MS) {
    lastScannedUid = uidString;
    lastScanTime = now;

    // Blink onboard LED briefly to indicate successful read
    digitalWrite(STATUS_LED_PIN, HIGH);

    // Send one clean UID per line to the Java desktop app
    Serial.print("UID:");
    Serial.println(uidString);
    Serial.flush();

    delay(120);
    digitalWrite(STATUS_LED_PIN, LOW);
  }

  // Put the card into HALT state and stop encryption on PCD before next scan
  mfrc522.PICC_HaltA();
  mfrc522.PCD_StopCrypto1();
}
