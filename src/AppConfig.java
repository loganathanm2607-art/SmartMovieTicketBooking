import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Loads and saves application configuration from config.properties.
 * Keeps database, serial port, and configurable RFID UIDs flexible.
 */
public class AppConfig {
    private static final String CONFIG_FILE = "config.properties";
    private static final Properties props = new Properties();

    static {
        load();
    }

    public static synchronized void load() {
        // Set safe defaults first
        props.setProperty("db.host", "localhost");
        props.setProperty("db.port", "3306");
        props.setProperty("db.name", "movie_ticket_db");
        props.setProperty("db.user", "root");
        props.setProperty("db.password", "");
        props.setProperty("serial.baud_rate", "115200");
        props.setProperty("serial.preferred_port", "AUTO");
        props.setProperty("serial.cooldown_ms", "2500");
        props.setProperty("rfid.white_card_uid", "09 AF 00 07");
        props.setProperty("rfid.blue_keychain_uid", "A2 30 24 07");
        props.setProperty("rfid.require_pin", "false");

        File file = new File(CONFIG_FILE);
        if (file.exists()) {
            try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
                props.load(reader);
            } catch (IOException e) {
                System.err.println("Warning: Could not read config.properties: " + e.getMessage());
            }
        }
    }

    public static synchronized void save() {
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(CONFIG_FILE), StandardCharsets.UTF_8)) {
            props.store(writer, "Smart Movie Ticket Booking System Configuration");
        } catch (IOException e) {
            System.err.println("Warning: Could not save config.properties: " + e.getMessage());
        }
    }

    public static String get(String key, String defaultValue) {
        String envKey = key.toUpperCase().replace('.', '_');
        String envVal = System.getenv(envKey);
        if (envVal != null && !envVal.isEmpty()) {
            return envVal;
        }
        return props.getProperty(key, defaultValue);
    }

    public static void set(String key, String value) {
        props.setProperty(key, value == null ? "" : value);
    }

    public static int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(props.getProperty(key, String.valueOf(defaultValue)).trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public static boolean getBoolean(String key, boolean defaultValue) {
        return Boolean.parseBoolean(props.getProperty(key, String.valueOf(defaultValue)).trim());
    }
}
