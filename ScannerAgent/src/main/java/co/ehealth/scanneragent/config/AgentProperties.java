package co.ehealth.scanneragent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

@ConfigurationProperties(prefix = "agent")
public record AgentProperties(
        String stationId,
        List<String> allowedOrigins,
        String driver,
        long defaultTimeoutMs,
        int minNfiq2,
        // Tray icon and "scanner connected / disconnected" notifications.
        @DefaultValue("true") boolean tray,
        IbScan ibscan,
        Mock mock
) {

    public static final String VERSION = "1.1.0";

    public record IbScan(int deviceIndex, boolean spoofDetection, int spoofLevel) {
    }

    public record Mock(double poorFingerChance) {
    }
}
