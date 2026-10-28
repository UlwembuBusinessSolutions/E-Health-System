package com.company.fingerprint.agent.web;

import com.company.fingerprint.agent.config.AgentProperties;
import com.company.fingerprint.agent.driver.ScannerDriver;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET http://localhost:8099/v1/health
 *
 * React calls this before every scan so it can show a clear message
 * ("scanner app not running" / "plug in the scanner") instead of failing silently.
 */
@RestController
public class HealthController {

    private final AgentProperties props;
    private final ScannerDriver driver;

    public HealthController(AgentProperties props, ScannerDriver driver) {
        this.props = props;
        this.driver = driver;
    }

    public record HealthResponse(String agentVersion, String stationId,
                                 boolean deviceConnected, String deviceModel, boolean busy) {}

    @GetMapping("/v1/health")
    public HealthResponse health() {
        return new HealthResponse(
                AgentProperties.VERSION,
                props.stationId(),
                driver.isConnected(),
                driver.model(),
                driver.isBusy());
    }
}
