package com.company.fingerprint.agent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Settings from application.yml (or agent.yml next to the installed exe).
 *
 * @param stationId        name of this reception desk, e.g. RECEPTION-01 (used for the audit trail)
 * @param allowedOrigins   web app address(es) allowed to use this scanner, e.g. https://fingerprint.company.local
 * @param driver           which scanner driver to use: "mock" for testing, or your vendor (e.g. "secugen")
 * @param minQuality       lowest acceptable image quality (0-100); below this the user is asked to retry
 * @param defaultTimeoutMs how long to wait for a finger if the browser doesn't say
 * @param mockImagePath    optional: a real fingerprint image (PNG/BMP/JPG) for the mock driver to return
 */
@ConfigurationProperties(prefix = "agent")
public record AgentProperties(
        String stationId,
        List<String> allowedOrigins,
        String driver,
        int minQuality,
        long defaultTimeoutMs,
        String mockImagePath
) {
    public static final String VERSION = "1.0.0";
}
