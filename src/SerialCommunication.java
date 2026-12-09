import com.fazecast.jSerialComm.SerialPort;

import javax.swing.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages USB Serial communication between the ESP32 + RC522 RFID reader and Java
 * using the jSerialComm library.
 *
 * Features:
 * - Auto-detects ESP32 USB-UART COM ports (CP210x, CH340, FTDI, Espressif, etc.)
 * - Reads one UID per line (supports "UID:09 AF 00 07" or "09 AF 00 07")
 * - Prevents duplicate rapid scans via configurable cooldown window
 * - Detects USB disconnection and serial errors gracefully
 */
public class SerialCommunication {

    public interface SerialListener {
        void onUidScanned(String uid, boolean simulated);
        void onConnectionChanged(boolean connected, String portName, String message);
        void onSerialLog(String message);
    }

    private final List<SerialListener> listeners = new CopyOnWriteArrayList<>();
    private SerialPort activePort;
    private volatile boolean running = false;
    private Thread readerThread;

    private String lastUid = "";
    private long lastScanTimestamp = 0L;

    public void addListener(SerialListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(SerialListener listener) {
        listeners.remove(listener);
    }

    public static List<String> getAvailablePorts() {
        List<String> list = new ArrayList<>();
        SerialPort[] ports = SerialPort.getCommPorts();
        for (SerialPort p : ports) {
            list.add(p.getSystemPortName() + " - " + p.getDescriptivePortName());
        }
        return list;
    }

    /**
     * Picks the best candidate COM port for ESP32 (CP210x, CH340, FTDI, USB Serial).
     */
    public static String autoDetectEsp32Port() {
        String preferred = AppConfig.get("serial.preferred_port", "AUTO").trim();
        SerialPort[] ports = SerialPort.getCommPorts();
        if (ports.length == 0) {
            return null;
        }

        if (!preferred.equalsIgnoreCase("AUTO") && !preferred.isEmpty()) {
            for (SerialPort p : ports) {
                if (p.getSystemPortName().equalsIgnoreCase(preferred)) {
                    return p.getSystemPortName();
                }
            }
        }

        for (SerialPort p : ports) {
            String desc = (p.getDescriptivePortName() + " " + p.getPortDescription()).toLowerCase();
            if (desc.contains("cp210") || desc.contains("ch340") || desc.contains("ch341")
                    || desc.contains("ftdi") || desc.contains("esp32") || desc.contains("silicon labs")
                    || desc.contains("usb serial") || desc.contains("uart")) {
                return p.getSystemPortName();
            }
        }

        // Fallback to first available port
        return ports[0].getSystemPortName();
    }

    public synchronized boolean connect(String portSelection) {
        disconnect();

        String portName = extractPortName(portSelection);
        if (portName == null || portName.isEmpty()) {
            portName = autoDetectEsp32Port();
        }
        if (portName == null) {
            notifyConnectionChanged(false, "None", "No COM ports detected. Connect ESP32 via USB.");
            return false;
        }

        int baudRate = AppConfig.getInt("serial.baud_rate", 115200);
        SerialPort port = SerialPort.getCommPort(portName);
        port.setBaudRate(baudRate);
        port.setNumDataBits(8);
        port.setNumStopBits(SerialPort.ONE_STOP_BIT);
        port.setParity(SerialPort.NO_PARITY);
        port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 400, 400);

        if (!port.openPort()) {
            notifyConnectionChanged(false, portName,
                    "Failed to open " + portName + ". Close Arduino Serial Monitor if it is open.");
            return false;
        }

        this.activePort = port;
        this.running = true;

        AppConfig.set("serial.preferred_port", portName);
        AppConfig.save();

        final String connectedPortName = portName;
        readerThread = new Thread(() -> readLoop(port, connectedPortName), "ESP32-Serial-Reader");
        readerThread.setDaemon(true);
        readerThread.start();

        notifyConnectionChanged(true, portName, "Connected to " + portName + " @ " + baudRate + " baud");
        notifyLog("Connected to ESP32 on " + portName + " (" + baudRate + " baud)");
        return true;
    }

