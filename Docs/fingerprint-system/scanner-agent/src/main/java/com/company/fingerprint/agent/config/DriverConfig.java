package com.company.fingerprint.agent.config;

import com.company.fingerprint.agent.driver.MockScannerDriver;
import com.company.fingerprint.agent.driver.ScannerDriver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Picks the scanner driver from the "agent.driver" setting.
 *
 * To add your real scanner:
 *   1. Copy vendor-drivers/SecuGenScannerDriver.java.example (or write one for your vendor)
 *      into the driver package and complete it.
 *   2. Add a case below, e.g.  case "secugen" -> new SecuGenScannerDriver(props);
 *   3. Set agent.driver: secugen in application.yml.
 * Nothing else in the agent, the backend or React needs to change.
 */
@Configuration
public class DriverConfig {

    @Bean(destroyMethod = "close")
    public ScannerDriver scannerDriver(AgentProperties props) {
        String driver = props.driver() == null ? "mock" : props.driver().toLowerCase();
        return switch (driver) {
            case "mock" -> new MockScannerDriver(props);
            // case "secugen" -> new SecuGenScannerDriver(props);
            default -> throw new IllegalStateException("Unknown scanner driver: " + driver);
        };
    }
}