    private void readLoop(SerialPort port, String portName) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(port.getInputStream(), StandardCharsets.UTF_8))) {
            while (running && port.isOpen()) {
                // Check if port physically disappeared (USB unplugged)
                if (port.bytesAvailable() < 0) {
                    throw new IllegalStateException("USB device disconnected from " + portName);
                }
                try {
                    String line = reader.readLine();
                    if (line != null) {
                        handleIncomingLine(line.trim());
                    }
                } catch (com.fazecast.jSerialComm.SerialPortTimeoutException timeout) {
                    // Normal timeout during semi-blocking read; continue checking running flag
                }
            }
        } catch (Exception ex) {
            if (running) {
                notifyLog("Serial error on " + portName + ": " + ex.getMessage());
                disconnectInternal(false, portName, "USB disconnected / serial error: " + ex.getMessage());
            }
        }
    }

    private void handleIncomingLine(String line) {
        if (line.isEmpty()) return;
        notifyLog("RX <- " + line);

        String upper = line.toUpperCase();
        String candidate = null;
        if (upper.startsWith("UID:")) {
            candidate = line.substring(4).trim();
        } else if (upper.startsWith("CARD UID:")) {
            // Also supports sketch output like "Card UID: 9 AF 0 7"
            candidate = line.substring(9).trim();
        } else if (upper.startsWith("STATUS:") || upper.contains("RFID CARD DETECTED")
                || upper.contains("MOVIE TICKET") || upper.contains("SCAN YOUR RFID")) {
            // Informational status lines from ESP32
            return;
        } else if (line.matches("(?i)^[0-9A-F]{1,2}([\\s:-]+[0-9A-F]{1,2}){3,9}$")
                || line.matches("(?i)^[0-9A-F]{8,20}$")) {
            candidate = line;
        }

        if (candidate != null && !candidate.isEmpty()) {
            dispatchUidWithDebounce(candidate, false);
        }
    }

    /**
     * Allows testing or manual simulation when hardware is unplugged.
     */
    public void simulateScan(String rawUid) {
        String normalized = DatabaseConnection.normalizeUid(rawUid);
        notifyLog("SIMULATED SCAN -> UID:" + normalized);
        dispatchUidWithDebounce(normalized, true);
    }

    private synchronized void dispatchUidWithDebounce(String rawUid, boolean simulated) {
        String normalized = DatabaseConnection.normalizeUid(rawUid);
        long now = System.currentTimeMillis();
        long cooldownMs = AppConfig.getInt("serial.cooldown_ms", 2500);

        if (normalized.equals(lastUid) && (now - lastScanTimestamp) < cooldownMs) {
            notifyLog("Duplicate scan ignored within cooldown (" + cooldownMs + " ms): " + normalized);
            return;
        }

        lastUid = normalized;
        lastScanTimestamp = now;

        for (SerialListener l : listeners) {
            SwingUtilities.invokeLater(() -> l.onUidScanned(normalized, simulated));
        }
    }

    public synchronized void disconnect() {
        String name = activePort != null ? activePort.getSystemPortName() : "None";
        disconnectInternal(true, name, "Disconnected from " + name);
    }

    private void disconnectInternal(boolean manual, String portName, String reason) {
        running = false;
        if (activePort != null) {
            try {
                if (activePort.isOpen()) {
                    activePort.closePort();
                }
            } catch (Exception ignored) {
            }
            activePort = null;
        }
        if (manual) {
            notifyLog("Serial port disconnected.");
        }
        notifyConnectionChanged(false, portName, reason);
    }

    public boolean isConnected() {
        return running && activePort != null && activePort.isOpen();
    }

    public String getConnectedPortName() {
        return isConnected() ? activePort.getSystemPortName() : "Not Connected";
    }

    private void notifyConnectionChanged(boolean connected, String portName, String message) {
        for (SerialListener l : listeners) {
            SwingUtilities.invokeLater(() -> l.onConnectionChanged(connected, portName, message));
        }
    }

    private void notifyLog(String msg) {
        for (SerialListener l : listeners) {
            SwingUtilities.invokeLater(() -> l.onSerialLog(msg));
        }
    }

    private static String extractPortName(String selection) {
        if (selection == null) return null;
        String trimmed = selection.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("AUTO") || trimmed.startsWith("No ")) {
            return null;
        }
        int dash = trimmed.indexOf(" - ");
        return dash > 0 ? trimmed.substring(0, dash).trim() : trimmed;
    }
}
